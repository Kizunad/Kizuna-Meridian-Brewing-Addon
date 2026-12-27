package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.fabric.PillMotionScenes;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 游戏里实拍玩家在一阶丹炉上的七段动作（养心丹，真丹方、真时长）。人站在铁火盆边、离炉心 0.8 格、面朝炉（北），
 * 三个机位同刻各拍一帧：东侧（side，看侧身）、炉子东北前方（front，越过炉看人的正面；盖斜放在人左手边、炉的西侧）、
 * 炉子东北上方近景（near，俯看炉口：手碰盖钮、进炉口）。
 * 机位靠 {@link CameraPin} 钉住第三人称镜头（镜头借给别的实体时原版不画本机玩家）。
 * 每段剪辑单独一组帧：前缀是剪辑 ID，例如 alchemy_lid_open_side_00001.png。
 *
 * <p>右键由服务端替人点（镜头借给机位时客户端的准星不对着炉子），走正式的动作入口；火盆档位直接定，不拍续炭。
 * 拍的时候 tick rate 10（每刻渲两遍跟得上），等火的时候 tick rate 80 快进、不拍。</p>
 *
 * <p>第二炉起火后潜行强开，拍出丹渣。日志里「alchemy_motions 段 X 帧 N」是每段的帧数。</p>
 */
public final class AlchemyMotionsClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(AlchemyMotionsClientTest.class);
    private static final String SCENE = "alchemy_motions";
    private static final int WINDOW_WIDTH = 1280;
    private static final int WINDOW_HEIGHT = 960;
    private static final String BRAZIER = "meridian_brewing:iron_brazier[facing=south]";
    private static final String FURNACE = "meridian_brewing:pill_furnace";
    private static final BlockPos FIRE = BlockPos.ZERO;
    private static final BlockPos CORE = new BlockPos(0, 1, 0);
    /** 人眼：火盆南沿外、炉心正南 0.8 格（PA 剪辑的站位假定）。 */
    private static final Vec3 EYE = new Vec3(0.5, 1.62, 1.3);
    /** 侧面略高过炉口沿（21 像素 ≈ 1.32 格），往下看一点，看得出右手越过炉口沿。 */
    private static final Vec3 SIDE_EYE = new Vec3(3.0, 1.6, 1.0);
    private static final Vec3 SIDE_LOOK = new Vec3(0.5, 1.05, 0.95);
    /** 近景：炉子东北上方，俯看炉口，左手碰盖钮、右手探进炉口都在画里。 */
    private static final Vec3 NEAR_EYE = new Vec3(1.75, 2.15, -0.1);
    private static final Vec3 NEAR_LOOK = new Vec3(0.5, 1.35, 0.85);
    private static final Vec3 FRONT_EYE = new Vec3(2.9, 2.2, -1.7);
    private static final Vec3 FRONT_LOOK = new Vec3(0.5, 1.0, 1.1);
    private static final int FILM_TICK_RATE = 7;
    /** 身子转正以后先等一会儿再起播（剪辑起播时身子还在转，会被锁在半路）。 */
    private static final int BODY_SETTLE = 30;
    private static final int WAIT_TICK_RATE = 80;
    private static final int NORMAL_TICK_RATE = 20;
    private static final int PRE_ROLL = 8;
    private static final int POST_ROLL = 14;
    private static final int CLIP_TIMEOUT = 400;
    private static final int WAIT_TIMEOUT = 20_000;
    private static final int GENTLE_LEVEL = 1;
    private static final int STRONG_LEVEL = 3;
    /** 文火 40 秒；到第 37 秒开拍，等规则进武火时自动播的武火诀。 */
    private static final double BEFORE_STRONG = 37;
    /** 辅药、引药在各自时窗里投（武火开始后的秒数）：养心丹时窗 10–20、35–45。 */
    private static final double ACCESSORY_AT = 12;
    private static final double CATALYST_AT = 37;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            stage.clear();
            stage.place(FIRE, BRAZIER);
            stage.place(CORE, FURNACE);
            BlockPos core = stage.block(CORE);
            BlockPos fire = stage.block(FIRE);
            stage.play();
            stage.hideHud();
            stage.look(stage.at(EYE), stage.center(CORE));
            // tp 只转头；原版身子站着不动时可以和头差到 50°，剪辑按身子朝向摆手，手就偏到炉子一侧去了。
            // 玩家真右键时挥手会把身子转正，这里由服务端替人点、不挥手，所以直接把身子转到视线方向。
            context.runOnClient(client -> {
                var player = client.player;
                player.setYBodyRot(player.getYRot());
                player.yBodyRotO = player.getYRot();
            });
            stage.pause(BODY_SETTLE);
            stage.onServer(PillMotionScenes::learn);
            try (var film = new TwoViewFilm(context, List.of(
                    new TwoViewFilm.View("side", stage.at(SIDE_EYE), stage.at(SIDE_LOOK)),
                    new TwoViewFilm.View("front", stage.at(FRONT_EYE), stage.at(FRONT_LOOK)),
                    new TwoViewFilm.View("near", stage.at(NEAR_EYE), stage.at(NEAR_LOOK))))) {
                firstBatch(stage, film, core, fire);
                secondBatch(stage, film, core, fire);
            }
            stage.command("tick rate " + NORMAL_TICK_RATE);
        }
    }

    private static void firstBatch(Stage stage, TwoViewFilm film, BlockPos core, BlockPos fire) {
        // 盖着时拿主药右键：掀盖接投药，两段各拍。第二味直接投（盖已斜放），不拍。
        perform(stage, film, core, "minecraft:glistering_melon_slice", false, "alchemy_lid_open");
        perform(stage, film, core, "minecraft:sweet_berries", false, null);
        stage.onServer(server -> PillMotionScenes.fire(server, fire, GENTLE_LEVEL));
        perform(stage, film, core, null, false, "alchemy_fire_seal_wen");
        require(stage, core, PillFurnace.State.GENTLE_FIRE, "文火诀放完不在文火");
        strongFire(stage, film, core,
                () -> stage.onServer(server -> PillMotionScenes.fire(server, fire, STRONG_LEVEL)));
        waitUntil(stage, core, s -> PillMotionScenes.stage(s, core) == PillFurnace.State.STRONG_FIRE
                && PillMotionScenes.stageSeconds(s, core) >= ACCESSORY_AT, "辅药时窗");
        perform(stage, film, core, "minecraft:honey_bottle", false, null);
        waitUntil(stage, core, s -> PillMotionScenes.stage(s, core) == PillFurnace.State.STRONG_FIRE
                && PillMotionScenes.stageSeconds(s, core) >= CATALYST_AT, "引药时窗");
        perform(stage, film, core, "minecraft:golden_apple", false, null);
        waitUntil(stage, core, s -> PillMotionScenes.stage(s, core) == PillFurnace.State.AWAITING_SEAL, "等封炉");
        perform(stage, film, core, null, false, "alchemy_lid_close");
        require(stage, core, PillFurnace.State.TEMPERING, "封炉那段放完不在温养");
        stage.onServer(server -> PillMotionScenes.fire(server, fire, GENTLE_LEVEL));
        waitUntil(stage, core, s -> PillMotionScenes.stage(s, core) == PillFurnace.State.READY, "温养走完");
        perform(stage, film, core, null, false, "alchemy_pill_take");
        int pills = stage.computeOnServer(PillMotionScenes::pillsCarried);
        if (pills <= 0 || stage.computeOnServer(server -> PillMotionScenes.stage(server, core)) != null) {
            throw new AssertionError("开炉取丹后背包里没丹或炉里还有这一炉：丹 " + pills + "，" + state(stage, core));
        }
        LOGGER.info("alchemy_motions 第一炉出丹 {} 颗", pills);
    }

    /** 快进到文火将尽，开拍等规则进武火：起火人在边上就自动播武火诀，起播时做一次 {@code stoked}。 */
    static void strongFire(Stage stage, TwoViewFilm film, BlockPos core, Runnable stoked) {
        waitUntil(stage, core, s -> PillMotionScenes.stage(s, core) == PillFurnace.State.GENTLE_FIRE
                && PillMotionScenes.stageSeconds(s, core) >= BEFORE_STRONG, "文火快走完");
        stage.command("tick rate " + FILM_TICK_RATE);
        String wu = "alchemy_fire_seal_wu";
        film.roll(wu);
        for (int tick = 0; tick < CLIP_TIMEOUT && !wu.equals(motion(stage, core)); tick++) {
            stage.pause(1);
        }
        if (!wu.equals(motion(stage, core))) {
            throw new AssertionError("进武火没播武火诀：" + state(stage, core));
        }
        stoked.run();
        finish(stage, film, core, wu);
    }

    private static void secondBatch(Stage stage, TwoViewFilm film, BlockPos core, BlockPos fire) {
        // 第二炉投齐起火（不拍），文火里潜行强开：出丹渣。
        perform(stage, film, core, "minecraft:glistering_melon_slice", false, null);
        perform(stage, film, core, "minecraft:sweet_berries", false, null);
        stage.onServer(server -> PillMotionScenes.fire(server, fire, GENTLE_LEVEL));
        perform(stage, film, core, null, false, null);
        require(stage, core, PillFurnace.State.GENTLE_FIRE, "第二炉没起火");
        perform(stage, film, core, null, true, "alchemy_fail");
        if (stage.computeOnServer(server -> PillMotionScenes.stage(server, core)) != null) {
            throw new AssertionError("潜行强开后炉里还有这一炉：" + state(stage, core));
        }
    }

    /**
     * 替人右键一下（{@code item} 为 null 表示空手），等炉上的动作全部放完（掀盖接投药算一下）。
     * {@code firstClip} 不为 null 时拍：起播前 {@link #PRE_ROLL} 刻就按这段的名字开拍，接着起播的段各开一组，
     * 最后一段放完再拍 {@link #POST_ROLL} 刻。起播的不是 {@code firstClip} 就算失败。
     */
    static void perform(Stage stage, TwoViewFilm film, BlockPos core, String item, boolean sneak,
                        String firstClip) {
        ItemStack held = item == null ? ItemStack.EMPTY
                : new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(item)));
        boolean filmed = firstClip != null;
        stage.command("tick rate " + (filmed ? FILM_TICK_RATE : NORMAL_TICK_RATE));
        String before = motion(stage, core);
        if (before != null) {
            throw new AssertionError("上一段还没放完：" + before);
        }
        if (filmed) {
            film.roll(firstClip);
            stage.pause(PRE_ROLL);
        }
        stage.onServer(server -> PillMotionScenes.click(server, core, held, sneak));
        String playing = null;
        for (int tick = 0; tick < CLIP_TIMEOUT; tick++) {
            String now = motion(stage, core);
            if (now == null && playing != null) {
                break;
            }
            if (now == null && tick > 2) {
                throw new AssertionError("右键没起播：" + (item == null ? "空手" : item) + "，" + state(stage, core));
            }
            if (now != null && !now.equals(playing)) {
                if (playing == null && filmed && !now.equals(firstClip)) {
                    throw new AssertionError("该起播 " + firstClip + "，起播的是 " + now + "，" + state(stage, core));
                }
                if (playing != null && filmed) {
                    log(film, playing);
                    film.roll(now);
                }
                playing = now;
            }
            stage.pause(1);
        }
        if (filmed) {
            stage.pause(POST_ROLL);
            log(film, playing);
            film.cut();
        }
    }

    /** 自动起播的那段（武火诀）放完再拍一会儿。 */
    private static void finish(Stage stage, TwoViewFilm film, BlockPos core, String clip) {
        for (int tick = 0; tick < CLIP_TIMEOUT && clip.equals(motion(stage, core)); tick++) {
            stage.pause(1);
        }
        stage.pause(POST_ROLL);
        log(film, clip);
        film.cut();
    }

    private static void log(TwoViewFilm film, String clip) {
        LOGGER.info("alchemy_motions 段 {} 帧 {}", clip, film.frame());
    }

    /** 快进到 {@code reached}；{@link PillPlacedClientTest} 也用。 */
    static void waitUntil(Stage stage, BlockPos core, Predicate<MinecraftServer> reached, String what) {
        stage.command("tick rate " + WAIT_TICK_RATE);
        for (int tick = 0; tick < WAIT_TIMEOUT; tick++) {
            if (stage.computeOnServer(reached::test)) {
                stage.command("tick rate " + NORMAL_TICK_RATE);
                return;
            }
            stage.pause(1);
        }
        throw new AssertionError("等不到" + what + "：" + state(stage, core));
    }

    static void require(Stage stage, BlockPos core, PillFurnace.State state, String failure) {
        PillFurnace.State now = stage.computeOnServer(server -> PillMotionScenes.stage(server, core));
        if (!Objects.equals(now, state)) {
            throw new AssertionError(failure + "：" + state(stage, core));
        }
    }

    private static String motion(Stage stage, BlockPos core) {
        return stage.computeOnServer(server -> PillMotionScenes.motion(server, core));
    }

    private static String state(Stage stage, BlockPos core) {
        return stage.computeOnServer(server -> PillMotionScenes.state(server, core) + " 盖 "
                + PillMotionScenes.lid(server, core));
    }
}
