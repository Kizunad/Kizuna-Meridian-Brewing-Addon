package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** 客户端实拍「整座放下的二阶丹炉」用的服务端一侧：放一座炉、点火灭火。只在 clienttest 里用。 */
public final class PillPlacedScenes {
    private PillPlacedScenes() {
    }

    /** 主格放在 {@code core}，炉门朝南，两口火都灭着。 */
    public static void build(ServerLevel level, BlockPos core) {
        BlockState state = AlchemyRegistry.PILL_FURNACE_LV2.defaultBlockState()
                .setValue(PillFurnaceModelBlock.FACING, Direction.SOUTH);
        level.setBlockAndUpdate(core, state);
        AlchemyRegistry.PILL_FURNACE_LV2.placeParts(level, core, state);
    }

    /** 阳火盆、阴火盆各自点着或灭掉。 */
    public static void fires(ServerLevel level, BlockPos core, boolean sun, boolean soul) {
        PillFurnaceModel model = PillFurnaceModel.SECOND_TIER;
        model.sunFires().forEach(cell -> fire(level, core, cell, sun));
        model.soulFires().forEach(cell -> fire(level, core, cell, soul));
    }

    private static void fire(ServerLevel level, BlockPos core, BlockPos cell, boolean lit) {
        BlockPos pos = PlacedShape.world(core, cell, Direction.SOUTH);
        level.setBlock(pos, level.getBlockState(pos).setValue(PillFurnacePartBlock.LIT, lit), Block.UPDATE_ALL);
    }
}
