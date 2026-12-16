package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.fabric.AlchemyGolemScenes;
import dev.kizuna.meridian.brewing.fabric.GolemWorkPose;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.phys.Vec3;

/**
 * 丹炉铜傀儡三段（投药、封炉、开炉取丹）的动作录像。场景只摆一面玻璃墙当炉壁（正面从墙外看得见），
 * 傀儡不带 AI、不受重力，贴在墙南面离地一格（炉身第 2 层），脸朝北。每段各拍侧面、正面两个机位，
 * 每段从起播拍到播完再多 10 刻（停在贴壁待机），帧前缀 alc_<段>_<机位>，每秒 20 帧。
 */
public final class AlchemyGolemClientTest implements FabricClientGameTest {
    private static final int WIDTH = 960;
    private static final int HEIGHT = 540;
    private static final int TAIL_TICKS = 10;
    private static final GolemWorkPose[] CLIPS = {
            GolemWorkPose.ALCHEMY_FEED, GolemWorkPose.ALCHEMY_SEAL, GolemWorkPose.ALCHEMY_TAKE};
    private static final int[] TICKS = {20, 24, 28};

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected("golem_alchemy")) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        try (var world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            stage.clear();
            // 炉壁：x −2..2、z −1 一面玻璃，高 4 格；傀儡脚底在 (0.5, 1, 0.5)，贴着墙。
            stage.fill(new BlockPos(-2, 0, -1), new BlockPos(2, 3, -1), "glass");
            stage.fill(new BlockPos(-2, 0, 0), new BlockPos(2, 0, 0), "air");
            Vec3 feet = stage.at(new Vec3(0.5, 1.0, 0.45));
            stage.summon("copper_golem", feet, "{NoAI:1b,NoGravity:1b,Rotation:[180f,0f]}");
            context.waitTicks(10);
            UUID id = stage.computeOnServer(server -> {
                for (Entity entity : server.overworld().getAllEntities()) {
                    if (entity instanceof CopperGolem) {   // 场地清过，只有这一只
                        return entity.getUUID();
                    }
                }
                return null;
            });
            if (id == null) {
                throw new AssertionError("铜傀儡没生出来");
            }
            Vec3 body = feet.add(0, 0.55, 0);
            Vec3[][] views = {
                    {body.add(1.8, 0.2, 0.1), body},       // 侧面：从东边看，近景
                    {body.add(0.3, 0.3, -2.0), body}};     // 正面：从墙外（北边）隔着玻璃看，近景
            String[] names = {"side", "front"};
            // 先放一遍停在末帧（贴壁待机），免得第一段第一帧是站姿
            stage.onServer(server -> AlchemyGolemScenes.play(server.overworld(), id, CLIPS[0]));
            context.waitTicks(TICKS[0] + TAIL_TICKS);
            for (int view = 0; view < views.length; view++) {
                stage.look(views[view][0], views[view][1]);
                for (int clip = 0; clip < CLIPS.length; clip++) {
                    GolemWorkPose pose = CLIPS[clip];
                    String prefix = "alc_" + pose.name().toLowerCase(java.util.Locale.ROOT) + "_" + names[view];
                    try (var film = new FurnaceFilm(context, prefix)) {
                        stage.onServer(server -> AlchemyGolemScenes.play(server.overworld(), id, pose));
                        context.waitTicks(TICKS[clip] + TAIL_TICKS);
                    }
                }
            }
        }
    }
}
