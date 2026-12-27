package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 一件物品放下一整座的炉的主格，丹炉和药炉共用。其余占住的格是 {@link PlacedFurnacePart}，自己不存东西。
 * 主格没了，占位格一起收走；占位格缺了一格，整座也掉。只有主格的掉落表出东西，所以一座只掉一件。
 */
abstract class PlacedFurnaceBlock extends Block implements EntityBlock {
    static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** 整座一起换时不让半成品互相检查。 */
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private final PlacedShape shape;

    PlacedFurnaceBlock(PlacedShape shape, Properties properties) {
        super(properties);
        this.shape = shape;
    }

    PlacedShape shape() {
        return shape;
    }

    /** {@code cell} 那一格用的占位方块。 */
    abstract PlacedFurnacePart part(BlockPos cell);

    /** 摆的时候落在点中那一格的是哪一格：正面那一排的中间。 */
    abstract BlockPos front();

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        // 正面对着放炉的人。
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    /** 主格放好以后补齐其余的格；火口都灭着。 */
    void placeParts(Level level, BlockPos core, BlockState state) {
        Direction facing = state.getValue(FACING);
        for (BlockPos cell : shape.cells().keySet()) {
            if (!cell.equals(BlockPos.ZERO)) {
                level.setBlock(PlacedShape.world(core, cell, facing), part(cell).at(cell, facing), QUIET);
            }
        }
    }

    /** 占住的格是不是都还在；没加载的区块当作还在。 */
    boolean intact(Level level, BlockPos core, BlockState state) {
        Direction facing = state.getValue(FACING);
        for (BlockPos cell : shape.cells().keySet()) {
            BlockPos pos = PlacedShape.world(core, cell, facing);
            if (!cell.equals(BlockPos.ZERO) && level.isLoaded(pos)
                    && !part(cell).belongs(level.getBlockState(pos), cell, facing)) {
                return false;
            }
        }
        return true;
    }

    /** {@code pos} 上是不是一座正面朝 {@code facing} 的本种炉的主格。 */
    boolean standsAt(LevelReader level, BlockPos pos, Direction facing) {
        BlockState state = level.getBlockState(pos);
        return state.is(this) && state.getValue(FACING) == facing;
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
        // 先悄悄收完所有占位格，再通知四周，免得一格一格互相触发。
        super.affectNeighborsAfterRemoval(state, level, pos, moved);
        Direction facing = state.getValue(FACING);
        for (BlockPos cell : shape.cells().keySet()) {
            BlockPos part = PlacedShape.world(pos, cell, facing);
            if (!cell.equals(BlockPos.ZERO) && part(cell).belongs(level.getBlockState(part), cell, facing)) {
                level.setBlock(part, Blocks.AIR.defaultBlockState(), QUIET | Block.UPDATE_SUPPRESS_DROPS);
            }
        }
        for (BlockPos cell : shape.cells().keySet()) {
            BlockPos part = PlacedShape.world(pos, cell, facing);
            level.getBlockState(part).updateNeighbourShapes(level, part, Block.UPDATE_ALL);
            level.updateNeighborsAt(part, this);
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shape.at(BlockPos.ZERO, state.getValue(FACING));
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        // 和占位格一样，整座炉都不算路。
        return false;
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, shape.mirrored(mirror, state.getValue(FACING)));
    }
}
