package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.fabric.FurnaceModelScenes;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * 铜傀儡在整座放下的三阶药炉、三阶丹炉上各做完一整轮，是 {@link FurnaceGolemClientTest}、{@link AlchemyKeeperClientTest}
 * 的模型炉版本，拍法一样，帧前缀 golem_model、keeper_model。
 */
public final class FurnaceGolemModelClientTest implements FabricClientGameTest {
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;
    private static final int MOUTHS = 4;
    private static final BlockPos CORE = BlockPos.ZERO;
    /** 三阶药炉朝南放时正面中间那一格锅沿。 */
    private static final BlockPos RIM = new BlockPos(0, 2, 2);
    /** 药炉的镜头对着炉子正中，站在傀儡这一侧的斜上方：离炉心多远、高多少、偏开多少度；整座炉连箱子都在画面里。 */
    private static final double OUTSIDE = 7.0;
    private static final double ABOVE = 5.0;
    private static final double MIDDLE = 1.2;
    private static final float ASIDE = (float) Math.toRadians(35);
    /** 丹炉的镜头从头到尾不动：斜上方，从台脚到盖顶都在画面里，炉门和傀儡的手也看得见。 */
    private static final Vec3 PILL_EYE = new Vec3(6.6, 6.6, 8.4);
    private static final Vec3 PILL_AT = new Vec3(0.5, 4.2, 0.5);
    private static final AlchemyKeeperClientTest.Shot KEEPER = new AlchemyKeeperClientTest.Shot("keeper_model",
            new BlockPos(-2, 0, 6), PILL_EYE, PILL_AT, PILL_EYE, PILL_AT);

    @Override
    public void runTest(ClientGameTestContext context) {
        boolean medicine = Stage.selected("golem_furnace_model");
        boolean pill = Stage.selected("golem_keeper_model");
        if (!medicine && !pill) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        // 两座炉各开一个世界：同一片地上两座炉会互相抢傀儡。
        if (medicine) {
            try (var world = context.worldBuilder().create()) {
                Stage stage = ground(context, world);
                BlockPos core = stage.block(CORE);
                Vec3 middle = Vec3.atBottomCenterOf(core).add(0, MIDDLE, 0);
                stage.onServer(server -> {
                    FurnaceModelScenes.medicine(server.overworld(), 3, core);
                    FurnaceModelScenes.kindle(server.overworld(), 3, core, MOUTHS);
                });
                stage.settle();
                FurnaceGolemClientTest.film(context, stage, stage.block(RIM), "golem_model",
                        golem -> outside(golem, middle), golem -> middle);
            }
        }
        if (pill) {
            try (var world = context.worldBuilder().create()) {
                Stage stage = ground(context, world);
                BlockPos core = stage.block(CORE);
                stage.onServer(server -> {
                    FurnaceModelScenes.pill(server.overworld(), core);
                    FurnaceModelScenes.braziers(server.overworld(), core, true, false);
                });
                stage.settle();
                AlchemyKeeperClientTest.film(context, stage, core, KEEPER);
            }
        }
    }

    /** 傀儡绕着炉子走，镜头跟着绕，始终和它在炉子的同一侧，不会被炉身挡住、也不会钻进锅里。 */
    private static Vec3 outside(Vec3 golem, Vec3 middle) {
        Vec3 away = new Vec3(golem.x - middle.x, 0, golem.z - middle.z).normalize();
        return middle.add(away.scale(OUTSIDE).yRot(ASIDE)).add(0, ABOVE, 0);
    }

    private static Stage ground(ClientGameTestContext context,
                                net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext world) {
        Stage stage = Stage.prepare(context, world);
        stage.clear();
        stage.command("difficulty peaceful");
        stage.command("gamerule advance_time false");
        return stage;
    }
}
