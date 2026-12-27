package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.client.FurnaceBuildPane;
import dev.kizuna.meridian.brewing.client.FurnaceBuildScreen;
import dev.kizuna.meridian.brewing.fabric.PillMotionScenes;
import dev.kizuna.meridian.brewing.fabric.PillPlacedScenes;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * 实拍整座放下的二阶丹炉，炉门前一直站着玩家当比例尺，用真丹方养心丹从投药炼到取丹：
 * 白天没点火，黄昏文火、武火（盖移开）、封炉温养（盖着）、只点阴火盆，各拍斜前、斜后、低处；
 * 掀盖投药、文火诀、武火诀、封炉、取丹、出丹渣各拍一段三机位的帧。养心丹用阳火，只点阳火盆，机位也在阳火盆这一侧；
 * 盖升到最高时离地七格多，三个机位都要把它框进去。
 * 另拍手里和快捷栏上的物品，以及示范页的每一步。静图前缀 pill_placed；动作帧的机位名带 lv2，不和一阶那一场重名。
 * 只点阴火盆的一组静图把机位左右对调，看得见右边的火盆。
 */
public final class PillPlacedClientTest implements FabricClientGameTest {
    private static final String SCENE = "pill_placed";
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 960;
    private static final int DEMO_HEIGHT = 720;
    private static final BlockPos CORE = BlockPos.ZERO;
    /** 站在台面上，离炉门半格多；台面高一格。 */
    private static final Vec3 EYE = new Vec3(0.5, 2.62, 2.6);
    private static final Vec3 DOOR = new Vec3(0.5, 2.5, 2.0);
    private static final Vec3 WHOLE = new Vec3(0.5, 3.0, 0.6);
    // 机位都从台角灯柱旁边的空当看进去：火盆、人的手、升到顶的盖三样都不被挡。
    private static final Vec3 FRONT_EYE = new Vec3(-7.0, 5.2, 6.2);
    private static final Vec3 BACK_EYE = new Vec3(7.6, 5.6, -7.6);
    private static final Vec3 LOW_EYE = new Vec3(-6.4, 1.7, 5.2);
    private static final Vec3 SIDE_EYE = new Vec3(-7.0, 4.2, -1.0);
    private static final Vec3 SIDE_AT = new Vec3(0.5, 3.6, 1.0);
    private static final Vec3 NEAR_EYE = new Vec3(-5.2, 5.0, 5.0);
    private static final Vec3 NEAR_AT = new Vec3(0.5, 3.7, 1.2);
    private static final Vec3 ITEM_EYE = new Vec3(0.5, 1.62, 9);
    private static final int DUSK = 12_900;
    private static final int FORM_TICKS = 40;
    /** 身子转正以后先等一会儿再起播。 */
    private static final int BODY_SETTLE = 30;
    /** 起火后等烟连成一柱。 */
    private static final int BURN_TICKS = 120;
    /** 养心丹：辅药 10 到 20 秒、引药 35 到 45 秒投。 */
    private static final double ACCESSORY_AT = 12;
    private static final double CATALYST_AT = 37;
    private static final int DEMO_STEP_TICKS = 240;
    private static final double STEP_LATE = 0.8;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            stage.clear();
            BlockPos core = stage.block(CORE);
            stage.command("difficulty peaceful");
            stage.command("gamerule advance_time false");
            stage.onServer(server -> PillPlacedScenes.build(server.overworld(), core));
            stage.play();
            stage.hand("weapon.mainhand", "meridian_brewing:pill_furnace_lv2");
            stage.look(stage.at(ITEM_EYE), stage.at(WHOLE));
            stage.shoot("pill_placed_item");
            stage.hand("weapon.mainhand", "air");
            stage.hideHud();
            stage.look(stage.at(EYE), stage.at(DOOR));
            context.runOnClient(client -> {
                client.player.setYBodyRot(client.player.getYRot());
                client.player.yBodyRotO = client.player.getYRot();
            });
            stage.pause(FORM_TICKS);
            stills(context, stage, "cold_day");
            stage.onServer(PillMotionScenes::learn);
            try (var film = new TwoViewFilm(context, List.of(
                    new TwoViewFilm.View("lv2_far", stage.at(FRONT_EYE), stage.at(WHOLE)),
                    new TwoViewFilm.View("lv2_side", stage.at(SIDE_EYE), stage.at(SIDE_AT)),
                    new TwoViewFilm.View("lv2_near", stage.at(NEAR_EYE), stage.at(NEAR_AT))))) {
                stage.pause(BODY_SETTLE);
                batch(context, stage, film, core);
                dross(context, stage, film, core);
            }
            demo(context, stage, FurnaceBuildPane.PILL_FURNACE, "pill_placed_demo_");
        }
    }

    private static void batch(ClientGameTestContext context, Stage stage, TwoViewFilm film, BlockPos core) {
        // 一炉从头炼到尾：白天投药起火，武火和温养在黄昏拍，取丹再换回白天。
        stage.onServer(server -> PillPlacedScenes.fires(server.overworld(), core, true, false));
        AlchemyMotionsClientTest.perform(stage, film, core, "minecraft:glistering_melon_slice", false,
                "alchemy_lid_raise");
        AlchemyMotionsClientTest.perform(stage, film, core, "minecraft:sweet_berries", false, null);
        AlchemyMotionsClientTest.perform(stage, film, core, null, false, "alchemy_fire_seal_wen");
        AlchemyMotionsClientTest.require(stage, core, PillFurnace.State.GENTLE_FIRE, "投齐空手一点没起火");
        stage.command("time set " + DUSK);
        stage.pause(BURN_TICKS);
        stills(context, stage, "gentle_dusk");
        AlchemyMotionsClientTest.strongFire(stage, film, core, () -> { });
        reach(stage, core, PillFurnace.State.STRONG_FIRE, ACCESSORY_AT, "辅药时窗");
        AlchemyMotionsClientTest.perform(stage, film, core, "minecraft:honey_bottle", false, null);
        stills(context, stage, "strong_dusk");
        reach(stage, core, PillFurnace.State.STRONG_FIRE, CATALYST_AT, "引药时窗");
        AlchemyMotionsClientTest.perform(stage, film, core, "minecraft:golden_apple", false, null);
        reach(stage, core, PillFurnace.State.AWAITING_SEAL, 0, "等封炉");
        AlchemyMotionsClientTest.perform(stage, film, core, null, false, "alchemy_lid_lower");
        AlchemyMotionsClientTest.require(stage, core, PillFurnace.State.TEMPERING, "封炉那段放完不在温养");
        stage.pause(BURN_TICKS);
        stills(context, stage, "sealed_dusk");
        reach(stage, core, PillFurnace.State.READY, 0, "温养走完");
        stage.command("time set noon");
        // 等客户端的天色也换过来再开拍。
        stage.pause(BODY_SETTLE);
        AlchemyMotionsClientTest.perform(stage, film, core, null, false, "alchemy_ding_take");
        if (stage.computeOnServer(PillMotionScenes::pillsCarried) <= 0) {
            throw new AssertionError("开炉以后背包里没有丹");
        }
    }

    /** 再起一炉，封了炉、温养没够就潜行强开，拍盖掀起又砸下、冒烟出丹渣；末了只点阴火盆拍一组静图。 */
    private static void dross(ClientGameTestContext context, Stage stage, TwoViewFilm film, BlockPos core) {
        AlchemyMotionsClientTest.perform(stage, film, core, "minecraft:glistering_melon_slice", false, null);
        AlchemyMotionsClientTest.perform(stage, film, core, "minecraft:sweet_berries", false, null);
        AlchemyMotionsClientTest.perform(stage, film, core, null, false, null);
        reach(stage, core, PillFurnace.State.STRONG_FIRE, ACCESSORY_AT, "第二炉的辅药时窗");
        AlchemyMotionsClientTest.perform(stage, film, core, "minecraft:honey_bottle", false, null);
        reach(stage, core, PillFurnace.State.STRONG_FIRE, CATALYST_AT, "第二炉的引药时窗");
        AlchemyMotionsClientTest.perform(stage, film, core, "minecraft:golden_apple", false, null);
        reach(stage, core, PillFurnace.State.AWAITING_SEAL, 0, "第二炉等封炉");
        AlchemyMotionsClientTest.perform(stage, film, core, null, false, null);
        AlchemyMotionsClientTest.require(stage, core, PillFurnace.State.TEMPERING, "第二炉没封上");
        AlchemyMotionsClientTest.perform(stage, film, core, null, true, "alchemy_ding_fail");
        stage.command("time set " + DUSK);
        stage.onServer(server -> PillPlacedScenes.fires(server.overworld(), core, false, true));
        stage.pause(BURN_TICKS);
        stills(context, stage, "soul_dusk", true);
        stage.command("time set noon");
    }

    private static void reach(Stage stage, BlockPos core, PillFurnace.State state, double seconds, String what) {
        // 快进到炉子走到这一步、又过了这么多秒。
        AlchemyMotionsClientTest.waitUntil(stage, core, server -> PillMotionScenes.stage(server, core) == state
                && PillMotionScenes.stageSeconds(server, core) >= seconds, what);
    }

    /** 站在阳火盆这一侧拍。 */
    private static void stills(ClientGameTestContext context, Stage stage, String name) {
        stills(context, stage, name, false);
    }

    /** 同一时刻从斜前、斜后、低处各拍一张，玩家都在画里；{@code mirrored} 时机位左右对调，站到阴火盆那一侧。 */
    private static void stills(ClientGameTestContext context, Stage stage, String name, boolean mirrored) {
        stage.cameraNow(CameraType.THIRD_PERSON_BACK);
        var views = List.of(new TwoViewFilm.View("front", FRONT_EYE, WHOLE),
                new TwoViewFilm.View("back", BACK_EYE, WHOLE), new TwoViewFilm.View("low", LOW_EYE, WHOLE));
        for (var view : views) {
            Vec3 eye = mirrored ? new Vec3(2 * WHOLE.x - view.eye().x, view.eye().y, view.eye().z) : view.eye();
            var pose = CameraPin.Pose.looking(stage.at(eye), stage.at(view.target()));
            context.runOnClient(client -> CameraPin.set(pose));
            stage.settle();
            stage.shoot("pill_placed_" + name + "_" + view.name());
        }
        context.runOnClient(client -> CameraPin.set(null));
        stage.cameraNow(CameraType.FIRST_PERSON);
    }

    /** 和炉窗里点「用法」是同一个画面，换到 {@code page} 那一面，每一步演到后段拍一张。 */
    static void demo(ClientGameTestContext context, Stage stage, int page, String prefix) {
        context.getInput().resizeWindow(WIDTH, DEMO_HEIGHT);
        context.runOnClient(client -> {
            client.gui.setScreen(BuildTabsClientTest.screen(false));
            ((FurnaceBuildScreen) client.gui.screen()).pane().select(page);
        });
        int steps = context.computeOnClient(client -> ((FurnaceBuildScreen) client.gui.screen()).pane().scene()
                .orElseThrow().view().timeline().stepCount());
        for (int step = 0; step < steps; step++) {
            int wanted = step;
            context.waitFor(client -> {
                var timeline = ((FurnaceBuildScreen) client.gui.screen()).pane().scene().orElseThrow().view()
                        .timeline();
                return timeline.finished() || timeline.step() == wanted && timeline.stepProgress(0) >= STEP_LATE;
            }, DEMO_STEP_TICKS);
            stage.shoot(prefix + (step + 1));
        }
        context.runOnClient(client -> client.gui.setScreen(null));
    }
}
