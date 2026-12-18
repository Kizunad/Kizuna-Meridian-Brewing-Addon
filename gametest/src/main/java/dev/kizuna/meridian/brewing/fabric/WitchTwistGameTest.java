package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.BrewUse;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.technique.fabric.TechniqueFabric;
import dev.kizuna.meridian.technique.fabric.world.TechniqueSettleFeel;
import dev.kizuna.meridian.technique.protocol.pb.TechniqueMessages.BrewTechniqueParameters;
import dev.kizuna.meridian.technique.protocol.pb.TechniqueMessages.Quantity;
import dev.kizuna.meridian.technique.protocol.pb.TechniqueMessages.Unit;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Witch;

/**
 * 第③批（TWIST-WIRING）：巫药写了却没生效的两式各一条。
 * 泼引截击、噀催升档都是本仓的结算代码（BrewTechniqueUse.fan、BrewResidues.trigger）。主线上跑，这两条全红。
 */
public final class WitchTwistGameTest {
    private static final int TIMEOUT = 200;
    /** 泼引第 17 刻泼出去；对手晚 10 刻起掷引（起手 20 刻），泼到时它还在起手里。 */
    private static final int OPPONENT_DELAY = 10;
    private static final int FAN_EFFECT = 17;
    private static final double TARGET_DISTANCE = 2;
    private static final double NEAR = 1.5;
    private static final double LANE = 4;
    private static final int SPAWN_HEIGHT = 3;
    private static final String PART = "chest";
    private static final double SEED_DOSE = 1;
    private static final double HALF = 0.5;
    private static final double MIST_RANGE = 16;

    @GameTest(maxTicks = TIMEOUT)
    public void flingSeedInterceptsAWindUp(GameTestHelper context) {
        // 截击：对手正在起手掷引，泼引泼中它，那一式当场断掉、响截击声。
        WitchBrewGameTest.ready(context, witch -> WitchBrewGameTest.ready(context, opponent -> {
            opponent.snapTo(witch.getX(), witch.getY(), witch.getZ() + TARGET_DISTANCE, witch.getYRot() + 180, 0);
            List<String> heard = new CopyOnWriteArrayList<>();
            var listening = TechniqueSettleFeel.listen((name, at) -> {
                if (at.distanceTo(opponent.position()) < NEAR) {
                    heard.add(name);
                }
            });
            WitchBrewGameTest.hold(witch, BrewKind.ARMOR_ROT, BrewQuality.COMMON, BrewUse.SPLASH);
            WitchBrewGameTest.cast(context, witch, "fling_seed");
            context.runAfterDelay(OPPONENT_DELAY, () -> {
                WitchBrewGameTest.hold(opponent, BrewKind.ARMOR_ROT, BrewQuality.COMMON, BrewUse.SPLASH);
                WitchBrewGameTest.cast(context, opponent, "lob_seed");
                context.assertTrue("WINDUP".equals(window(opponent)), "对手起掷引后不在起手：" + window(opponent));
            });
            context.runAfterDelay(FAN_EFFECT + 1, () -> {
                listening.close();
                context.assertTrue(heard.contains("intercept"), "泼引泼中起手的人没响截击：" + heard);
                context.assertTrue(window(opponent).isEmpty(), "截击：对手那一式没断 " + window(opponent));
                BrewingTestPlayers.close(opponent);
                WitchBrewGameTest.finish(context, witch);
            });
        }));
    }

    @GameTest(maxTicks = TIMEOUT)
    public void sprayTriggerFlaresAGradeHigherOnABrewStillWorking(GameTestHelper context) {
        // 接续：两人身上都有同一个施药者的蚀甲药引；一人身上那味药还在发作，催发出来高一档，另一人照原品质。
        Witch source = context.spawnWithNoFreeWill(EntityTypes.WITCH, new BlockPos(1, SPAWN_HEIGHT, 1));
        source.setNoAi(true /* noAi */);
        var working = villager(context, source, 0);
        var settled = villager(context, source, LANE);
        BrewBodyEffects.apply(working, application(source, working));
        context.assertTrue(working.hasEffect(BrewingEffects.ARMOR_ROT), "先下的蚀甲没在发作");
        context.assertTrue(!settled.hasEffect(BrewingEffects.ARMOR_ROT), "对照身上不该有蚀甲");
        for (LivingEntity target : List.of(working, settled)) {
            BrewResidues.seed(target, application(source, target), List.of(PART), SEED_DOSE);
        }
        int count = BrewResidues.trigger(source, BrewKind.ARMOR_ROT, BrewTechniqueParameters.newBuilder()
                .setStrengthMultiplier(HALF).setDurationMultiplier(HALF)
                .setRange(Quantity.newBuilder().setValue(MIST_RANGE).setUnit(Unit.METER)).build());
        context.assertTrue(count == 2, "两人的药引没都催发：" + count);
        int plain = grade(settled);
        int raised = grade(working);
        context.assertTrue(plain == BrewQuality.COMMON.componentValue(), "对照没照原品质发作：" + plain);
        context.assertTrue(raised == BrewQuality.COMMON.componentValue() + 1,
                "那味药还在发作，催发没高一档：" + raised + "（对照 " + plain + "）");
        BrewResidues.clear(working.getUUID());
        BrewResidues.clear(settled.getUUID());
        context.succeed();
    }

    private static BrewBodyEffects.Application application(LivingEntity source, LivingEntity target) {
        // 普通品质的喷溅蚀甲，打在目标身上。
        return new BrewBodyEffects.Application(BrewKind.ARMOR_ROT, BrewQuality.COMMON, BrewUse.FAN,
                target.position(), source);
    }

    private static LivingEntity villager(GameTestHelper context, LivingEntity source, double east) {
        // 有真实身体的静止村民，站在施药者南边两格，两人隔开一条道。
        var target = context.spawnWithNoFreeWill(EntityTypes.VILLAGER, new BlockPos(1, SPAWN_HEIGHT, 1));
        target.setNoAi(true /* noAi */);
        target.setNoGravity(true /* noGravity */);
        target.setPos(source.getX() + east, source.getY(), source.getZ() + TARGET_DISTANCE);
        BrewBodyHost.inspect(target).orElseThrow();
        return target;
    }

    private static int grade(LivingEntity target) {
        // 蚀甲状态的等级就是药的品质档位；没有状态记 -1。
        var effect = target.getEffect(BrewingEffects.ARMOR_ROT);
        return effect == null ? -1 : effect.getAmplifier();
    }

    private static String window(LivingEntity entity) {
        // 此刻在起手（WINDUP）、收招（RECOVERY）还是都不在（NONE）；没在出式是空串。
        return TechniqueFabric.service().castWindow(entity.getUUID())
                .map(window -> window.window().name()).orElse("");
    }
}
