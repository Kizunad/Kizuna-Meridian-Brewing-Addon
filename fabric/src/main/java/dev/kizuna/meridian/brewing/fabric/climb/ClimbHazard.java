package dev.kizuna.meridian.brewing.fabric.climb;

import net.minecraft.world.level.block.state.BlockState;

/** 有时会烫伤人的方块：烫的时候，贴面走的路线不许身体进这一格。 */
public interface ClimbHazard {
    /** 这个状态现在烫不烫。 */
    boolean burns(BlockState state);
}
