package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

/** 整座放下的药炉的炉窗：和用方块搭的炉同一份用例。 */
public final class MedicineFurnaceMenuGameTest extends FurnaceMenuGameTest {
    @Override
    FurnaceLayout yard(GameTestHelper context, String suffix, BlockPos center, Mirror mirror, Rotation rotation) {
        return MedicineFurnaceYards.place(context, suffix, center, rotation);
    }
}
