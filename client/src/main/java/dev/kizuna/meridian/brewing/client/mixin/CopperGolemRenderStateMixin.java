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
    private final AnimationState[] meridianBrewing$work = meridianBrewing$states();

    @Unique
    private static AnimationState[] meridianBrewing$states() {
        AnimationState[] states = new AnimationState[GolemWorkPose.values().length];
        for (int i = 0; i < states.length; i++) {
            states[i] = new AnimationState();
        }
        return states;
    }

    @Override
    public AnimationState meridianBrewing$work(GolemWorkPose pose) {
        return meridianBrewing$work[pose.ordinal()];
    }
}
