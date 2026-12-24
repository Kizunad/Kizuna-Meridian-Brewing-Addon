package dev.kizuna.meridian.brewing.fabric;

import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 丹炉炉心的方块入口；一炉丹的全部状态在方块实体里。
 * {@link #LIT} 只给人看：一炉正在炼、底下有火时为真，模型换成出气孔和腹底发光的那一份，并冒烟；
 * 二、三阶炉的烟和火苗另由 {@link PillFurnaceFireLook} 出。
 * {@link #SEAT} 也只给人看：一阶炉坐在营火、火盆、铁灶上时，整只炉往下沉，三足立在一副横架上，横架搭在火源顶沿，
 * 不再悬在半空。二、三阶炉心站在炉膛地面上，照旧不沉。
 * {@link #LID} 也只给人看：玩家掀盖、封炉、开炉的剪辑在事件刻改它（{@link PillFurnaceMotions}），规则不读它。
 * 模型由 scripts/seat_pill_furnace.py 按下沉量和盖的摆法从基础模型生成（炉身、盖各一份，multipart 拼）。
 */
final class PillFurnaceBlock extends Block implements EntityBlock {
    static final BooleanProperty LIT = BlockStateProperties.LIT;
    static final EnumProperty<Seat> SEAT = EnumProperty.create("seat", Seat.class);
    static final EnumProperty<Lid> LID = EnumProperty.create("lid", Lid.class);
    /** 在烧时的亮度：比灯笼低一档，白天从炉膛口也看得出里面有火。 */
    static final int LIT_LIGHT = 14;
    /** 出烟高度（像素，没下沉时）：盖钮出气孔、炉口。 */
    private static final double VENT_Y = 15.2;
    private static final double MOUTH_Y = 12.2;
    // 跟着方块模型走：三足、鼓腹、盖和盖钮（耳不算，太细）；坐在火源上时整体下沉，横架也算进去。
    private static final Map<Seat, VoxelShape> SHAPES = new EnumMap<>(Seat.class);

    static {
        for (Seat seat : Seat.values()) {
            double d = seat.drop;
            VoxelShape body = Shapes.or(
                    Block.box(3.5, -d, 10, 5.5, 3 - d, 12), Block.box(10.5, -d, 10, 12.5, 3 - d, 12),
                    Block.box(7, -d, 3.5, 9, 3 - d, 5.5),
                    Block.box(2.5, 3 - d, 2.5, 13.5, 12 - d, 13.5),
                    Block.box(4.5, 12 - d, 4.5, 11.5, 13.5 - d, 11.5),
                    Block.box(6.5, 13.5 - d, 6.5, 9.5, 15 - d, 9.5));
            if (seat != Seat.GROUND) {
                body = Shapes.or(body,
                        Block.box(0.25, -d - 1, 10.25, 15.75, -d, 13.25),
                        Block.box(0.25, -d - 1, 2.25, 15.75, -d, 4.75));
            }
            SHAPES.put(seat, body);
        }
    }

    /**
     * 炉底下是什么。下沉量（像素）= 16 - 火源顶沿高 - 横架厚 1：营火顶上横木高 7，
     * 火盆沿上回纹最高 8.05，铁灶托盘沿高 11.68（量自 iron_brazier、iron_stove 的 bbmodel）。
     */
    enum Seat implements StringRepresentable {
        GROUND("ground", 0),
        CAMPFIRE("campfire", 8),
        BRAZIER("brazier", 6.95),
        STOVE("stove", 3.32);

        private final String name;
        final double drop;

        Seat(String name, double drop) {
            this.name = name;
            this.drop = drop;
        }

        static Seat of(BlockState below) {
            if (below.is(Blocks.CAMPFIRE) || below.is(Blocks.SOUL_CAMPFIRE)) {
                return CAMPFIRE;
            }
            if (below.is(BrewingBlocks.IRON_BRAZIER)) {
                return BRAZIER;
            }
            if (below.is(BrewingBlocks.IRON_STOVE)) {
                return STOVE;
            }
            return GROUND;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    /** 炉盖在哪：盖在炉口上、提起悬着、上方被挡时刚离炉口，或斜靠在炉身某一侧。 */
    enum Lid implements StringRepresentable {
        CLOSED("closed", null),
        AJAR("ajar", null),
        RAISED("raised", null),
        NORTH("north", Direction.NORTH),
        EAST("east", Direction.EAST),
        SOUTH("south", Direction.SOUTH),
        WEST("west", Direction.WEST);

        private final String name;
        private final Direction side;

        Lid(String name, Direction side) {
            this.name = name;
            this.side = side;
        }

        /** 斜靠在炉身 {@code side} 这一侧。 */
        static Lid aside(Direction side) {
            for (Lid lid : values()) {
                if (lid.side == side) {
                    return lid;
                }
            }
            throw new IllegalArgumentException("盖只能靠在水平四侧：" + side);
        }

        /** 炉口露着（盖不在炉口上）。 */
        boolean mouthOpen() {
            return this != CLOSED;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    PillFurnaceBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LIT, false).setValue(SEAT, Seat.GROUND)
                .setValue(LID, Lid.CLOSED));
    }

    static int lightLevel(BlockState state) {
        return state.getValue(LIT) ? LIT_LIGHT : 0;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT, SEAT, LID);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(SEAT,
                Seat.of(context.getLevel().getBlockState(context.getClickedPos().below())));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        // 直接 setBlock 放下的（命令、测试、结构）不走 getStateForPlacement，这里补认一次底下的火源。
        Seat seat = Seat.of(level.getBlockState(pos.below()));
        if (state.getValue(SEAT) != seat) {
            level.setBlock(pos, state.setValue(SEAT, seat), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
                                     Direction direction, BlockPos neighborPos, BlockState neighborState,
                                     RandomSource random) {
        return direction == Direction.DOWN ? state.setValue(SEAT, Seat.of(neighborState)) : state;
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        // 只在烧时：盖着从盖钮出气孔冒烟，盖不在炉口上就从炉口冒、冒得更散；腹底偶尔窜一点火苗。
        // 粒子只在客户端，出错也不碰游戏状态。
        if (!state.getValue(LIT)) {
            return;
        }
        // 二、三阶炉的炉心嵌在炉身里，从盖钮冒的烟出不去；它们从炉顶出气孔冒烟，见 PillFurnaceFireLook。
        if (level.getBlockEntity(pos) instanceof PillFurnaceBlockEntity furnace && furnace.formed().isPresent()) {
            return;
        }
        double x = pos.getX() + 0.5;
        double z = pos.getZ() + 0.5;
        double y = pos.getY() - state.getValue(SEAT).drop / 16.0;
        boolean open = state.getValue(LID).mouthOpen();
        double spread = open ? 0.25 : 0.08;
        level.addParticle(ParticleTypes.SMOKE, x + (random.nextDouble() - 0.5) * spread,
                y + (open ? MOUTH_Y : VENT_Y) / 16.0, z + (random.nextDouble() - 0.5) * spread, 0, 0.04, 0);
        if (random.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.SMALL_FLAME, x + (random.nextDouble() - 0.5) * 0.3, y + 2.5 / 16.0,
                    z + (random.nextDouble() - 0.5) * 0.3, 0, 0.005, 0);
        }
        if (random.nextInt(8) == 0) {
            level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, y + (open ? MOUTH_Y : VENT_Y) / 16.0 + 0.02,
                    z, 0, 0.02, 0);
        }
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(SEAT));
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
