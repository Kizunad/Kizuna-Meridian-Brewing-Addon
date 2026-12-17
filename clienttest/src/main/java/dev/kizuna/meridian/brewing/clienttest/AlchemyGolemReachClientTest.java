package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.fabric.AlchemyGolemScenes;
import dev.kizuna.meridian.brewing.fabric.GolemWorkPose;
import java.util.Locale;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.phys.Vec3;

/**
 * 定丹炉傀儡站位：封炉、开炉取丹两段手往前伸得最远，按几种离墙距离各放一遍，从侧面看手穿不穿炉壁。
 * 炉壁用石墙（不透明，穿了一眼看得出手没进墙里）；侧面机位贴着墙面平拍，帧前缀 alc_reach_<距离>_<段>。
 */
public final class AlchemyGolemReachClientTest implements FabricClientGameTest {
    private static final int WIDTH = 960;
    private static final int HEIGHT = 540;
    private static final int TAIL_TICKS = 6;
    private static final double[] GAPS = {0.45, 0.6, 0.75, 0.9};
    private static final GolemWorkPose[] CLIPS = {GolemWorkPose.ALCHEMY_SEAL, GolemWorkPose.ALCHEMY_TAKE};
    private static final int[] TICKS = {24, 28};

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected("golem_alchemy_reach")) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        try (var world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            stage.clear();
            // 炉壁：z −1 一面石砖，高 4 格；墙面在 z = 0（相对）。
            stage.fill(new BlockPos(-2, 0, -1), new BlockPos(2, 3, -1), "stone_bricks");
            stage.fill(new BlockPos(-2, 0, 0), new BlockPos(2, 0, 0), "air");
            Vec3 feet = stage.at(new Vec3(0.5, 1.0, GAPS[0]));
            stage.summon("copper_golem", feet, "{NoAI:1b,NoGravity:1b,Rotation:[180f,0f]}");
            context.waitTicks(10);
            UUID id = stage.computeOnServer(server -> {
                for (Entity entity : server.overworld().getAllEntities()) {
                    if (entity instanceof CopperGolem) {   // 场地清过，只有这一只
                        return entity.getUUID();
                    }
                }
                return null;
            });
            if (id == null) {
                throw new AssertionError("铜傀儡没生出来");
            }
            for (double gap : GAPS) {
                Vec3 at = stage.at(new Vec3(0.5, 1.0, gap));
                stage.command(String.format(Locale.ROOT, "tp %s %.3f %.3f %.3f 180 0", id, at.x, at.y, at.z));
                Vec3 body = at.add(0, 0.55, 0);
                // 侧面：从东边平视，视线和墙面平行，墙面那条竖线就是界。
                stage.look(new Vec3(body.x + 2.2, body.y + 0.3, stage.at(Vec3.ZERO).z + 0.2), body.add(0, 0, -0.25));
                stage.onServer(server -> AlchemyGolemScenes.play(server.overworld(), id, CLIPS[0]));
                context.waitTicks(TICKS[0] + TAIL_TICKS);
                for (int clip = 0; clip < CLIPS.length; clip++) {
                    GolemWorkPose pose = CLIPS[clip];
                    String prefix = String.format(Locale.ROOT, "alc_reach_%03d_%s",
                            Math.round(gap * 100), pose.name().toLowerCase(Locale.ROOT));
                    try (var film = new FurnaceFilm(context, prefix)) {
                        stage.onServer(server -> AlchemyGolemScenes.play(server.overworld(), id, pose));
                        context.waitTicks(TICKS[clip] + TAIL_TICKS);
                    }
                }
            }
        }
    }
}
