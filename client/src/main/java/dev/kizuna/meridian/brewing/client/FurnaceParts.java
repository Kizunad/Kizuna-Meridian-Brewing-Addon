package dev.kizuna.meridian.brewing.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.kizuna.backpack3d.client.ModelAsset;
import dev.kizuna.backpack3d.client.ModelResources;
import java.util.List;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** 整座放下的炉分件画时共用的几步：摆到主格上、取光、画一件。 */
final class FurnaceParts {
    /** 炉子高好几格，比一般方块实体看得远。 */
    static final int VIEW_DISTANCE = 128;
    private static final float PIXEL = 1 / 16f;

    private FurnaceParts() {
    }

    /** 从方块角上换到模型原点，单位换成像素，正面转到 {@code facing}；用完由调用方 popPose。 */
    static void enter(PoseStack matrices, Direction facing, Vec3 origin) {
        matrices.pushPose();
        matrices.translate(0.5f, 0, 0.5f);
        matrices.mulPose(Axis.YP.rotationDegrees(180 - facing.toYRot()));
        matrices.scale(PIXEL, PIXEL, PIXEL);
        matrices.translate(origin.x, origin.y, origin.z);
    }

    /** 主格埋在炉身里，环境光取它自己和外面几格里最亮的一处。 */
    static int light(Level level, int own, List<BlockPos> outside) {
        int light = own;
        for (BlockPos open : outside) {
            light = LightCoordsUtil.max(light, LightCoordsUtil.getLightCoords(level, open));
        }
        return light;
    }

    static void draw(String model, PoseStack matrices, SubmitNodeCollector collector, int light) {
        draw(model, matrices, collector, light, null);
    }

    /** {@code tint} 乘到贴图上，null 是照原色。 */
    static void draw(String model, PoseStack matrices, SubmitNodeCollector collector, int light, Integer tint) {
        // 模型随资源重载整体换掉，每帧重新查；没加载成功时 BS3D 只警告一次。
        ModelAsset asset = ModelResources.find(BrewingClient.id(model).toString());
        if (asset != null) {
            asset.render(matrices, collector, 0f, tint, light, OverlayTexture.NO_OVERLAY);
        }
    }

    /** 自己发亮的：火、灯、炭。 */
    static void glow(String model, PoseStack matrices, SubmitNodeCollector collector) {
        draw(model, matrices, collector, LightCoordsUtil.FULL_BRIGHT);
    }

    /** 自己发亮、又画在别处的一件，{@code at} 是像素。 */
    static void glowAt(String model, Vec3 at, PoseStack matrices, SubmitNodeCollector collector) {
        matrices.pushPose();
        matrices.translate(at.x, at.y, at.z);
        glow(model, matrices, collector);
        matrices.popPose();
    }
}
