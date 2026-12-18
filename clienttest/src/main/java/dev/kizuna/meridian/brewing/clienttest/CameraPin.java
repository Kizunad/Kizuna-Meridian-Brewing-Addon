package dev.kizuna.meridian.brewing.clienttest;

import net.minecraft.world.phys.Vec3;

/** 实拍时把镜头钉在固定机位（{@code CameraPinMixin} 读）；null 表示不钉，镜头照常跟玩家。只在客户端线程改。 */
public final class CameraPin {
    public record Pose(Vec3 eye, float yaw, float pitch) {
        /** 从 {@code eye} 看向 {@code target}；原版偏航 0 朝 +Z，俯仰为正时低头。 */
        static Pose looking(Vec3 eye, Vec3 target) {
            Vec3 d = target.subtract(eye);
            return new Pose(eye, (float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                    (float) Math.toDegrees(Math.atan2(-d.y, d.horizontalDistance())));
        }
    }

    private static Pose current;

    private CameraPin() {
    }

    public static Pose current() {
        return current;
    }

    static void set(Pose pose) {
        current = pose;
    }
}
