package dev.kizuna.meridian.brewing.clienttest;

import com.mojang.blaze3d.platform.InputConstants;
import dev.kizuna.inventoryui.client.scene.ScenePane;
import dev.kizuna.inventoryui.client.scene.SceneProbe;
import dev.kizuna.inventoryui.client.scene.SceneRenderer;
import dev.kizuna.inventoryui.scene.SceneDocument.Cell;
import dev.kizuna.inventoryui.scene.SceneDocument.Tone;
import dev.kizuna.inventoryui.scene.SceneFrame;
import dev.kizuna.meridian.brewing.client.FurnaceBuildPane;
import dev.kizuna.meridian.brewing.client.FurnaceBuildScreen;
import dev.kizuna.meridian.brewing.client.FurnaceScreen;
import dev.kizuna.meridian.brewing.clienttest.FurnaceWindowClientTest.Play;
import dev.kizuna.meridian.brewing.fabric.FurnaceScenes;
import dev.kizuna.meridian.brewing.server.BrewKind;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalInt;
import java.util.function.Function;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 立体示范的真实客户端场景，窗口 1280×720、界面比例 2：炉窗里点「搭法」，一、二、三阶药炉各看一遍逐层搭起来，
 * 再切到单看一层；把一阶炉的一块锅壁换成玻璃，空手点它，弹出的图样上那一格套着红框；选苦黄膏、点「炼法」，
 * 看锅边的小场景一步一步演添水、投料、生火、收药。
 *
 * <p>每个时刻先核对示范自己报出来的内容（搭到第几层、有几个框、液面多高、有没有东西在飞），再截图，并数截图里
 * 示范画面那一块画上去的像素。三段各录一份连续帧（隔一刻一帧），帧号写进日志。</p>
 */
public final class Demo3dClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(Demo3dClientTest.class);
    private static final String SCENE = "demo3d";
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;
    private static final int GUI_SCALE = 2;
    private static final String KEY = "screen.meridian_brewing.";
    private static final String BUILD = KEY + "demo.build.";
    private static final int TIERS = 3;
    private static final int FILM_INTERVAL = 2;
    private static final int FILM_UNCAPPED = Integer.MAX_VALUE;
    private static final int ACTION_TIMEOUT = 60;
    /** 最长的一段示范（三阶搭法）不到 600 刻，留出余量。 */
    private static final int SCENE_TIMEOUT = 900;
    /** 示范画面里画上去的像素至少占这么多才算画出了东西；最小的锅边场景也远多于这个数。 */
    private static final double MIN_DRAWN_SHARE = 0.03;
    private static final double LATE = 0.85;
    /** 一阶炉摆在场地 (2, 0, 2)：场地里这一格是结构模板里 (0, 6, 4) 的那块锅壁。 */
    private static final BlockPos WRONG_BLOCK = new BlockPos(2, 6, 6);
    private static final Cell WRONG_CELL = new Cell(0, 6, 4);
    private static final String BITTER = BrewKind.BITTER_YELLOW.path();
    private static final String DRY_MOSS = "meridian_brewing:dry_moss";
    private static final int DRINK_STEPS = 10;
    private static final String START = "START";

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        try (var world = context.worldBuilder().create()) {
            Stage stage = FurnacesClientTest.prepare(context, world);
            FurnacesClientTest.enterCreativeFlight(stage);
            Play play = new Play(context, stage);
            FurnacesClientTest.approach(stage, FurnacesClientTest.SMALL);
            build(play);
            faults(play);
            steps(play);
        }
    }

    /** 示范镜头长，隔一刻拍一帧，播放时按每秒 10 帧放。 */
    private static FurnaceFilm film(Play play, String prefix) {
        // 用录像器自带的稀疏步长，不另写一套隔帧；示范总帧数有限，不设帧数闸。
        var film = new FurnaceFilm(play.context(), prefix, FILM_INTERVAL, FILM_UNCAPPED);
        film.dense(false /* value */);
        return film;
    }

    private static void build(Play play) {
        // 炉窗里点「搭法」先看这座炉自己那一阶，再点底下的按钮换二阶、三阶；每一阶从头看到搭完。
        FurnaceWindowClientTest.open(play, FurnacesClientTest.SMALL);
        expect(play.context().computeOnClient(client -> furnace(client).offersBuild()), "药炉的炉窗里应有搭法");
        try (var film = film(play, "demo_build")) {
            play.stage().clickButton(BUILD + "open");
            play.context().waitFor(client -> furnace(client).build().isPresent(), ACTION_TIMEOUT);
            for (int tier = 1; tier <= TIERS; tier++) {
                int first = film.frame();
                if (tier > 1) {
                    play.stage().clickButton(BUILD + "tier" + tier);
                }
                int shown = tier;
                expect(play.context().computeOnClient(client -> furnace(client).build().orElseThrow().shown())
                        == shown, "没有换到 " + tier + " 阶的搭法");
                watchBuild(play, tier);
                LOGGER.info("[示范] 建炉 {} 阶：帧 {}–{}", tier, first + 1, film.frame());
            }
        }
        soloLayer(play);
        play.context().getInput().pressKey(InputConstants.KEY_ESCAPE);
        play.stage().pause(2);
        expect(play.context().computeOnClient(client -> furnace(client).build().isEmpty()), "Esc 应先回到炉窗");
        FurnaceWindowClientTest.close(play);
    }

    private static void watchBuild(Play play, int tier) {
        // 三个时刻各拍一张：炉底刚铺完、砌锅沿标出投料口、全部搭完。方块一层比一层多，画上去的像素也跟着多。
        int steps = read(play, scene -> scene.view().timeline().stepCount());
        await(play, tier + " 阶炉底没有铺完", scene -> scene.view().timeline().step() == 1);
        int base = shot(play).mesh().blockCount();
        double baseShare = shoot(play, "demo_build_tier" + tier + "_1_base");
        expect(base > 0, tier + " 阶铺完炉底却一块方块都没有");
        int rimStep = steps - 2;
        await(play, tier + " 阶没有演到砌锅沿", scene -> scene.view().timeline().step() == rimStep
                && scene.view().timeline().stepProgress(0) >= LATE);
        List<SceneFrame.Mark> marks = shot(play).marks();
        expect(!marks.isEmpty() && marks.stream().allMatch(mark -> mark.tone() == Tone.PLACE),
                tier + " 阶砌锅沿时应标出留空的投料口 " + marks);
        expect(marks.getFirst().label().equals(BUILD + "label.feed"), tier + " 阶投料口的标签不对 " + marks);
        shoot(play, "demo_build_tier" + tier + "_2_rim");
        await(play, tier + " 阶没有搭完", scene -> scene.view().timeline().finished());
        int whole = shot(play).mesh().blockCount();
        double wholeShare = shoot(play, "demo_build_tier" + tier + "_3_done");
        expect(whole > base && wholeShare > baseShare, tier + " 阶搭完应比只铺炉底时方块多：" + base + " → " + whole
                + "，画面占比 " + baseShare + " → " + wholeShare);
        LOGGER.info("[示范] 建炉 {} 阶：{} 步，方块 {} → {}", tier, steps, base, whole);
    }

    private static void soloLayer(Play play) {
        // 切到只看一层：方块少了，别的层的框也不画。
        int whole = shot(play).mesh().blockCount();
        play.context().runOnClient(client -> scene(client).view().cycleLayer(1));
        play.stage().pause(2);
        OptionalInt layer = read(play, scene -> scene.view().soloLayer());
        expect(layer.isPresent(), "没有切到单看一层");
        int alone = shot(play).mesh().blockCount();
        expect(alone > 0 && alone < whole, "单看一层应只剩这一层的方块：" + alone + " / " + whole);
        shoot(play, "demo_build_layer");
        play.context().runOnClient(client -> scene(client).view().soloLayer(OptionalInt.empty()));
    }

    private static void faults(Play play) {
        // 把一阶炉的一块锅壁换成玻璃再空手点锅沿：服务端除了在世界里标出错格，还把图样发来，弹出的示范上那一格是红框。
        BlockPos wrong = play.stage().block(WRONG_BLOCK);
        BlockPos rim = play.stage().block(FurnacesClientTest.SMALL.rim());
        var original = play.stage().computeOnServer(server -> server.overworld().getBlockState(wrong));
        play.stage().place(WRONG_BLOCK, "glass");
        play.context().waitFor(client -> client.hitResult instanceof BlockHitResult hit
                && hit.getBlockPos().equals(rim), ACTION_TIMEOUT);
        try (var film = film(play, "demo_faults")) {
            play.stage().use();
            play.context().waitForScreen(FurnaceBuildScreen.class);
            play.stage().pause(ACTION_TIMEOUT);
            expect(read(play, scene -> scene.view().lastShot().isPresent()), "图样没有画出来");
            int page = play.context().computeOnClient(client -> buildScreen(client).pane().shown());
            expect(page == FurnaceBuildPane.FAULTS, "点到缺损的炉应先看不对的格子，现在是 " + page);
            List<SceneFrame.Mark> marks = shot(play).marks();
            expect(marks.size() == 1 && marks.getFirst().tone() == Tone.WRONG, "应只有一个红框 " + marks);
            expect(marks.getFirst().box().min().equals(WRONG_CELL) && marks.getFirst().box().max().equals(WRONG_CELL),
                    "红框没有落在换掉的那一格 " + marks);
            shoot(play, "demo_faults");
            LOGGER.info("[示范] 错格：帧 1–{}", film.frame());
        }
        play.context().runOnClient(client -> client.gui.screen().onClose());
        play.stage().settle();
        expect(play.context().computeOnClient(client -> client.gui.screen() == null), "关掉图样应回到游戏");
        play.stage().onServer(server -> server.overworld().setBlock(wrong, original, Block.UPDATE_ALL));
        play.stage().settle();
    }

    private static void steps(Play play) {
        // 读过苦黄膏、选方、添一桶水下主料，炉里走到投底料那一步；点「炼法」从头看锅边的小场景。
        play.stage().command("meridian progression recipes learn @a " + BITTER);
        FurnaceWindowClientTest.open(play, FurnacesClientTest.SMALL);
        play.stage().click(FurnaceWindowClientTest.recipeCenter(play, BITTER));
        BlockPos rim = play.stage().block(FurnacesClientTest.SMALL.rim());
        play.stage().onServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            FurnaceScenes.offerRim(player, rim, new ItemStack(Items.WATER_BUCKET));
            FurnaceScenes.offerRim(player, rim, new ItemStack(
                    BuiltInRegistries.ITEM.getValue(Identifier.parse(DRY_MOSS)), 2));
        });
        play.context().waitFor(client -> furnace(client).shown().steps(), ACTION_TIMEOUT * 2);
        try (var film = film(play, "demo_steps")) {
            play.stage().clickButton(KEY + "furnace.steps");
            play.context().waitFor(client -> furnace(client).steps().isPresent(), ACTION_TIMEOUT);
            watchSteps(play);
            LOGGER.info("[示范] 炼法：帧 1–{}", film.frame());
        }
        FurnaceWindowClientTest.close(play);
    }

    private static void watchSteps(Play play) {
        // 每一步的短字都比整句话短；添完水锅里有液面，投料时有东西在飞，起熬以后冒火苗和水泡。
        var texts = play.context().computeOnClient(client -> {
            var pane = furnace(client).steps().orElseThrow();
            var script = pane.scene().view().script();
            return List.of(script.captions().stream().map(Component::getString).toList(),
                    pane.sentences().stream().map(Component::getString).toList());
        });
        List<String> captions = texts.getFirst();
        List<String> sentences = texts.getLast();
        expect(captions.size() == DRINK_STEPS && sentences.size() == DRINK_STEPS, "饮用苦黄膏应有十步 " + captions);
        for (int step = 0; step < DRINK_STEPS; step++) {
            expect(!captions.get(step).isBlank() && captions.get(step).length() < sentences.get(step).length(),
                    "短字应比整句话短：「" + captions.get(step) + "」「" + sentences.get(step) + "」");
            LOGGER.info("[示范] 炼法第 {} 步：{} ｜ {}", step + 1, captions.get(step), sentences.get(step));
        }
        expect(shot(play).mesh().blockCount() > 0, "炼法示范里没有药炉");
        await(play, "添水那一步没有放完", scene -> scene.view().timeline().step() == 0
                && scene.view().timeline().stepProgress(0) >= LATE);
        expect(shot(play).frame().liquids().stream().anyMatch(liquid -> liquid.level() > 0), "添完水锅里没有液面");
        shoot(play, "demo_steps_1_water");
        await(play, "投主料时没有东西飞向锅口", scene -> scene.view().timeline().step() == 1
                && scene.view().lastShot().filter(found -> !found.items().isEmpty()).isPresent());
        shoot(play, "demo_steps_2_item");
        int start = play.context().computeOnClient(client -> {
            var timeline = furnace(client).steps().orElseThrow().timeline();
            for (int step = 0; step < timeline.getStepsCount(); step++) {
                if (timeline.getSteps(step).getAction().equals(START)) {
                    return step;
                }
            }
            throw new AssertionError("步骤里没有起熬 " + timeline);
        });
        await(play, "没有演到起熬", scene -> scene.view().timeline().step() == start
                && scene.view().timeline().stepProgress(0) >= LATE);
        expect(!shot(play).frame().emitters().isEmpty(), "起熬以后应冒火苗和水泡");
        shoot(play, "demo_steps_3_fire");
        await(play, "炼法没有演完", scene -> scene.view().timeline().finished());
        shoot(play, "demo_steps_4_done");
    }

    private static void await(Play play, String failure, Predicate<ScenePane> wanted) {
        // 示范自己按客户端刻往下演，等到想看的那一刻就把它停住，拍完再接着放。
        for (int tick = 0; tick < SCENE_TIMEOUT; tick++) {
            boolean reached = play.context().computeOnClient(client -> {
                ScenePane scene = scene(client);
                if (!wanted.test(scene)) {
                    return false;
                }
                scene.view().timeline().pause();
                return true;
            });
            if (reached) {
                return;
            }
            play.context().waitTick();
        }
        throw new AssertionError(failure + "：停在第 " + read(play, scene -> scene.view().timeline().step()) + " 步");
    }

    private static double shoot(Play play, String name) {
        // 光标挪到角上免得压出悬停，拍一张，数画面里画上去的像素；拍完接着放。
        play.context().getInput().setCursorPos(0, 0);
        play.stage().pause(2);
        ScreenRectangle area = read(play, ScenePane::stageArea);
        Path file = play.stage().shoot(name);
        double share = SceneProbe.drawnShare(file, area, GUI_SCALE);
        LOGGER.info("[示范] {}：画面里画上去的像素占 {}", name, share);
        expect(share >= MIN_DRAWN_SHARE, name + " 的示范画面是空的，画上去的像素只占 " + share);
        play.context().runOnClient(client -> {
            var timeline = scene(client).view().timeline();
            if (!timeline.playing() && !timeline.finished()) {
                timeline.toggle();
            }
        });
        return share;
    }

    private static SceneRenderer.Shot shot(Play play) {
        return read(play, scene -> scene.view().lastShot().orElseThrow());
    }

    private static <T> T read(Play play, Function<ScenePane, T> reader) {
        return play.context().computeOnClient(client -> reader.apply(scene(client)));
    }

    private static ScenePane scene(Minecraft client) {
        // 现在开着的那一面示范：独立的图样画面，或者炉窗里的炼法、搭法。
        if (client.gui.screen() instanceof FurnaceBuildScreen build) {
            return build.pane().scene().orElseThrow();
        }
        FurnaceScreen furnace = furnace(client);
        if (furnace.steps().isPresent()) {
            return furnace.steps().get().scene();
        }
        return furnace.build().orElseThrow().scene().orElseThrow();
    }

    private static FurnaceScreen furnace(Minecraft client) {
        if (client.gui.screen() instanceof FurnaceScreen screen) {
            return screen;
        }
        throw new AssertionError("炉窗没有开着，现在是 " + client.gui.screen());
    }

    private static FurnaceBuildScreen buildScreen(Minecraft client) {
        if (client.gui.screen() instanceof FurnaceBuildScreen screen) {
            return screen;
        }
        throw new AssertionError("图样没有开着，现在是 " + client.gui.screen());
    }

    private static void expect(boolean condition, String failure) {
        if (!condition) {
            throw new AssertionError(failure);
        }
    }
}
