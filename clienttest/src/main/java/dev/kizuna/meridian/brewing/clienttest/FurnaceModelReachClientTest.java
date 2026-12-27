package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.fabric.AlchemyGolemScenes;
import dev.kizuna.meridian.brewing.fabric.FurnaceModelScenes;
import dev.kizuna.meridian.brewing.fabric.GolemWorkPose;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * 铜傀儡站在整座放下的三阶丹炉、三阶药炉的踏台上做守炉动作，核手够不够得到炉门、锅口，有没有伸进炉身里，脚踩没踩实。
 * 是 {@link AlchemyGolemClientTest}、{@link AlchemyGolemReachClientTest} 的模型炉版本。傀儡不带 AI，每段拍侧面、斜前两个机位，
 * 帧前缀 reach_<炉>_<段>，每秒 20 帧。
 */
public final class FurnaceModelReachClientTest implements FabricClientGameTest {
    private static final int WIDTH = 960;
    private static final int HEIGHT = 540;
    private static final int TAIL_TICKS = 10;
    private static final int SETTLE = 20;
    private static final BlockPos CORE = BlockPos.ZERO;

    private record Clip(GolemWorkPose pose, int ticks) {
    }

    private static final List<Clip> PILL = List.of(new Clip(GolemWorkPose.ALCHEMY_FEED, 20),
            new Clip(GolemWorkPose.ALCHEMY_SEAL, 24), new Clip(GolemWorkPose.ALCHEMY_TAKE, 28));
    private static final List<Clip> MEDICINE = List.of(new Clip(GolemWorkPose.TOSS, 16),
            new Clip(GolemWorkPose.SCOOP, 18));

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected("golem_model_reach")) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        try (var world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            BlockPos core = stage.block(CORE);
            stage.clear();
            stage.onServer(server -> FurnaceModelScenes.pill(server.overworld(), core));
            film(context, stage, true, stage.at(new Vec3(0.5, 0, 0.5)), "pill3", PILL);
            stage.clear();
            stage.onServer(server -> FurnaceModelScenes.medicine(server.overworld(), 3, core));
            film(context, stage, false, stage.at(new Vec3(0.5, 0, 0.5)), "med3", MEDICINE);
        }
    }

    private static void film(ClientGameTestContext context, Stage stage, boolean pill, Vec3 middle, String name,
                             List<Clip> clips) {
        BlockPos core = stage.block(CORE);
        Vec3 feet = stage.computeOnServer(server -> FurnaceModelScenes.stands(pill, core).getFirst());
        UUID golem = stage.computeOnServer(server -> FurnaceModelScenes.puppet(server.overworld(), feet,
                new Vec3(middle.x, feet.y, middle.z)));
        // 侧面：视线和傀儡的朝向垂直；斜前：从炉子这一侧高一点往回看。
        Vec3 body = feet.add(0, 0.6, 0);
        Vec3 ahead = new Vec3(middle.x - feet.x, 0, middle.z - feet.z).normalize();
        Vec3 side = new Vec3(-ahead.z, 0, ahead.x);
        Vec3 focus = body.add(ahead.scale(0.45));
        List<TwoViewFilm.View> views = List.of(
                new TwoViewFilm.View("side", focus.add(side.scale(2.3)).add(0, 0.25, 0), focus),
                new TwoViewFilm.View("back", focus.subtract(ahead.scale(2.0)).add(side.scale(-1.3)).add(0, 1.2, 0),
                        focus));
        // 人躲到镜头外。
        stage.look(focus.add(0, 12, 0), focus);
        stage.pause(SETTLE);
        for (Clip clip : clips) {
            try (var film = new TwoViewFilm(context, views)) {
                film.roll("reach_" + name + "_" + clip.pose().name().toLowerCase(Locale.ROOT));
                stage.onServer(server -> AlchemyGolemScenes.play(server.overworld(), golem, clip.pose()));
                stage.pause(clip.ticks() + TAIL_TICKS);
                film.cut();
            }
        }
    }
}
