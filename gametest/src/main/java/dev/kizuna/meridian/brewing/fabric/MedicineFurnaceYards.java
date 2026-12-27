package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Cell;
import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

/** 给旧炉的用例摆整座放下的药炉：阶数照旧炉的图样名，火都点着（旧图样里营火也是燃的），三阶连箱子一起摆。 */
final class MedicineFurnaceYards {
    private static final BlockPos CORNER = new BlockPos(1, 1, 1);
    private static final String TIER_MARK = "lv";

    private MedicineFurnaceYards() {
    }

    static FurnaceLayout place(GameTestHelper context, String suffix, BlockPos center, Rotation rotation) {
        return placeAt(context.getLevel(), suffix, context.absolutePos(CORNER).offset(center), rotation);
    }

    static FurnaceLayout placeAt(ServerLevel level, String suffix, BlockPos core, Rotation rotation) {
        // suffix 是 lv1、lv2、lv3-auto。
        int tier = Character.digit(suffix.charAt(TIER_MARK.length()), 10);
        FurnaceLayout layout = stand(level, tier, core, rotation.rotate(Direction.NORTH));
        for (Cell cell : layout.pattern().cells()) {
            BlockPos pos = layout.world(cell);
            if (cell.role() == Role.INPUTS || cell.role() == Role.OUTPUTS) {
                level.setBlockAndUpdate(pos, cell.shown().rotate(rotation));
            } else if (cell.role() == Role.FIRES) {
                level.setBlockAndUpdate(pos, level.getBlockState(pos).setValue(PlacedFurnacePart.LIT, true));
            }
        }
        return layout;
    }

    /** 只立炉，火灭着，不摆箱子。 */
    static FurnaceLayout stand(ServerLevel level, int tier, BlockPos core, Direction facing) {
        MedicineFurnaceBlock furnace = MedicineFurnaces.block(tier);
        BlockState state = furnace.defaultBlockState().setValue(PlacedFurnaceBlock.FACING, facing);
        level.setBlockAndUpdate(core, state);
        furnace.placeParts(level, core, state);
        return furnace.layout(core, facing);
    }
}
