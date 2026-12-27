package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 整座放下的药炉里主格以外的一格。火口点着、灭掉和营火一样；添水、投料、添柴、调火都由 {@link BrewingFurnaces} 先接走，
 * 轮到这里的只有点火和灭火。二阶默认烧阴火，火口暗一些，和旧炉的灵魂营火一样。
 */
final class MedicineFurnacePartBlock extends PlacedFurnacePart {
    private static final int SUN_LIGHT = 15;
    private static final int SOUL_LIGHT = 10;
    private static final int SOUL_TIER = 2;

    private final MedicineFurnaceModel model;

    MedicineFurnacePartBlock(MedicineFurnaceModel model, Properties properties) {
        super(model.shape(), state -> state.getValue(LIT) ? light(model) : 0, properties);
        this.model = model;
    }

    private static int light(MedicineFurnaceModel model) {
        return model.tier() == SOUL_TIER ? SOUL_LIGHT : SUN_LIGHT;
    }

    @Override
    PlacedFurnaceBlock furnace() {
        return MedicineFurnaces.block(model.tier());
    }

    @Override
    boolean fireMouth(BlockPos cell) {
        return model.fires().contains(cell);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, InteractionHand hand, BlockHitResult hit) {
        InteractionResult kindled = kindle(stack, state, level, pos, player, hand);
        return kindled != null ? kindled : super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (state.getValue(LIT)) {
            // 投过沙子、灵魂沙的炉，火种和这一阶原来的不一样，照主格记的来。
            boolean soul = level.getBlockEntity(core(state, pos)) instanceof MedicineFurnaceBlockEntity furnace
                    ? furnace.look().soulFire() : light(model) == SOUL_LIGHT;
            flicker(level, pos, random, soul);
        }
    }
}
