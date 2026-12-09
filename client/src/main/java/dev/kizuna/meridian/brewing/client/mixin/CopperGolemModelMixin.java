package dev.kizuna.meridian.brewing.client.mixin;

import dev.kizuna.meridian.brewing.client.GolemWorkModels;
import dev.kizuna.meridian.brewing.client.GolemWorkRenderState;
import dev.kizuna.meridian.brewing.fabric.GolemWorkPose;
import java.util.Map;
import net.minecraft.client.animation.KeyframeAnimation;
import net.minecraft.client.model.animal.golem.CopperGolemModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.CopperGolemRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 在原版行走、待机、开箱动作之后叠上药炉工人的专用动作。 */
@Mixin(CopperGolemModel.class)
public abstract class CopperGolemModelMixin {
    @Unique
    private Map<GolemWorkPose, KeyframeAnimation> meridianBrewing$work;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void meridianBrewing$bake(ModelPart root, CallbackInfo callback) {
        meridianBrewing$work = GolemWorkModels.bake(root);
    }

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/CopperGolemRenderState;)V",
            at = @At("TAIL"))
    private void meridianBrewing$apply(CopperGolemRenderState state, CallbackInfo callback) {
        var work = (GolemWorkRenderState) state;
        meridianBrewing$work.forEach((pose, animation) ->
                animation.apply(work.meridianBrewing$work(pose), state.ageInTicks));
    }
}
