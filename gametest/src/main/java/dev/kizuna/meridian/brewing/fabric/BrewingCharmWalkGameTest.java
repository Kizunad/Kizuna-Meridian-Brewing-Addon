package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.BrewUse;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.human.fabric.HumanControl;
import dev.kizuna.meridian.human.protocol.pb.ControlMessages.ControlIntent;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * 被魅惑玩家沿规划路径绕墙走到施药者身边。夹具玩家没有客户端，测试每 tick 照收到的最后一条意图替它走一步，
 * 和真实客户端一样晚一个 tick；走到墙里或超时都算失败。
 */
public final class BrewingCharmWalkGameTest {
    private static final String STRUCTURE = "meridian_brewing_test:witch_hut_site";
    private static final int EDGE = 23;
    private static final int CLEAR_HEIGHT = 11;
    private static final int WALL_X = 10;
    private static final int WALL_MIN_Z = 4;
    private static final int WALL_MAX_Z = 16;
    private static final int WALL_HEIGHT = 3;
    private static final BlockPos SUBJECT = new BlockPos(5, 1, 10);
    private static final BlockPos CASTER = new BlockPos(15, 1, 10);
    private static final double WALK_STRIDE = 0.216;
    private static final double SPRINT_STRIDE = 0.28;
    private static final double ARRIVED = 3;
    private static final int WALK_TICKS = 110;
    private static final int TIMEOUT = WALK_TICKS + 20;

    @GameTest(maxTicks = TIMEOUT, structure = STRUCTURE)
    public void charmedPlayerWalksAroundWallToCaster(GameTestHelper context) {
        arena(context);
        ServerPlayer caster = BrewingTestPlayers.create(context);
        ServerPlayer subject = BrewingTestPlayers.create(context);
        stand(context, caster, CASTER);
        stand(context, subject, SUBJECT);
        var application = new BrewBodyEffects.Application(BrewKind.CHARM, BrewQuality.SUPERIOR,
                BrewUse.SPLASH, subject.position(), caster);
        BrewBodyEffects.apply(subject, application);
        context.assertTrue(HumanControl.controlled(subject.getUUID()), "玩家没有进入受控会话");
        walk(context, subject, caster, 0);
    }

    private static void arena(GameTestHelper context) {
        // 清空场地铺石头地面，中间一道三格高的墙，两头留出绕行的口子。
        for (int x = 0; x <= EDGE; x++) {
            for (int z = 0; z <= EDGE; z++) {
                context.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
                for (int y = 1; y <= CLEAR_HEIGHT; y++) {
                    context.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
        for (int z = WALL_MIN_Z; z <= WALL_MAX_Z; z++) {
            for (int y = 1; y <= WALL_HEIGHT; y++) {
                context.setBlock(new BlockPos(WALL_X, y, z), Blocks.STONE);
            }
        }
    }

    private static void stand(GameTestHelper context, ServerPlayer player, BlockPos relative) {
        player.setPos(Vec3.atBottomCenterOf(context.absolutePos(relative)));
        player.setOnGround(true /* onGround */);
    }

    private static void walk(GameTestHelper context, ServerPlayer subject, ServerPlayer caster, int elapsed) {
        // 照最后一条意图的走向和视角换算成世界方向，按走路或疾跑的步长挪一步，不能穿进墙。
        double distance = subject.position().subtract(caster.position()).horizontalDistance();
        if (distance <= ARRIVED) {
            BrewingTestPlayers.close(subject);
            BrewingTestPlayers.close(caster);
            context.succeed();
            return;
        }
        context.assertTrue(elapsed < WALK_TICKS, "没有走到施药者身边：剩 " + distance + " 格，位置 " + subject.position());
        context.assertTrue(HumanControl.controlled(subject.getUUID()), "走到一半会话结束了");
        List<ControlIntent> intents = BrewingTestPlayers.controlIntents(subject);
        if (!intents.isEmpty()) {
            step(context, subject, intents.getLast());
        }
        subject.setOnGround(true /* onGround */);
        context.runAfterDelay(1, () -> walk(context, subject, caster, elapsed + 1));
    }

    private static void step(GameTestHelper context, ServerPlayer subject, ControlIntent intent) {
        double yaw = Math.toRadians(intent.getYaw());
        double sine = Math.sin(yaw);
        double cosine = Math.cos(yaw);
        double forward = intent.getForward();
        double sideways = intent.getSideways();
        double stride = WALK_STRIDE;
        if (intent.getSprint()) {
            stride = SPRINT_STRIDE;
        }
        // 意图里的前后、左右是相对视角的分量；反转路径层的换算得到世界方向。
        double worldX = sideways * cosine - forward * sine;
        double worldZ = forward * cosine + sideways * sine;
        Vec3 next = subject.position().add(worldX * stride, 0, worldZ * stride);
        subject.setPos(next);
        BlockPos block = BlockPos.containing(next);
        context.assertTrue(context.getLevel().getBlockState(block).isAir(), "玩家被引进了墙里：" + next);
    }
}
