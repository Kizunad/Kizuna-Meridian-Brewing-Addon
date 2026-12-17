package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 丹炉炉心的方块入口；一炉丹的全部状态在方块实体里。
 * {@link #LIT} 只给人看：一炉正在炼、底下有火时为真，模型换成出气孔和腹底发光的那一份，并冒烟。
 */
final class PillFurnaceBlock extends Block implements EntityBlock {
    static final BooleanProperty LIT = BlockStateProperties.LIT;
    /** 在烧时的亮度：比营火暗，只够看出炉膛有火。 */
    static final int LIT_LIGHT = 7;
    // 跟着方块模型走：三足、鼓腹、盖和盖钮（耳不算，太细）。
    private static final VoxelShape SHAPE = Shapes.or(
            Block.box(3.5, 0, 10, 5.5, 3, 12), Block.box(10.5, 0, 10, 12.5, 3, 12), Block.box(7, 0, 3.5, 9, 3, 5.5),
            Block.box(2.5, 3, 2.5, 13.5, 12, 13.5),
            Block.box(4.5, 12, 4.5, 11.5, 13.5, 11.5),
            Block.box(6.5, 13.5, 6.5, 9.5, 15, 9.5));

    PillFurnaceBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LIT, false));
    }

    static int lightLevel(BlockState state) {
        return state.getValue(LIT) ? LIT_LIGHT : 0;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        // 只在烧时：盖钮出气孔冒烟，腹底偶尔窜一点火苗。粒子只在客户端，出错也不碰游戏状态。
        if (!state.getValue(LIT)) {
            return;
        }
        double x = pos.getX() + 0.5;
        double z = pos.getZ() + 0.5;
        level.addParticle(ParticleTypes.SMOKE, x + (random.nextDouble() - 0.5) * 0.08, pos.getY() + 15.2 / 16.0,
                z + (random.nextDouble() - 0.5) * 0.08, 0, 0.04, 0);
        if (random.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.SMALL_FLAME, x + (random.nextDouble() - 0.5) * 0.3, pos.getY() + 2.5 / 16.0,
                    z + (random.nextDouble() - 0.5) * 0.3, 0, 0.005, 0);
        }
        if (random.nextInt(8) == 0) {
            level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, pos.getY() + 15.5 / 16.0, z, 0, 0.02, 0);
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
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
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty()) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
        if (level.getBlockEntity(pos) instanceof PillFurnaceBlockEntity furnace) {
            return furnace.useItem(player, hand);
        }
        return InteractionResult.PASS;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (level.getBlockEntity(pos) instanceof PillFurnaceBlockEntity furnace) {
            return furnace.useEmptyHand(player);
        }
        return InteractionResult.PASS;
    }
}
