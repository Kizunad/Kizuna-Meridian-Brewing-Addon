package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.fabric.PillKeeperScenes;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 实拍：一只铜傀儡守一座三阶丹炉炼完一炉养心丹（炉体是按角色格临时摆的测试夹具）。人投主药、起火以后不再动手；
 * 傀儡取辅药引药、走到炉心前贴墙爬上去挂住、按时窗投药、封炉、开炉取丹、下来放进丹盒。
 * 走路和等火时远景稀拍（每 10 刻一帧，成片里标「快进」），爬墙和三段动作近景每刻一帧。
 * 帧前缀 alchemy_keeper；日志「golem_keeper 帧 N 段 X」标段落。
 */
public final class AlchemyKeeperClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(AlchemyKeeperClientTest.class);
    private static final String SCENE = "golem_keeper";
    private static final int WIDTH = 960;
    private static final int HEIGHT = 540;
    private static final BlockPos CORE = new BlockPos(0, 3, 0);
    private static final BlockPos GOLEM = new BlockPos(3, 0, 6);
    private static final int SPARSE_STRIDE = 10;
    private static final int MAX_FRAMES = 2_400;
    private static final int MAX_TICKS = 9_000;
    private static final int FORM_TICKS = 30;
    private static final int TAIL_TICKS = 40;
    /** 远景：东南方高处看整座炉和南面那一列。 */
    private static final Vec3 WIDE_EYE = new Vec3(6.5, 5.5, 8.5);
    private static final Vec3 WIDE_AT = new Vec3(0.5, 2.5, 0.5);
    /** 近景：炉心东南前方，看得见傀儡侧身和手够到的炉心口。 */
    private static final Vec3 CLOSE_EYE = new Vec3(2.9, 3.9, 3.4);
    private static final Vec3 CLOSE_AT = new Vec3(0.5, 3.4, 1.3);

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        try (var world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            stage.clear();
            BlockPos core = stage.block(CORE);
            stage.onServer(server -> PillKeeperScenes.build(server.overworld(), core));
            film(context, stage, core, new Shot("alchemy_keeper", GOLEM, WIDE_EYE, WIDE_AT, CLOSE_EYE, CLOSE_AT));
        }
    }

    /** 一座三阶丹炉怎么拍：帧前缀、傀儡从哪一格出发、远景近景两个机位（相对场地原点）。 */
    record Shot(String prefix, BlockPos golem, Vec3 wideEye, Vec3 wideAt, Vec3 closeEye, Vec3 closeAt) {
    }

    /** 炉子已经立好、火点着、箱子摆好：放一只傀儡，人投主药起火，拍到丹进丹盒；整座放下的炉也用它拍。 */
    static void film(ClientGameTestContext context, Stage stage, BlockPos core, Shot shot) {
        stage.spectate();
        stage.look(stage.at(shot.wideEye()), stage.at(shot.wideAt()));
        UUID golem = stage.computeOnServer(server -> PillKeeperScenes.spawnGolem(server.overworld(),
                stage.block(shot.golem())));
        stage.pause(FORM_TICKS);
        String started = stage.computeOnServer(server -> PillKeeperScenes.start(server.overworld(), core,
                server.getPlayerList().getPlayers().getFirst()));
        if (!"GENTLE_FIRE".equals(started)) {
            throw new AssertionError("三阶炉没起成火：" + started);
        }
        stage.shoot(shot.prefix() + "_start");
        try (var film = new FurnaceFilm(context, shot.prefix(), SPARSE_STRIDE, MAX_FRAMES)) {
            String last = "";
            boolean close = false;
            for (int tick = 0; tick < MAX_TICKS; tick++) {
                String now = stage.computeOnServer(server -> PillKeeperScenes.status(server.overworld(), core,
                        golem));
                boolean hanging = stage.computeOnServer(server -> PillKeeperScenes.hanging(server.overworld(),
                        golem));
                boolean busy = now.startsWith("CLIMB") || now.startsWith("FEED") || now.startsWith("SEAL")
                        || now.startsWith("TAKE") || now.startsWith("WAIT:route");
                if (!now.equals(last)) {
                    LOGGER.info("golem_keeper 帧 {} 段 {}", film.frame(), label(now, busy));
                    last = now;
                }
                film.dense(busy);
                // 整座放下的炉不挂墙，站到踏台上等火、做动作都算在炉门前。
                boolean wantClose = hanging || now.startsWith("CLIMB") || now.startsWith("HANG")
                        || now.startsWith("FEED") || now.startsWith("SEAL") || now.startsWith("TAKE");
                if (wantClose != close) {
                    close = wantClose;
                    stage.look(stage.at(close ? shot.closeEye() : shot.wideEye()),
                            stage.at(close ? shot.closeAt() : shot.wideAt()));
                }
                if (stage.computeOnServer(server -> PillKeeperScenes.done(server.overworld(), core, golem))) {
                    film.dense(true);
                    LOGGER.info("golem_keeper 帧 {} 段 {}", film.frame(), "丹放进丹盒");
                    stage.pause(TAIL_TICKS);
                    LOGGER.info("golem_keeper 帧 {} 段 {}", film.frame(), "完");
                    stage.shoot(shot.prefix() + "_done");
                    return;
                }
                stage.pause(1);
            }
            throw new AssertionError("傀儡 " + MAX_TICKS + " 刻没守完一炉，最后 " + last);
        }
    }

    /** 段名：工序/动作 + 炉况，稀拍的段标「快进」。 */
    private static String label(String status, boolean dense) {
        return status + (dense ? "" : "（快进）");
    }
}
