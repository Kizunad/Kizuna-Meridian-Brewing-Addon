package dev.kizuna.meridian.brewing.client.mixin;

import dev.kizuna.meridian.brewing.client.GolemWorkRenderState;
import dev.kizuna.meridian.brewing.fabric.GolemWorkPose;
import net.minecraft.client.renderer.entity.state.CopperGolemRenderState;
import net.minecraft.world.entity.AnimationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(CopperGolemRenderState.class)
public abstract class CopperGolemRenderStateMixin implements GolemWorkRenderState {
    @Unique
    private final AnimationState[] meridianBrewing$work = {
            new AnimationState(), new AnimationState(), new AnimationState(), new AnimationState(),
            new AnimationState()};

    @Override
    public AnimationState meridianBrewing$work(GolemWorkPose pose) {
        return meridianBrewing$work[pose.ordinal()];
    }
}
