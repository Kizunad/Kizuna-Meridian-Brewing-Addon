package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Pattern;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/**
 * 整座放下的药炉的主格。熬药的规矩不在这里：右键由 {@link BrewingFurnaces} 统一接，它把这座炉认成一张
 * {@link FurnaceLayout}，之后和用方块搭的药炉走同一段代码。这里只管放下、拆掉和把炉况给客户端看。
 */
final class MedicineFurnaceBlock extends PlacedFurnaceBlock {
    private final MedicineFurnaceModel model;
    private Pattern pattern;

    MedicineFurnaceBlock(MedicineFurnaceModel model, Properties properties) {
        super(model.shape(), properties);
        this.model = model;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    MedicineFurnaceModel model() {
        return model;
    }

    /** 这种炉的格子表；两种方块都登记完以后才编得出来。 */
    Pattern pattern() {
        if (pattern == null) {
            pattern = model.pattern(defaultBlockState(), part(BlockPos.ZERO));
        }
        return pattern;
    }

    @Override
    PlacedFurnacePart part(BlockPos cell) {
        return MedicineFurnaces.part(model.tier());
    }

    @Override
    BlockPos front() {
        return model.front();
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    /** 正面朝 {@code facing}、主格在 {@code core} 的这种炉。 */
    FurnaceLayout layout(BlockPos core, Direction facing) {
        return new FurnaceLayout(pattern(), core.immutable(), Mirror.NONE, PlacedShape.turn(facing));
    }

    /** {@code pos} 是整座放下的药炉的哪一格都行，找出那座炉；不是，或主格没加载，就没有。 */
    static Optional<FurnaceLayout> at(LevelReader level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) {
            return Optional.empty();
        }
        BlockState state = level.getBlockState(pos);
        BlockPos core = state.getBlock() instanceof MedicineFurnacePartBlock ? PlacedFurnacePart.core(state, pos) : pos;
        if (!level.hasChunkAt(core)) {
            return Optional.empty();
        }
        BlockState found = level.getBlockState(core);
        return found.getBlock() instanceof MedicineFurnaceBlock furnace
                ? Optional.of(furnace.layout(core, found.getValue(FACING))) : Optional.empty();
    }

    @Override
    void placeParts(Level level, BlockPos core, BlockState state) {
        // 放好就算数，不用先空手点一下；同一处以前拆走的炉留下的水和余燃也接着用。
        super.placeParts(level, core, state);
        if (level instanceof ServerLevel server) {
            FurnaceRegister.of(server).remember(layout(core, state.getValue(FACING)));
        }
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
        // 没下锅的料、炉底和锅沿上的备料掉出来；水、余燃和已经起熬的那一锅留着，原地放回同一种炉就接着熬。
        FurnaceLayout layout = layout(pos, state.getValue(FACING));
        for (ItemStack stack : unbrewed(FurnaceRegister.of(level).batch(layout))) {
            Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), stack);
        }
        FurnaceRegister.of(level).forget(pos);
        FurnaceRegister.of(level).setDirty();
        FurnaceWorkers.formed(level, layout, false);
        super.affectNeighborsAfterRemoval(state, level, pos, moved);
    }

    private static List<ItemStack> unbrewed(FurnaceBatch batch) {
        // 取走以后批次里就没有了，不会放回去又多出一份。
        List<ItemStack> stacks = new ArrayList<>(batch.takeUnbrewed());
        stacks.addAll(batch.hearthStock);
        stacks.addAll(batch.rimStock);
        batch.hearthStock.clear();
        batch.rimStock.clear();
        return stacks;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MedicineFurnaceBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return MedicineFurnaceBlockEntity.steam(level, type);
    }
}
