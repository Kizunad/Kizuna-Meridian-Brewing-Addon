package dev.kizuna.meridian.brewing.fabric;

import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.golem.CopperGolem;

/** 丹炉铜傀儡三段专用动作的录像：直接起某一段（不走守炉的工序）。 */
public final class AlchemyGolemScenes {
    private AlchemyGolemScenes() {}

    public static void play(ServerLevel level, UUID id, GolemWorkPose pose) {
        if (!(level.getEntity(id) instanceof CopperGolem golem)) {
            throw new AssertionError("录像的铜傀儡不见了");
        }
        GolemWorkPose.set(golem, pose, true);
    }
}
