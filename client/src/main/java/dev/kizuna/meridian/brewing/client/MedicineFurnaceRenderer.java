package dev.kizuna.meridian.brewing.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.kizuna.meridian.brewing.fabric.MedicineFurnaceBlockEntity;
import dev.kizuna.meridian.brewing.fabric.MedicineFurnaceLook;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.Vec3;

/**
 * 整座放下的药炉：炉身、长勺照环境光画，灯和火全亮；汤是灰度图，乘上这一锅的药色（见 {@link SoupColour}），
 * 水少就整件往下沉，汤泡跟着汤面走。
 * 每口火各画各的，只着一口或火档低时用小火苗。样子由 {@link MedicineFurnaceLook} 给。
 */
final class MedicineFurnaceRenderer
        implements BlockEntityRenderer<MedicineFurnaceBlockEntity, MedicineFurnaceRenderer.State> {
    private static final String PREFIX = "medicine_furnace_lv";
    /** 一阶的火窝在灶口里，二、三阶的火是敞开的，两套火苗不通用。 */
    private static final String STOVE_FLAME = "medicine_furnace_flame_";
    private static final String OPEN_FLAME = "medicine_furnace_openfire_";
    private static final int TIERS = 3;
    private static final int FRAMES = 4;
    private static final int FLAME_TICKS = 3;
    /** 汤泡比汤面亮一点。 */
    private static final float FOAM = 1.18F;
    static final List<String> MODELS = models();

    /** 一帧要画的东西；没有炉子可画时 {@code look} 是空的。 */
    static final class State extends BlockEntityRenderState {
        private MedicineFurnaceLook look;
        private int light;
        private long time;
    }

    private static List<String> models() {
        // 每一阶四样加汤泡四帧，三阶另有灯和箱位的铜框；火苗两套，阴阳、大小各四帧。
        List<String> models = new ArrayList<>();
        for (int tier = 1; tier <= TIERS; tier++) {
            for (String part : List.of("_body", "_soup", "_ladle")) {
                models.add(PREFIX + tier + part);
            }
            for (int frame = 0; frame < FRAMES; frame++) {
                models.add(PREFIX + tier + "_bubble" + frame);
            }
        }
        models.add(PREFIX + TIERS + "_lamp");
        models.add(PREFIX + TIERS + "_slots");
        for (String set : List.of(STOVE_FLAME, OPEN_FLAME)) {
            for (String kind : List.of("yang_small", "yang_big", "yin_small", "yin_big")) {
                for (int frame = 0; frame < FRAMES; frame++) {
                    models.add(set + kind + frame);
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
    public void extractRenderState(MedicineFurnaceBlockEntity furnace, State state, float partialTick, Vec3 camera,
                                   ModelFeatureRenderer.CrumblingOverlay breaking) {
        BlockEntityRenderer.super.extractRenderState(furnace, state, partialTick, camera, breaking);
        state.look = MedicineFurnaceLook.of(furnace, partialTick).orElse(null);
        if (state.look != null) {
            state.light = FurnaceParts.light(furnace.getLevel(), state.lightCoords, state.look.lightFrom());
            state.time = furnace.getLevel().getGameTime();
        }
    }

    @Override
    public void submit(State state, PoseStack matrices, SubmitNodeCollector collector, CameraRenderState camera) {
        MedicineFurnaceLook look = state.look;
        if (look == null) {
            return;
        }
        String name = PREFIX + look.tier();
        FurnaceParts.enter(matrices, look.facing(), look.origin());
        FurnaceParts.draw(name + "_body", matrices, collector, state.light);
        if (look.tier() == TIERS) {
            FurnaceParts.glow(name + "_lamp", matrices, collector);
            FurnaceParts.draw(name + "_slots", matrices, collector, state.light);
        }
        for (MedicineFurnaceLook.Flame flame : look.flames()) {
            FurnaceParts.glowAt((look.tier() == 1 ? STOVE_FLAME : OPEN_FLAME) + (flame.soul() ? "yin_" : "yang_")
                    + (flame.big() ? "big" : "small") + frame(state.time, FLAME_TICKS),
                    flame.at(), matrices, collector);
        }
        if (look.water()) {
            soup(name, look, state, matrices, collector);
        }
        matrices.pushPose();
        matrices.mulPose(Axis.YP.rotationDegrees(look.ladle()));
        FurnaceParts.draw(name + "_ladle", matrices, collector, state.light);
        matrices.popPose();
        matrices.popPose();
    }

    private static void soup(String name, MedicineFurnaceLook look, State state, PoseStack matrices,
                             SubmitNodeCollector collector) {
        matrices.pushPose();
        matrices.translate(0, -look.sunk(), 0);
        int colour = SoupColour.in(look.tier(), look.colour());
        FurnaceParts.draw(name + "_soup", matrices, collector, state.light, ARGB.opaque(colour));
        if (look.bubble() > 0) {
            FurnaceParts.draw(name + "_bubble" + frame(state.time, look.bubble()), matrices, collector, state.light,
                    ARGB.opaque(ARGB.scaleRGB(colour, FOAM)));
        }
        matrices.popPose();
    }

    private static int frame(long time, int ticks) {
        return (int) (time / ticks % FRAMES);
    }

    @Override
    public boolean shouldRenderOffScreen() {
        // 主格出了视野，锅和灶还可能在画面里。
        return true;
    }

    @Override
    public int getViewDistance() {
        return FurnaceParts.VIEW_DISTANCE;
    }
}
