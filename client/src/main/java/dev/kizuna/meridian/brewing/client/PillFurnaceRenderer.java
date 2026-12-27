package dev.kizuna.meridian.brewing.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.kizuna.meridian.brewing.fabric.PillFurnaceBlockEntity;
import dev.kizuna.meridian.brewing.fabric.PillFurnaceLook;
import dev.kizuna.meridian.brewing.server.HeatSourceKind;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;

/**
 * 一阶小泥炉和整座放下的二、三阶丹炉：炉身和盖照环境光画；台上的灯和火自己发亮，按全亮画。
 * 只要有一口火燃着，炉门、鼎腹雷纹、盖孔就透出那种火的光（阳火暖色、阴火青色），冷炉不亮，远处也看得出点没点；小泥炉没有雷纹那一圈。
 * 一座炉分成几份模型，共用主格底面中心作原点，正面朝北；每口火各画各的，文火矮而稳、武火高而跳，三阶各有一套火苗；
 * 盖按 {@link PillFurnaceLook} 给的姿势动。
 */
final class PillFurnaceRenderer implements BlockEntityRenderer<PillFurnaceBlockEntity, PillFurnaceRenderer.State> {
    private static final String PREFIX = "pill_furnace_lv";
    private static final String FLAME = "pill_furnace_flame_";
    private static final String CLAY = PREFIX + 1;
    private static final int GREAT_TIER = 3;
    /** 三阶各自的火苗。 */
    private static final List<String> FLAMES = List.of(CLAY + "_", FLAME, PREFIX + GREAT_TIER + "_flame_");
    private static final List<String> KINDS = List.of("yang", "yin");
    private static final int FLAME_FRAMES = 4;
    /** 旺火三刻换一帧，小火慢一半。 */
    private static final int BIG_TICKS = 3;
    private static final int SMALL_TICKS = 6;
    static final List<String> MODELS = models();

    /** 一帧要画的东西；没有炉子可画时 {@code look} 是空的。 */
    static final class State extends BlockEntityRenderState {
        private PillFurnaceLook look;
        private int light;
        private long time;
    }

    private static List<String> models() {
        List<String> models = new ArrayList<>();
        for (int tier : List.of(2, GREAT_TIER)) {
            for (String part : List.of("_body", "_lamp", "_lid")) {
                models.add(PREFIX + tier + part);
            }
            for (String kind : KINDS) {
                for (String part : List.of("_hearth_", "_belly_", "_lidglow_")) {
                    models.add(PREFIX + tier + part + kind);
                }
            }
        }
        for (String part : List.of("_body", "_rack", "_lid")) {
            models.add(CLAY + part);
        }
        for (String kind : KINDS) {
            models.add(CLAY + "_hearth_" + kind);
            models.add(CLAY + "_lidglow_" + kind);
        }
        for (String flame : FLAMES) {
            for (String kind : KINDS) {
                for (int frame = 0; frame < FLAME_FRAMES; frame++) {
                    models.add(flame + kind + "_small" + frame);
                    models.add(flame + kind + "_big" + frame);
                }
            }
        }
        return List.copyOf(models);
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(PillFurnaceBlockEntity furnace, State state, float partialTick, Vec3 camera,
                                   ModelFeatureRenderer.CrumblingOverlay breaking) {
        BlockEntityRenderer.super.extractRenderState(furnace, state, partialTick, camera, breaking);
        state.look = PillFurnaceLook.of(furnace, partialTick).orElse(null);
        if (state.look != null) {
            state.light = FurnaceParts.light(furnace.getLevel(), state.lightCoords, state.look.lightFrom());
            state.time = furnace.getLevel().getGameTime();
        }
    }

    @Override
    public void submit(State state, PoseStack matrices, SubmitNodeCollector collector, CameraRenderState camera) {
        PillFurnaceLook look = state.look;
        if (look == null) {
            // 嵌在用方块搭的炉里的炉心，由方块模型画。
            return;
        }
        String name = PREFIX + look.tier();
        FurnaceParts.enter(matrices, look.facing(), new Vec3(0, -look.sunk(), 0));
        FurnaceParts.draw(name + "_body", matrices, collector, state.light);
        if (look.rack()) {
            FurnaceParts.draw(name + "_rack", matrices, collector, state.light);
        }
        boolean clay = name.equals(CLAY);
        if (!clay) {
            FurnaceParts.glow(name + "_lamp", matrices, collector);
        }
        String flames = FLAMES.get(look.tier() - 1);
        for (PillFurnaceLook.Flame flame : look.flames()) {
            FurnaceParts.glowAt(flames + burning(flame, state.time), flame.at(), matrices, collector);
        }
        boolean lit = look.glow() != HeatSourceKind.NONE;
        String kind = KINDS.get(look.glow() == HeatSourceKind.SOUL_CAMPFIRE ? 1 : 0);
        if (lit) {
            FurnaceParts.glow(name + "_hearth_" + kind, matrices, collector);
            if (!clay) {
                FurnaceParts.glow(name + "_belly_" + kind, matrices, collector);
            }
        }
        moveLid(matrices, look);
        FurnaceParts.draw(name + "_lid", matrices, collector, state.light);
        if (lit) {
            FurnaceParts.glow(name + "_lidglow_" + kind, matrices, collector);
        }
        matrices.popPose();
    }

    /** 这口火此刻画哪一帧：火种、大小、第几帧。 */
    private static String burning(PillFurnaceLook.Flame flame, long time) {
        int ticks = flame.big() ? BIG_TICKS : SMALL_TICKS;
        return (flame.soul() ? "yin_" : "yang_") + (flame.big() ? "big" : "small") + time / ticks % FLAME_FRAMES;
    }

    /** 先绕口沿正中依次转 X、Y、Z，再移；写在后面的先作用到模型上。 */
    private static void moveLid(PoseStack matrices, PillFurnaceLook look) {
        float[] move = look.lidMove();
        float[] turn = look.lidTurn();
        matrices.mulPose(Axis.YP.rotationDegrees(look.facing().toYRot() - look.lidFacing().toYRot()));
        matrices.translate(move[0], move[1] + look.lidPivot(), move[2]);
        matrices.mulPose(Axis.ZP.rotationDegrees(turn[2]));
        matrices.mulPose(Axis.YP.rotationDegrees(turn[1]));
        matrices.mulPose(Axis.XP.rotationDegrees(turn[0]));
        matrices.translate(0, -look.lidPivot(), 0);
    }

    @Override
    public boolean shouldRenderOffScreen() {
        // 主格出了视野，炉身和盖还可能在画面里。
        return true;
    }

    @Override
    public int getViewDistance() {
        return FurnaceParts.VIEW_DISTANCE;
    }
}
