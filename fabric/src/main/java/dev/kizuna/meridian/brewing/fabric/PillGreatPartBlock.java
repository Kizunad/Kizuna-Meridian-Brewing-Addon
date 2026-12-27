package dev.kizuna.meridian.brewing.fabric;

/** 整座放下的三阶丹炉里主格和火口以外的一格：九格见方、九格高，只挡路、转交右键，四角的灯常亮。 */
final class PillGreatPartBlock extends PillFurnacePartBlock {
    private static final Grid FAR = Grid.of(4, 8);

    PillGreatPartBlock(Properties properties) {
        super(PillFurnaceModel.THIRD_TIER, properties);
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
    Grid grid() {
        return FAR;
    }

    @Override
    boolean kindles() {
        return false;
    }
}
