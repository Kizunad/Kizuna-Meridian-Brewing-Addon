package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.climb.ClimbHazard;
import java.util.function.ToIntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 整座放下的炉里主格以外的一格：只记自己在炉子的哪一格，挡路、能点，样子由主格的模型统一画。
 * 火口那几格另外记着燃没燃（{@link #LIT}），打火石、火焰弹点着，铲子灭掉，和营火一样。
 */
abstract class PlacedFurnacePart extends Block implements ClimbHazard {
    static final EnumProperty<Direction> FACING = BlockStateProperties.HORIZONTAL_FACING;
    static final BooleanProperty LIT = BlockStateProperties.LIT;
    /** 五格见方、六格高以内的炉用这一套。 */
    private static final Grid NEAR = Grid.of(2, 5);

    private static final double FLAME_HEIGHT = 0.6;
    private static final double FLAME_SPREAD = 0.4;
    private static final int CRACKLE_ODDS = 24;
    /** 和原版营火一样，踩一下掉半颗心。 */
    private static final float BURN = 1.0F;

    private final PlacedShape shape;

    /** 亮度从参数传进来：父类构造时就要按状态算，那会儿实例字段还没赋值。 */
    PlacedFurnacePart(PlacedShape shape, ToIntFunction<BlockState> light, Properties properties) {
        super(properties.lightLevel(light));
        this.shape = shape;
        BlockState plain = stateDefinition.any().setValue(FACING, Direction.NORTH);
        registerDefaultState(plain.hasProperty(LIT) ? plain.setValue(LIT, false) : plain);
    }

    /**
     * 方块状态里记离主格几格的三项，按正面朝北算；东西和南北加了 {@code radius}，好从 0 数起。
     * 范围按炉的大小给，不让小炉也背上大炉那么多种状态。
     */
    record Grid(int radius, IntegerProperty east, IntegerProperty up, IntegerProperty south) {
        static Grid of(int radius, int top) {
            return new Grid(radius, IntegerProperty.create("east", 0, 2 * radius),
                    IntegerProperty.create("up", 0, top), IntegerProperty.create("south", 0, 2 * radius));
        }

        BlockState put(BlockState state, BlockPos cell) {
            return state.setValue(east, cell.getX() + radius).setValue(up, cell.getY())
                    .setValue(south, cell.getZ() + radius);
        }

        BlockPos cell(BlockState state) {
            return new BlockPos(state.getValue(east) - radius, state.getValue(up), state.getValue(south) - radius);
        }
    }

    /** 这种占位格记位置的范围。父类构造时就要用，只能返回常量。 */
    Grid grid() {
        return NEAR;
    }

    /** 这种占位格里有没有火口；没有就不带 {@link #LIT}。同样只能返回常量。 */
    boolean kindles() {
        return true;
    }

    /** 把 {@code state} 改成记着尺寸表里的 {@code cell} 这一格。 */
    BlockState put(BlockState state, BlockPos cell) {
        return grid().put(state, cell);
    }

    /** {@code state} 记着尺寸表里的哪一格。 */
    BlockPos cellOf(BlockState state) {
        return grid().cell(state);
    }

    /** 这一格归哪种炉的主格管。 */
    abstract PlacedFurnaceBlock furnace();

    /** 是不是能点着的火口。 */
    abstract boolean fireMouth(BlockPos cell);

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, grid().east(), grid().up(), grid().south());
        if (kindles()) {
            builder.add(LIT);
        }
    }

    /** 尺寸表里 {@code cell} 那一格的方块状态，火灭着。 */
    BlockState at(BlockPos cell, Direction facing) {
        return put(defaultBlockState().setValue(FACING, facing), cell);
    }

    /** 尺寸表里的哪一格。 */
    static BlockPos cell(BlockState state) {
        return ((PlacedFurnacePart) state.getBlock()).cellOf(state);
    }

    /** 这个方块状态是不是那座炉的那一格；火燃没燃不管。 */
    boolean belongs(BlockState state, BlockPos cell, Direction facing) {
        return state.is(this) && state.getValue(FACING) == facing && cell(state).equals(cell);
    }

    /** 主格在哪。 */
    static BlockPos core(BlockState state, BlockPos pos) {
        return pos.subtract(PlacedShape.world(BlockPos.ZERO, cell(state), state.getValue(FACING)));
    }

    private boolean orphaned(BlockState state, LevelReader level, BlockPos pos) {
        // 主格所在的区块没加载时不下结论。
        BlockPos core = core(state, pos);
        return level.hasChunkAt(core) && !furnace().standsAt(level, core, state.getValue(FACING));
    }

    /**
     * 拿着点火或灭火的东西点在火口上：点着或灭掉，工具照原版磨损，火焰弹用掉一个。
     * 不是这回事返回 null，由各种炉自己接着办。
     */
    InteractionResult kindle(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                             InteractionHand hand) {
        boolean lit = lit(state);
        boolean tool = lit ? stack.is(ItemTags.SHOVELS)
                : stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE);
        if (!tool || !fireMouth(cell(state))) {
            return null;
        }
        if (!level.mayInteract(player, pos) || !player.mayBuild()) {
            return InteractionResult.PASS;
        }
        SoundEvent sound = lit ? SoundEvents.FIRE_EXTINGUISH
                : stack.is(Items.FIRE_CHARGE) ? SoundEvents.FIRECHARGE_USE : SoundEvents.FLINTANDSTEEL_USE;
        level.playSound(player, pos, sound, SoundSource.BLOCKS, 1.0F, 1.0F);
        if (!level.isClientSide()) {
            level.setBlock(pos, state.setValue(LIT, !lit), Block.UPDATE_ALL);
            if (stack.is(Items.FIRE_CHARGE)) {
                stack.consume(1, player);
            } else {
                stack.hurtAndBreak(1, player, hand);
            }
        }
        return InteractionResult.SUCCESS;
    }

    /** 燃着的火口：添几点火星，偶尔噼啪一声；火本身由模型画。 */
    static void flicker(Level level, BlockPos pos, RandomSource random, boolean soul) {
        level.addParticle(soul ? ParticleTypes.SOUL_FIRE_FLAME : ParticleTypes.SMALL_FLAME,
                pos.getX() + 0.5 + (random.nextDouble() - 0.5) * FLAME_SPREAD, pos.getY() + FLAME_HEIGHT,
                pos.getZ() + 0.5 + (random.nextDouble() - 0.5) * FLAME_SPREAD, 0, 0.01, 0);
        if (random.nextInt(CRACKLE_ODDS) == 0) {
            level.playLocalSound(pos, SoundEvents.CAMPFIRE_CRACKLE, SoundSource.BLOCKS,
                    0.5F + random.nextFloat() * 0.5F, 0.6F + random.nextFloat() * 0.7F, false);
        }
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
                                     Direction side, BlockPos sidePos, BlockState sideState, RandomSource random) {
        return orphaned(state, level, pos) ? Blocks.AIR.defaultBlockState() : state;
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
        // 少了一格整座都掉：拆主格，物品和炉里的药由主格掉，其余的格也由它收。
        super.affectNeighborsAfterRemoval(state, level, pos, moved);
        if (!orphaned(state, level, pos)) {
            level.destroyBlock(core(state, pos), true);
        }
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        // 创造模式不出物品：先悄悄拿掉主格，免得它跟着掉出一座炉。
        if (!level.isClientSide() && player.preventsBlockDrops() && !orphaned(state, level, pos)) {
            level.setBlock(core(state, pos), Blocks.AIR.defaultBlockState(),
                    Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shape.outline(cell(state), state.getValue(FACING));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                           CollisionContext context) {
        // 汤点得到，但不挡路：扔进去的东西沉到锅底。
        return shape.at(cell(state), state.getValue(FACING));
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        // 炉身里半格高的空当不算路：铜傀儡、村民绕着走，不会钻到锅底下出不来。
        return false;
    }

    /** 这一格的火燃着。 */
    static boolean lit(BlockState state) {
        return state.hasProperty(LIT) && state.getValue(LIT);
    }

    /** 燃着的火口：踩进去和踩营火一样会烫，傀儡爬墙也绕开。 */
    @Override
    public boolean burns(BlockState state) {
        return lit(state) && fireMouth(cell(state));
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity,
                                InsideBlockEffectApplier effects, boolean precise) {
        if (burns(state) && entity instanceof LivingEntity && level instanceof ServerLevel server) {
            entity.hurtServer(server, level.damageSources().campfire(), BURN);
        }
        super.entityInside(state, level, pos, entity, effects, precise);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        // 朝向翻过来以后，左边的格换到右边。
        if (mirror == Mirror.NONE) {
            return state;
        }
        Direction facing = state.getValue(FACING);
        Direction turned = shape.mirrored(mirror, facing);
        BlockPos cell = PlacedShape.mirrored(cell(state), mirror, facing, turned);
        return put(state.setValue(FACING, turned), cell);
    }
}
