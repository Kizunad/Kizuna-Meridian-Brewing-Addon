package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.client.FurnaceBuildPane;
import dev.kizuna.meridian.brewing.client.FurnaceBuildScreen;
import dev.kizuna.meridian.brewing.fabric.PillTierTwoScenes;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * 实拍二阶丹炉：仓里的结构模板摆在场地上，起火前、炼丹中、停火后各拍近景和远景，看冒不冒烟、有没有火光、停了火收不收；
 * 另拍炉盖刚离炉口、盖着、掀到一边时的近景，看盖子是不是一直看得见。最后开「搭法」翻到二阶丹炉，每一步演完拍一张。
 * 帧名前缀 alchemy_tier2。
 */
public final class AlchemyTierTwoClientTest implements FabricClientGameTest {
    private static final String SCENE = "alchemy_tier2";
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 960;
    private static final BlockPos CORNER = new BlockPos(-2, 0, -3);
    private static final BlockPos CORE = new BlockPos(0, 2, 0);
    private static final Vec3 FRONT_EYE = new Vec3(0.5, 3.2, 4.6);
    private static final Vec3 OBLIQUE_EYE = new Vec3(5.6, 5.4, 5.2);
    private static final Vec3 WHOLE_AT = new Vec3(0.5, 2.4, -0.5);
    private static final int FORM_TICKS = 30;
    /** 搭法用宽窗口拍，和玩家平时看到的一样，底板不会被切掉。 */
    private static final int DEMO_HEIGHT = 720;
    /** 起火后等烟和火光出来：烟一团停留四到六秒，等它在炉顶连成一柱。 */
    private static final int BURN_TICKS = 160;
    /** 停火后等烟和火苗散完。 */
    private static final int COOL_TICKS = 160;
    /** 搭法一共六步，演到最后停住；一步最长 80 刻，留足余量。 */
    private static final int DEMO_STEPS = 6;
    private static final int DEMO_STEP_TICKS = 200;
    /** 一步演到这个进度，方块搭完、框也标出来了。 */
    private static final double STEP_LATE = 0.85;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        try (var world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            stage.clear();
            BlockPos corner = stage.block(CORNER);
            BlockPos core = stage.block(CORE);
            stage.onServer(server -> PillTierTwoScenes.build(server.overworld(), corner));
            stage.spectate();
            stage.pause(FORM_TICKS);
            both(stage, "idle");
            // 掀到一边放在最后：真炼的时候，投完药到封炉之前盖就是斜放着的。
            for (String lid : new String[] {"RAISED", "CLOSED", "WEST"}) {
                stage.onServer(server -> PillTierTwoScenes.lid(server.overworld(), core, lid));
                stage.pause(2);
                stage.look(stage.at(FRONT_EYE), stage.center(CORE));
                stage.shoot("alchemy_tier2_lid_" + lid.toLowerCase(java.util.Locale.ROOT));
            }
            String started = stage.computeOnServer(server -> PillTierTwoScenes.start(server.overworld(), core,
                    server.getPlayerList().getPlayers().getFirst()));
            if (!"2/GENTLE_FIRE".equals(started)) {
                throw new AssertionError("二阶炉没起成火：" + started);
            }
            stage.pause(BURN_TICKS);
            both(stage, "brewing");
            stage.onServer(server -> PillTierTwoScenes.lid(server.overworld(), core, "CLOSED"));
            stage.look(stage.at(FRONT_EYE), stage.at(WHOLE_AT));
            stage.shoot("alchemy_tier2_brewing_sealed");
            stage.onServer(server -> PillTierTwoScenes.stop(server.overworld(), core,
                    server.getPlayerList().getPlayers().getFirst()));
            stage.pause(COOL_TICKS);
            both(stage, "after");
            demo(context, stage);
        }
    }

    private static void demo(ClientGameTestContext context, Stage stage) {
        // 和炉窗里点「搭法」是同一个画面，换到二阶丹炉那一面。
        context.getInput().resizeWindow(WIDTH, DEMO_HEIGHT);
        context.runOnClient(client -> {
            client.gui.setScreen(BuildTabsClientTest.screen(false));
            ((FurnaceBuildScreen) client.gui.screen()).pane().select(FurnaceBuildPane.PILL_FURNACE);
        });
        for (int step = 0; step < DEMO_STEPS; step++) {
            int wanted = step;
            context.waitFor(client -> {
                var timeline = ((FurnaceBuildScreen) client.gui.screen()).pane().scene().orElseThrow().view()
                        .timeline();
                return timeline.finished() || timeline.step() == wanted && timeline.stepProgress(0) >= STEP_LATE;
            }, DEMO_STEP_TICKS);
            stage.shoot("alchemy_tier2_demo_" + (step + 1));
        }
        context.runOnClient(client -> client.gui.setScreen(null));
    }

    private static void both(Stage stage, String name) {
        // 正面看炉心，斜面看整座炉。
        stage.look(stage.at(FRONT_EYE), stage.at(WHOLE_AT));
        stage.shoot("alchemy_tier2_" + name + "_front");
        stage.look(stage.at(OBLIQUE_EYE), stage.at(WHOLE_AT));
        stage.shoot("alchemy_tier2_" + name + "_oblique");
    }
}
