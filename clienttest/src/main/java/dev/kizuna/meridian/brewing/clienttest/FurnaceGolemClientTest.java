package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.fabric.FurnaceGolemScenes;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 第 5 包验收录像：原速跟拍同一只铜傀儡做完一整锅。镜头每刻停在它斜后上方，对着它；
 * 取料、炉口添柴、贴壁上锅沿、锅沿投料、舀药、送铜箱都在画面里。帧前缀 golem_，每秒 20 帧。
 * 添柴、头一趟上锅沿、投料、舀药、送箱这几段每刻一帧，其余路上每 8 刻一帧；帧数到 2300 封顶
 * （960×540 约 1.4G；平地不补真元，起熬前蓄元那几分钟傀儡守在锅沿，按 8 刻一帧），整段时限 12000 刻，录不完就判失败，不会一趟录满。
 */
public final class FurnaceGolemClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(FurnaceGolemClientTest.class);
    private static final int WIDTH = 960;
    private static final int HEIGHT = 540;
    private static final int MAX_TICKS = 12_000;
    private static final int SPARSE_STRIDE = 8;
    private static final int MAX_FRAMES = 2_300;
    /** 每刻一帧的状态；头一趟上锅沿另算。 */
    private static final Set<String> DENSE = Set.of("FEED_FIRE", "TOSS", "SCOOP", "DELIVER");
    private static final int LOG_EVERY = 20;
    private static final int TAIL_TICKS = 60;
    /** 镜头相对工人的偏移：外侧 5 格、高 3 格，看得到炉壁、锅沿和箱子。 */
    private static final Vec3 CAMERA_OFFSET = new Vec3(-4.0, 3.0, -5.0);
    private static final double CAMERA_EASE = 0.15;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected("furnace_golem")) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        try (var world = context.worldBuilder().create()) {
            Stage stage = FurnacesClientTest.prepare(context, world);
            film(context, stage, stage.block(FurnacesClientTest.LARGE.rim()), "golem",
                    golem -> golem.add(CAMERA_OFFSET), UnaryOperator.identity());
        }
    }

    /**
     * 跟拍一只铜傀儡在锅沿 {@code rim} 所在的三阶药炉做完一整锅；整座放下的炉也用它拍。
     * {@code follow} 由傀儡此刻的位置给出镜头该在哪，{@code watch} 给出镜头对着哪。
     */
    static void film(ClientGameTestContext context, Stage stage, BlockPos rim, String prefix,
                     UnaryOperator<Vec3> follow, UnaryOperator<Vec3> watch) {
        UUID id = stage.computeOnServer(server -> FurnaceGolemScenes.stockAndHire(server.overworld(), rim));
        // 先把镜头摆到位再开拍，不然头一帧还停在上一处。
        Vec3 first = stage.computeOnServer(server -> server.overworld().getEntity(id).position().add(0, 0.6, 0));
        Vec3[] eye = {follow.apply(first)};
        stage.look(eye[0], watch.apply(first));
        try (var film = new FurnaceFilm(context, prefix, SPARSE_STRIDE, MAX_FRAMES)) {
            int tail = -1;
            String last = "";
            boolean climbedOnce = false;
            for (int tick = 0; tick < MAX_TICKS; tick++) {
                Vec3 golem = stage.computeOnServer(server -> {
                    var entity = server.overworld().getEntity(id);
                    return entity == null ? null : entity.position().add(0, 0.6, 0);
                });
                if (golem == null) {
                    throw new AssertionError("跟拍的铜傀儡不见了");
                }
                eye[0] = eye[0].lerp(follow.apply(golem), CAMERA_EASE);
                stage.aim(eye[0], watch.apply(golem));
                String state = stage.computeOnServer(server -> FurnaceGolemScenes.describe(server.overworld(), id));
                String phase = state.split("[ :]", 2)[0];
                if (!phase.equals(last)) {
                    if (last.equals("CLIMB_UP")) {
                        climbedOnce = true;
                    }
                    LOGGER.info("golem 刻 {} 帧 {} 转入 {}", tick, film.frame(), phase);
                    last = phase;
                }
                film.dense(DENSE.contains(phase) || (phase.equals("CLIMB_UP") && !climbedOnce));
                stage.pause(1);
                if (tick % LOG_EVERY == 0) {
                    LOGGER.info("golem 刻 {} 帧 {} {}", tick, film.frame(), state);
                }
                if (tail < 0 && stage.computeOnServer(server -> FurnaceGolemScenes.finished(server.overworld(), rim))) {
                    tail = TAIL_TICKS;
                    LOGGER.info("golem 一锅送完，帧 {}", film.frame());
                }
                if (tail >= 0 && tail-- == 0) {
                    return;
                }
            }
            throw new AssertionError("录像时限内没有做完一锅");
        }
    }
}
