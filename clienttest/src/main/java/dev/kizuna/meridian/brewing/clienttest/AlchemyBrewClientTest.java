package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.fabric.PillFurnaceBlockEntity;
import dev.kizuna.meridian.brewing.fabric.PillMotionScenes;
import dev.kizuna.meridian.brewing.server.BrewFireState;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 游戏里炼一炉（养心丹，真丹方、真时长）：读丹方 → 投两味主药 → 铁火盆加炭到一档 → 起火（文火）→ 加炭到三档转武火
 * → 时窗里投辅药、引药 → 封炉、铲灰降回一档温养 → 开炉出丹。等火的几段稀疏拍（快进），动手的几段每刻一帧。
 * 第二段：同样起火后潜行强开，只出丹渣、炉不坏。另拍三张静图：空炉、在烧、出丹。
 * 日志里「alchemy_brew 帧 N 段 X」是剪片时上字幕用的分段点。
 * 这一场是第一人称，玩家自己的动作看不见（剪辑 fpv: false）；七段动作的实拍在 {@link AlchemyMotionsClientTest}。
 */
public final class AlchemyBrewClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(AlchemyBrewClientTest.class);
    private static final String SCENE = "alchemy_brew";
    private static final int WINDOW_WIDTH = 1280;
    private static final int WINDOW_HEIGHT = 960;
    private static final String BRAZIER = "meridian_brewing:iron_brazier[facing=south]";
    private static final String FURNACE = "meridian_brewing:pill_furnace";
    private static final String RECIPE = "yangxin";
    private static final String SCROLL = "meridian_brewing:pill_scroll[meridian_brewing:pill_recipe=\"" + RECIPE + "\"]";
    private static final BlockPos FIRE = BlockPos.ZERO;
    private static final BlockPos CORE = new BlockPos(0, 1, 0);
    /** 人站在炉子南边两格半、略偏东，看得见炉心也看得见火盆。 */
    private static final Vec3 EYE = new Vec3(0.9, 1.62, 2.6);
    private static final int SPARSE_STRIDE = 10;
    private static final int MAX_FRAMES = 2_400;
    private static final int MAX_TICKS = 6_000;
    private static final int ACT_TICKS = 16;
    private static final int READ_TICKS = 40;
    /** 辅药、引药在各自时窗里投的时刻（武火开始后的秒数）：养心丹时窗 10–20、35–45，取 14、39。 */
    private static final double ACCESSORY_AT = 14;
    private static final double CATALYST_AT = 39;
    private static final int GENTLE_LEVEL = 1;
    private static final int STRONG_LEVEL = 3;
    /** 火盆剩这么多秒就续炭；每这么多刻看一次火。 */
    private static final double TEND_MARGIN_SECONDS = 6;
    private static final int TEND_CHECK_TICKS = 20;
    private static final int DROSS_WAIT_TICKS = 60;
    /** 换手里东西、转身后等客户端跟上的刻数。 */
    private static final int HOLD_TICKS = 3;
    private static final int AIM_TIMEOUT = 60;
    /** 炉上一段动作最长等多久（掀盖接投药、身体慢时放到半速）。 */
    private static final int MOTION_TIMEOUT = 300;
    /** 炉心的世界坐标；setUp 里按场地原点算一次，服务端线程读。 */
    private static volatile BlockPos corePos;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            brew(context, stage);
            dross(context, stage);
        }
    }

    private static void setUp(Stage stage) {
        stage.clear();
        stage.place(FIRE, BRAZIER);
        stage.place(CORE, FURNACE);
        corePos = stage.block(CORE);
        stage.play();
        stage.look(stage.at(EYE), stage.center(CORE));
    }

    private static void brew(ClientGameTestContext context, Stage stage) {
        setUp(stage);
        stage.shoot("alchemy_brew_empty");
        try (var film = new FurnaceFilm(context, "alchemy_brew", SPARSE_STRIDE, MAX_FRAMES)) {
            mark(film, "读丹方");
            hold(stage, SCROLL);
            stage.aimAt(stage.at(EYE), stage.at(EYE).add(2, 3, 2), null, AIM_TIMEOUT);
            act(stage, READ_TICKS);
            mark(film, "投主药");
            feed(stage, "minecraft:glistering_melon_slice");
            feed(stage, "minecraft:sweet_berries");
            mark(film, "生火：火盆加炭到一档");
            stoke(stage, GENTLE_LEVEL);
            mark(film, "起火：文火");
            hold(stage, "minecraft:air");
            aimCore(stage);
            act(stage, ACT_TICKS);
            require(stage, PillFurnace.State.GENTLE_FIRE, "起火后不在文火");
            film.dense(false);
            mark(film, "文火（快进）");
            waitFor(stage, film, PillFurnace.State.STRONG_FIRE, -1, GENTLE_LEVEL, "文火（快进）");
            film.dense(true);
            mark(film, "转武火：加炭到三档");
            stoke(stage, STRONG_LEVEL);
            stage.shoot("alchemy_brew_lit");
            film.dense(false);
            mark(film, "武火（快进）");
            waitFor(stage, film, PillFurnace.State.STRONG_FIRE, ACCESSORY_AT, STRONG_LEVEL, "武火（快进）");
            film.dense(true);
            mark(film, "投辅药：蜂蜜");
            feed(stage, "minecraft:honey_bottle");
            film.dense(false);
            mark(film, "武火（快进）");
            waitFor(stage, film, PillFurnace.State.STRONG_FIRE, CATALYST_AT, STRONG_LEVEL, "武火（快进）");
            film.dense(true);
            mark(film, "投引药：金苹果");
            feed(stage, "minecraft:golden_apple");
            film.dense(false);
            mark(film, "武火（快进）");
            waitFor(stage, film, PillFurnace.State.AWAITING_SEAL, -1, STRONG_LEVEL, "武火（快进）");
            film.dense(true);
            mark(film, "封炉");
            hold(stage, "minecraft:air");
            aimCore(stage);
            act(stage, ACT_TICKS);
            require(stage, PillFurnace.State.TEMPERING, "封炉后不在温养");
            mark(film, "铲灰：火降回一档");
            stoke(stage, GENTLE_LEVEL);
            film.dense(false);
            mark(film, "温养（快进）");
            waitFor(stage, film, PillFurnace.State.READY, -1, GENTLE_LEVEL, "温养（快进）");
            film.dense(true);
            mark(film, "开炉出丹");
            hold(stage, "minecraft:air");
            aimCore(stage);
            act(stage, READ_TICKS);
            if (stage.computeOnServer(server -> furnace(server).furnace().isPresent())) {
                throw new AssertionError("开炉后炉里还留着这一炉");
            }
            if (lit(stage)) {
                throw new AssertionError("出丹后炉子还显示在烧");
            }
            mark(film, "完");
        }
        stage.shoot("alchemy_brew_pills");
    }

    private static void dross(ClientGameTestContext context, Stage stage) {
        setUp(stage);
        try (var film = new FurnaceFilm(context, "alchemy_dross", SPARSE_STRIDE, MAX_FRAMES)) {
            hold(stage, SCROLL);
            stage.aimAt(stage.at(EYE), stage.at(EYE).add(2, 3, 2), null, AIM_TIMEOUT);
            act(stage, ACT_TICKS);
            mark(film, "投主药、生火、起火");
            feed(stage, "minecraft:glistering_melon_slice");
            feed(stage, "minecraft:sweet_berries");
            stoke(stage, GENTLE_LEVEL);
            hold(stage, "minecraft:air");
            aimCore(stage);
            act(stage, ACT_TICKS);
            require(stage, PillFurnace.State.GENTLE_FIRE, "失败那一炉没起火");
            stage.pause(DROSS_WAIT_TICKS);
            mark(film, "火候没到就强开（潜行开炉）");
            stage.onServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                furnace(server).forceOpen(player);
            });
            act(stage, READ_TICKS);
            mark(film, "只出丹渣，炉不坏");
            act(stage, READ_TICKS);
            mark(film, "完");
        }
    }

    private static void feed(Stage stage, String item) {
        // 测试玩家是创造模式，手里的东西不会少；看炉里的料数变没变。
        int before = contents(stage);
        hold(stage, item);
        aimCore(stage);
        act(stage, ACT_TICKS);
        if (contents(stage) <= before) {
            throw new AssertionError("炉子没收 " + item + "，现在 " + describe(stage));
        }
    }

    private static void hold(Stage stage, String item) {
        stage.hand("weapon.mainhand", item);
        stage.pause(HOLD_TICKS);
    }

    private static void aimCore(Stage stage) {
        stage.aimAt(stage.at(EYE), stage.center(CORE), CORE, AIM_TIMEOUT);
    }

    /** 把火盆调到 {@code level} 档：低了加炭（一块升一档），高了用铲子铲灰（一下降一档）。 */
    private static void stoke(Stage stage, int level) {
        String held = null;
        for (int tries = 0; tries < 8 && fireLevel(stage) != level; tries++) {
            String item = fireLevel(stage) < level ? "minecraft:coal" : "minecraft:iron_shovel";
            if (!item.equals(held)) {
                hold(stage, item);
                stage.aimAt(stage.at(EYE), stage.center(FIRE).add(0, 0.25, 0.45), FIRE, AIM_TIMEOUT);
                held = item;
            }
            act(stage, ACT_TICKS);
        }
        if (fireLevel(stage) != level) {
            throw new AssertionError("火盆调不到 " + level + " 档：" + fireLevel(stage));
        }
    }

    /**
     * 看火：一块炭在一档烧 {@link BrewFireState#FUEL_SECONDS_PER_LEVEL} 秒，三档烧得快三倍，武火一段烧不完就会灭。
     * 快烧完时像玩家那样续炭（铲下一档、再加一块回到原档，等于原档添一块的燃秒）；已经灭了就重新加到原档。
     */
    private static void tend(Stage stage, FurnaceFilm film, int level, String segment) {
        int now = fireLevel(stage);
        double seconds = burnSeconds(stage);
        if (now == level && seconds > TEND_MARGIN_SECONDS) {
            return;
        }
        film.dense(true);
        mark(film, "续炭：火盆保持 " + level + " 档");
        if (now == level && level > 0) {
            stoke(stage, level - 1);
        }
        stoke(stage, level);
        film.dense(false);
        mark(film, segment);
    }

    /** 火盆按现在的档位还能烧几秒。 */
    private static double burnSeconds(Stage stage) {
        return stage.computeOnServer(server -> {
            var entity = server.overworld().getBlockEntity(stage.block(FIRE));
            if (!(entity instanceof dev.kizuna.meridian.brewing.fabric.BrewFireBlockEntity fire)
                    || fire.fire().level() == 0) {
                return 0.0;
            }
            return fire.fire().fuelSeconds() / fire.fire().level();
        });
    }

    private static void act(Stage stage, int ticks) {
        // 右键丹炉起播一段动作，规则到剪辑的事件刻才结算：等炉上的动作（掀盖接投药算一下）放完。
        stage.use();
        stage.pause(ticks);
        for (int tick = 0; tick < MOTION_TIMEOUT
                && stage.computeOnServer(server -> PillMotionScenes.motion(server, corePos)) != null; tick++) {
            stage.pause(1);
        }
    }

    /** 等炉子到某一段（以及这一段过了 {@code seconds} 秒；负数表示一进这一段就停），其间看着火盆保持 {@code fireLevel} 档。 */
    private static void waitFor(Stage stage, FurnaceFilm film, PillFurnace.State state, double seconds,
            int fireLevel, String segment) {
        for (int tick = 0; tick < MAX_TICKS; tick++) {
            boolean reached = stage.computeOnServer(server -> furnace(server).furnace()
                    .map(f -> f.state() == state && (seconds < 0 || f.stageSeconds() >= seconds))
                    .orElse(false));
            if (reached) {
                return;
            }
            if (tick % TEND_CHECK_TICKS == 0) {
                tend(stage, film, fireLevel, segment);
            }
            stage.pause(1);
        }
        throw new AssertionError("等不到 " + state + " " + seconds + "，现在 " + describe(stage) + "，帧 " + film.frame());
    }

    private static void require(Stage stage, PillFurnace.State state, String failure) {
        PillFurnace.State now = stage.computeOnServer(server -> furnace(server).furnace()
                .map(PillFurnace::state).orElse(null));
        if (now != state) {
            throw new AssertionError(failure + "：" + now);
        }
    }

    private static int contents(Stage stage) {
        return stage.computeOnServer(server -> {
            var entity = furnace(server);
            int loose = entity.loosePrimaries().size();
            return loose + entity.furnace().map(f -> {
                var snap = f.snapshot();
                return snap.primaries().size() + (snap.accessory() == null ? 0 : 1) + (snap.catalyst() == null ? 0 : 1);
            }).orElse(0);
        });
    }

    private static String describe(Stage stage) {
        return stage.computeOnServer(server -> furnace(server).furnace()
                .map(f -> f.state() + " " + Math.round(f.stageSeconds()) + "s " + Math.round(f.temperature()) + "°")
                .orElse("空炉"));
    }

    private static int fireLevel(Stage stage) {
        return stage.computeOnServer(server -> {
            var entity = server.overworld().getBlockEntity(stage.block(FIRE));
            return entity instanceof dev.kizuna.meridian.brewing.fabric.BrewFireBlockEntity fire
                    ? fire.fire().level() : -1;
        });
    }

    private static boolean lit(Stage stage) {
        return stage.computeOnServer(server -> server.overworld().getBlockState(stage.block(CORE))
                .getValue(BlockStateProperties.LIT));
    }

    private static PillFurnaceBlockEntity furnace(MinecraftServer server) {
        if (!(server.overworld().getBlockEntity(corePos) instanceof PillFurnaceBlockEntity core)) {
            throw new AssertionError("炉心不在 " + corePos);
        }
        return core;
    }

    private static void mark(FurnaceFilm film, String segment) {
        LOGGER.info("alchemy_brew 帧 {} 段 {}", film.frame(), segment);
    }
}
