package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 整座放下的三阶丹炉的四口火，每口单独点、单独灭。刚放下都是阳火；拿灵魂沙或灵魂土点一口，那一口换成阴火，
 * 拿沙子点换回来，和药炉换火种用的东西一样。四口火种要一样才给热（{@link PillFurnaceForm.Formed#heat}）。
 */
final class PillGreatFireBlock extends PillFurnacePartBlock {
    static final BooleanProperty SOUL = BooleanProperty.create("soul");
    /** 是尺寸表里的第几口火。 */
    private static final IntegerProperty INDEX = IntegerProperty.create("fire", 0, 3);

    PillGreatFireBlock(Properties properties) {
        super(PillFurnaceModel.THIRD_TIER, properties);
        registerDefaultState(defaultBlockState().setValue(SOUL, false));
    }

    @Override
    PillFurnaceModel model() {
        return PillFurnaceModel.THIRD_TIER;
    }

    @Override
    PlacedFurnaceBlock furnace() {
        return AlchemyRegistry.PILL_FURNACE_LV3;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        // 只有四格，记第几口就够，不用记离主格多远。
        builder.add(FACING, LIT, SOUL, INDEX);
    }

    @Override
    BlockState put(BlockState state, BlockPos cell) {
        return state.setValue(INDEX, model().fires().indexOf(cell));
    }

    @Override
    BlockPos cellOf(BlockState state) {
        return model().fires().get(state.getValue(INDEX));
    }

    @Override
    boolean soul(BlockState state) {
        return state.getValue(SOUL);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, InteractionHand hand, BlockHitResult hit) {
        boolean toSoul = stack.is(Items.SOUL_SAND) || stack.is(Items.SOUL_SOIL);
        if (!toSoul && !stack.is(Items.SAND) || state.getValue(SOUL) == toSoul) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        if (!level.mayInteract(player, pos) || !player.mayBuild()) {
            return InteractionResult.PASS;
        }
        level.playSound(player, pos, toSoul ? SoundEvents.SOUL_SAND_PLACE : SoundEvents.SAND_PLACE,
                SoundSource.BLOCKS, 1.0F, 1.0F);
        if (!level.isClientSide()) {
            level.setBlock(pos, state.setValue(SOUL, toSoul), Block.UPDATE_ALL);
            stack.consume(1, player);
        }
        return InteractionResult.SUCCESS;
    }
}
