package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewQiTally;
import dev.kizuna.meridian.brewing.server.FireKind;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;

/** 炉窗与自动炉钟向所在方块或多方块结构查询的世界状态。 */
interface BrewStation {
    ServerLevel level();
    BlockPos anchor();
    AABB bounds();
    FurnaceBatch batch();
    boolean available();
    void changed();
    int grade();
    FireKind fireKind();
    long fuelSeconds();

    default boolean continuousFire() {
        return false;
    }

    /** 这一锅的耗元账；自动炉记在批次上，手熬的单口釜由釜自己记。 */
    default Optional<BrewQiTally> qiTally() {
        return Optional.ofNullable(batch().tally);
    }
}
