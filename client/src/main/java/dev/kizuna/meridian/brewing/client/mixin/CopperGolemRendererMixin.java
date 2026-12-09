package dev.kizuna.meridian.brewing.client.mixin;

import dev.kizuna.meridian.brewing.client.GolemWorkRenderState;
import dev.kizuna.meridian.brewing.fabric.GolemWorkPose;
import net.minecraft.client.renderer.entity.CopperGolemRenderer;
import net.minecraft.client.renderer.entity.state.CopperGolemRenderState;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CopperGolemRenderer.class)
public abstract class CopperGolemRendererMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/animal/golem/CopperGolem;"
            + "Lnet/minecraft/client/renderer/entity/state/CopperGolemRenderState;F)V", at = @At("TAIL"))
    private void meridianBrewing$copyWork(CopperGolem entity, CopperGolemRenderState state, float partialTicks,
                                         CallbackInfo callback) {
        var animated = (GolemWorkPose.Animated) entity;
        var target = (GolemWorkRenderState) state;
        for (GolemWorkPose pose : GolemWorkPose.values()) {
            target.meridianBrewing$work(pose).copyFrom(animated.meridianBrewing$animation(pose));
        }
    }
}
