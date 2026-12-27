package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.HeatSourceKind;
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
 * 整座放下的丹炉里主格以外的一格，这一种是二阶的：两口火一口阳火一口阴火，点着就一直燃，不烧燃料；台前两盏灯常亮。
 * 三阶占的格多，炉身和火口分成 {@link PillGreatPartBlock}、{@link PillGreatFireBlock} 两种。
 */
class PillFurnacePartBlock extends PlacedFurnacePart {
    /** 和原版营火、魂火营火一样亮。 */
    private static final int SUN_LIGHT = 15;
    private static final int SOUL_LIGHT = 10;
    /** 台上的灯：比营火暗一点，不管点没点火都亮。 */
    private static final int LAMP_LIGHT = 12;

    PillFurnacePartBlock(Properties properties) {
        this(PillFurnaceModel.SECOND_TIER, properties);
    }

    PillFurnacePartBlock(PillFurnaceModel model, Properties properties) {
        super(model.shape(), PillFurnacePartBlock::lightLevel, properties);
    }

    /** 哪一份尺寸表。父类构造时就要用，只能返回常量。 */
    PillFurnaceModel model() {
        return PillFurnaceModel.SECOND_TIER;
    }

    /** 这口火燃着的时候是不是阴火。 */
    boolean soul(BlockState state) {
        return model().mouth(cell(state)) == PillFurnaceModel.Mouth.SOUL;
    }

    @Override
    PlacedFurnaceBlock furnace() {
        return AlchemyRegistry.PILL_FURNACE_LV2;
    }

    @Override
    final boolean fireMouth(BlockPos cell) {
        return model().mouth(cell) != PillFurnaceModel.Mouth.NONE;
    }

    /** 这口火给什么热；不是火口或没点着就没有。 */
    static HeatSourceKind burning(BlockState state) {
        if (!(state.getBlock() instanceof PillFurnacePartBlock part) || !part.burns(state)) {
            return HeatSourceKind.NONE;
        }
        return part.soul(state) ? HeatSourceKind.SOUL_CAMPFIRE : HeatSourceKind.SUN_CAMPFIRE;
    }

    private static int lightLevel(BlockState state) {
        // 台上的灯常亮；火口点着才亮，两种火亮度不同。
        if (((PillFurnacePartBlock) state.getBlock()).model().lamps().contains(cell(state))) {
            return LAMP_LIGHT;
        }
        return switch (burning(state)) {
            case SUN_CAMPFIRE -> SUN_LIGHT;
            case SOUL_CAMPFIRE -> SOUL_LIGHT;
            default -> 0;
        };
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                          Player player, InteractionHand hand, BlockHitResult hit) {
        // 火口只认点火和灭火的东西，别的照样算点炉子：站得近时点到火口上也投得进药。
        InteractionResult kindled = kindle(stack, state, level, pos, player, hand);
        return kindled != null ? kindled : PillFurnaceModelBlock.use(level, core(state, pos), player, hand, stack);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        return PillFurnaceModelBlock.useEmptyHand(level, core(state, pos), player);
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        // 火由模型画，这里只添几点火星、偶尔噼啪一声；炉里炼没炼着都一样。
        HeatSourceKind heat = burning(state);
        if (heat == HeatSourceKind.NONE) {
            return;
        }
        flicker(level, pos, random, heat == HeatSourceKind.SOUL_CAMPFIRE);
    }
}
