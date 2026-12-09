package dev.kizuna.meridian.brewing.client;

import dev.kizuna.meridian.brewing.fabric.GolemWorkPose;
import net.minecraft.world.entity.AnimationState;

/** 铜傀儡渲染状态里带上药炉工人的四段动作播放状态。 */
public interface GolemWorkRenderState {
    AnimationState meridianBrewing$work(GolemWorkPose pose);
}
