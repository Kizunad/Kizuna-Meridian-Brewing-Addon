package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 整座放下的丹炉的主格：带着 {@link PillFurnaceBlockEntity}，炼丹规则和旧搭法是同一套。
 * 其余占住的格是 {@link PillFurnacePartBlock}。
 */
final class PillFurnaceModelBlock extends PlacedFurnaceBlock {
    private final PillFurnaceModel model;

    PillFurnaceModelBlock(PillFurnaceModel model, Properties properties) {
        super(model.shape(), properties);
        this.model = model;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)
                .setValue(PillFurnaceBlock.LIT, false)
                .setValue(PillFierceFire.FIERCE, PillFierceFire.NONE)
                .setValue(PillFurnaceBlock.LID, PillFurnaceBlock.Lid.CLOSED));
    }

    PillFurnaceModel model() {
        return model;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PillFurnaceBlock.LIT, PillFurnaceBlock.LID, PillFierceFire.FIERCE);
    }

    @Override
    PlacedFurnacePart part(BlockPos cell) {
        if (model.tier() == PillFurnaceForm.SECOND_TIER) {
            return AlchemyRegistry.PILL_FURNACE_LV2_PART;
        }
        return model.fires().contains(cell) ? AlchemyRegistry.PILL_FURNACE_LV3_FIRE
                : AlchemyRegistry.PILL_FURNACE_LV3_PART;
    }

    @Override
    BlockPos front() {
        return new BlockPos(0, 0, -model.radius());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PillFurnaceBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level, BlockState state, BlockEntityType<T> type) {
        return PillFurnaceBlockEntity.ticker(type);
    }

    @Override
    protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int event, int value) {
        // 炉盖开始动、停下，由主格告诉看得见它的客户端。
        return level.getBlockEntity(pos) instanceof PillFurnaceBlockEntity furnace
                && furnace.triggerEvent(event, value);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, InteractionHand hand, BlockHitResult hit) {
        return use(level, pos, player, hand, stack);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        return useEmptyHand(level, pos, player);
    }

    /** 拿着东西点炉子的任一格，都算点主格。 */
    static InteractionResult use(Level level, BlockPos core, Player player, InteractionHand hand, ItemStack stack) {
        if (stack.isEmpty()) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        return level.getBlockEntity(core) instanceof PillFurnaceBlockEntity furnace
                ? furnace.useItem(player, hand) : InteractionResult.PASS;
    }

    static InteractionResult useEmptyHand(Level level, BlockPos core, Player player) {
        return level.getBlockEntity(core) instanceof PillFurnaceBlockEntity furnace
                ? furnace.useEmptyHand(player) : InteractionResult.PASS;
    }
}
