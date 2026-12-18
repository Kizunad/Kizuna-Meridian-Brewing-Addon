package dev.kizuna.meridian.brewing.clienttest.mixin;

import dev.kizuna.meridian.brewing.clienttest.CameraPin;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 实拍机位：钉住时镜头摆到固定的位置和朝向（第三人称下摆，玩家照常画出来）。只在 clienttest 里。 */
@Mixin(Camera.class)
public abstract class CameraPinMixin {
    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void meridianBrewingClienttest$pin(float partialTick, CallbackInfo callback) {
        CameraPin.Pose pose = CameraPin.current();
        if (pose != null) {
            setRotation(pose.yaw(), pose.pitch());
            setPosition(pose.eye());
        }
    }
}
