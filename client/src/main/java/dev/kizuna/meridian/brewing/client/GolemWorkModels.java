package dev.kizuna.meridian.brewing.client;

import dev.kizuna.meridian.brewing.fabric.GolemWorkPose;
import java.util.Map;
import net.minecraft.client.animation.KeyframeAnimation;
import net.minecraft.client.model.geom.ModelPart;

/** 给模型混入用的公开入口。 */
public final class GolemWorkModels {
    private GolemWorkModels() {}

    public static Map<GolemWorkPose, KeyframeAnimation> bake(ModelPart root) {
        return GolemWorkAnimations.bake(root);
    }
}
