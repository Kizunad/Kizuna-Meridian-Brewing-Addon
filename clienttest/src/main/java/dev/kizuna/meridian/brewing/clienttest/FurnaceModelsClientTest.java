package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.client.FurnaceBuildPane;
import dev.kizuna.meridian.brewing.fabric.FurnaceModelScenes;
import dev.kizuna.meridian.brewing.fabric.FurnaceScenes;
import dev.kizuna.meridian.brewing.server.BrewForm;
import dev.kizuna.meridian.brewing.server.BrewKind;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 实拍整座放下的三座药炉和三阶丹炉，炉前站着玩家当比例尺：白天没点火；黄昏熬着，小火、旺火各一次；
 * 药炉再从锅口上方看汤面，拍一段汤、气泡、热气和长勺；三阶丹炉拍阳火、阴火。另拍五件物品在快捷栏里的样子，
 * 和「用法」五面示范的每一步。
 * 帧名前缀 furnace_models。
 */
public final class FurnaceModelsClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(FurnaceModelsClientTest.class);
    private static final String SCENE = "furnace_models";
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 960;
    private static final BlockPos CORE = BlockPos.ZERO;
    private static final int TIERS = 3;
    private static final int DUSK = 12_900;
    private static final int SETTLE = 40;
    /** 小火、旺火各等这么久再拍：烟起来、汤热起来。 */
    private static final int BURN_TICKS = 160;
    private static final int FILM_TICKS = 120;
    private static final int STIR_AT = 20;
    private static final double SIMMERING = 70;
    private static final double BOILING = 95;
    private static final int WARM_SECONDS = 90;
    /** 各阶药炉的锅沿格（炉正面朝南时）和锅心、汤面高度，单位格。 */
    private static final List<BlockPos> RIMS = List.of(new BlockPos(0, 1, 0), new BlockPos(1, 1, 0),
            new BlockPos(0, 2, 2));
    private static final List<Vec3> POTS = List.of(new Vec3(0, 1.3, 1), new Vec3(0.5, 1.9, 0.5),
            new Vec3(0.5, 2.4, 0.5));
    /** 看整座炉时镜头离炉心多远。 */
    private static final double[] FAR = {4.2, 5.2, 8.4, 12.5};

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        try (var world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            stage.command("difficulty peaceful");
            stage.command("gamerule advance_time false");
            for (int tier = 1; tier <= TIERS; tier++) {
                medicine(context, stage, tier);
            }
            pill(context, stage);
            items(stage);
            for (int page = 1; page <= FurnaceBuildPane.GREAT_PILL_FURNACE; page++) {
                PillPlacedClientTest.demo(context, stage, page, "furnace_models_demo" + page + "_");
            }
        }
    }

    private static void medicine(ClientGameTestContext context, Stage stage, int tier) {
        // 先白天冷炉，再黄昏熬着：一口火是小火，全点着是旺火。
        stage.clear();
        stage.command("time set noon");
        BlockPos core = stage.block(CORE);
        BlockPos rim = stage.block(RIMS.get(tier - 1));
        Vec3 pot = POTS.get(tier - 1);
        String name = "med" + tier;
        double far = FAR[tier - 1];
        stage.onServer(server -> FurnaceModelScenes.medicine(server.overworld(), tier, core));
        stand(context, stage, new Vec3(-far * 0.42, 0, far * 0.5), pot);
        stills(context, stage, name + "_cold_day", pot, far);
        BrewKind kind = tier == 2 ? BrewKind.ARMOR_ROT : BrewKind.BITTER_YELLOW;
        stage.onServer(server -> FurnaceModelScenes.kindle(server.overworld(), tier, core, 1));
        // 蚀甲水没有饮用的，熬成泼的。
        BrewForm form = tier == 2 ? BrewForm.SPLASH : BrewForm.DRINK;
        stage.onServer(server -> FurnaceScenes.foreignBrew(server.overworld(), rim, kind, form));
        warm(stage, tier, core, SIMMERING);
        stage.command("time set " + DUSK);
        stage.pause(BURN_TICKS);
        stills(context, stage, name + "_low_dusk", pot, far);
        stage.onServer(server -> FurnaceModelScenes.kindle(server.overworld(), tier, core, 4));
        warm(stage, tier, core, BOILING);
        stage.pause(BURN_TICKS);
        stills(context, stage, name + "_high_dusk", pot, far);
        // 汤面近景：滚着的一锅。
        stage.command("time set noon");
        soup(context, stage, name + "_soup", pot, far, () -> stage.pause(FILM_TICKS));
        // 换一块地方新立一座空炉，点锅沿添水：水涨上来，长勺跟着搅。
        stage.clear();
        BlockPos beside = stage.block(CORE.east());
        BlockPos besideRim = stage.block(RIMS.get(tier - 1).east());
        stage.onServer(server -> FurnaceModelScenes.medicine(server.overworld(), tier, beside));
        stage.pause(SETTLE);
        soup(context, stage, name + "_pour", pot.add(1, 0, 0), far, () -> {
            for (int bucket = 0; bucket < 2; bucket++) {
                stage.pause(STIR_AT);
                stage.onServer(server -> FurnaceScenes.offerRim(server.getPlayerList().getPlayers().getFirst(),
                        besideRim, new ItemStack(Items.WATER_BUCKET)));
                stage.pause(FILM_TICKS / 2 - STIR_AT + SETTLE);
            }
        });
    }

    private static void warm(Stage stage, int tier, BlockPos core, double degrees) {
        double reached = stage.computeOnServer(server -> FurnaceModelScenes.warm(server.overworld(), tier, core,
                degrees, WARM_SECONDS));
        LOGGER.info("[模型炉] 药炉 {} 阶热到 {} 度", tier, Math.round(reached));
    }

    /** 从锅口上方和侧面各拍一段。 */
    private static void soup(ClientGameTestContext context, Stage stage, String name, Vec3 pot, double far,
                             Runnable play) {
        Vec3 over = stage.at(pot.add(far * 0.12, far * 0.42, far * 0.36));
        Vec3 low = stage.at(pot.add(far * 0.5, far * 0.2, far * 0.42));
        try (var film = new TwoViewFilm(context, List.of(new TwoViewFilm.View("over", over, stage.at(pot)),
                new TwoViewFilm.View("side", low, stage.at(pot))))) {
            film.roll("furnace_models_" + name);
            play.run();
            film.cut();
        }
    }

    private static void pill(ClientGameTestContext context, Stage stage) {
        stage.clear();
        stage.command("time set noon");
        BlockPos core = stage.block(CORE);
        Vec3 middle = new Vec3(0.5, 3.6, 0.5);
        double far = FAR[TIERS];
        stage.onServer(server -> FurnaceModelScenes.pill(server.overworld(), core));
        // 站在正面台阶下。
        stand(context, stage, new Vec3(-2.6, 0, 6.4), middle);
        stills(context, stage, "pill3_cold_day", middle, far);
        stage.command("time set " + DUSK);
        for (boolean soul : new boolean[] {false, true}) {
            stage.onServer(server -> FurnaceModelScenes.braziers(server.overworld(), core, true, soul));
            stage.pause(SETTLE);
            stills(context, stage, "pill3_" + (soul ? "soul" : "sun") + "_dusk", middle, far);
        }
    }

    private static void items(Stage stage) {
        // 五座炉排在快捷栏里，手上拿着三阶丹炉。
        stage.clear();
        stage.command("time set noon");
        stage.play();
        List<String> names = List.of("medicine_furnace_lv1", "medicine_furnace_lv2", "medicine_furnace_lv3",
                "pill_furnace_lv2", "pill_furnace_lv3");
        for (int slot = 0; slot < names.size(); slot++) {
            stage.hand("hotbar." + slot, "meridian_brewing:" + names.get(slot));
        }
        for (int slot = 0; slot < names.size(); slot++) {
            stage.selectHotbar(slot);
            stage.look(stage.at(new Vec3(0.5, 1.62, 6)), stage.at(new Vec3(0.5, 1.2, 0)));
            stage.shoot("furnace_models_item_" + (slot + 1));
        }
        for (int slot = 0; slot < names.size(); slot++) {
            stage.hand("hotbar." + slot, "air");
        }
    }

    /** 玩家站在炉子旁边，脸朝炉子，手里空着。 */
    private static void stand(ClientGameTestContext context, Stage stage, Vec3 feet, Vec3 target) {
        stage.play();
        stage.hideHud();
        stage.look(stage.at(feet.add(0, 1.62, 0)), stage.at(target));
        context.runOnClient(client -> {
            client.player.setYBodyRot(client.player.getYRot());
            client.player.yBodyRotO = client.player.getYRot();
        });
        stage.pause(SETTLE);
    }

    /** 同一时刻从斜前、斜后、上方各拍一张，玩家都在画里。 */
    private static void stills(ClientGameTestContext context, Stage stage, String name, Vec3 middle, double far) {
        stage.cameraNow(CameraType.THIRD_PERSON_BACK);
        var views = List.of(
                new TwoViewFilm.View("front", middle.add(far * 0.55, far * 0.32, far * 0.85), middle),
                new TwoViewFilm.View("back", middle.add(-far * 0.6, far * 0.42, -far * 0.8), middle),
                new TwoViewFilm.View("top", middle.add(far * 0.1, far * 0.8, far * 0.5), middle));
        for (var view : views) {
            var pose = CameraPin.Pose.looking(stage.at(view.eye()), stage.at(view.target()));
            context.runOnClient(client -> CameraPin.set(pose));
            stage.settle();
            stage.shoot("furnace_models_" + name + "_" + view.name());
        }
        context.runOnClient(client -> CameraPin.set(null));
        stage.cameraNow(CameraType.FIRST_PERSON);
    }
}
