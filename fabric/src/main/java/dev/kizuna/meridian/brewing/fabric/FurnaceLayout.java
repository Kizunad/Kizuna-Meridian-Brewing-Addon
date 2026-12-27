package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Cell;
import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Pattern;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;

/** 所有坐标相对底板中心。模板放置和检查使用原版相同的镜像、旋转顺序。 */
record FurnaceLayout(Pattern pattern, BlockPos anchor, Mirror mirror, Rotation rotation) {
    private static final List<Property<?>> GEOMETRY = List.of(BlockStateProperties.HORIZONTAL_FACING,
            BlockStateProperties.AXIS, BlockStateProperties.SLAB_TYPE, BlockStateProperties.HALF,
            BlockStateProperties.STAIRS_SHAPE, BlockStateProperties.CHEST_TYPE);

    record Fault(BlockPos pos, BlockState shown) {}
    enum Status { FORMED, BROKEN, UNLOADED }
    /**
     * @param faults 不符的格子一共多少
     * @param first 第一处不符，世界坐标
     * @param cells 不符的格子在结构模板里的坐标，最多 {@link #LISTED_FAULTS} 格
     */
    record Check(Status status, int faults, Fault first, List<BlockPos> cells) {}

    /** 一次检查最多列出这么多处不符，够在示范里标出来；再多说明摆的根本不是这座炉。 */
    static final int LISTED_FAULTS = 64;

    BlockPos world(Cell cell) {
        return world(cell.offset());
    }

    BlockPos world(BlockPos local) {
        return anchor.offset(StructureTemplate.transform(local, mirror, rotation, BlockPos.ZERO));
    }

    static BlockPos offset(Cell cell, Mirror mirror, Rotation rotation) {
        return StructureTemplate.transform(cell.offset(), mirror, rotation, BlockPos.ZERO);
    }

    Check check(ServerLevel level) {
        // 两个对角覆盖全部实体格和要求留空的格。缺区块时不读世界方块，也不宣布失效。
        if (!loaded(level)) {
            return new Check(Status.UNLOADED, 0, null, List.of());
        }
        if (placed()) {
            return checkPlaced(level);
        }
        int faults = 0;
        Fault first = null;
        List<BlockPos> listed = new ArrayList<>();
        for (Cell cell : pattern.cells()) {
            BlockPos pos = world(cell);
            BlockState actual = level.getBlockState(pos);
            BlockState expected = cell.shown().mirror(mirror).rotate(rotation);
            if (!matches(level, pos, actual, expected, cell)) {
                faults++;
                if (listed.size() < LISTED_FAULTS) {
                    listed.add(cell.offset().offset(pattern.anchor()));
                }
                if (first == null) {
                    BlockState shown = expected;
                    if (expected.isAir()) {
                        shown = Blocks.BARRIER.defaultBlockState();
                    }
                    first = new Fault(pos, shown);
                }
            }
        }
        if (first != null) {
            return new Check(Status.BROKEN, faults, first, List.copyOf(listed));
        }
        return new Check(Status.FORMED, 0, null, List.of());
    }

    /** 是不是整座放下的炉。 */
    boolean placed() {
        return pattern.kind() == FurnacePatterns.Kind.PLACED;
    }

    private Check checkPlaced(ServerLevel level) {
        // 整座放下的炉少一格就整座掉，不会缺着；只核主格和占位格，箱子放没放、锅里有没有东西都不影响认炉。
        BlockState state = level.getBlockState(anchor);
        if (state.getBlock() instanceof MedicineFurnaceBlock furnace && furnace.pattern() == pattern
                && PlacedShape.turn(state.getValue(PlacedFurnaceBlock.FACING)) == rotation
                && furnace.intact(level, anchor, state)) {
            return new Check(Status.FORMED, 0, null, List.of());
        }
        Cell core = pattern.cells().stream().filter(cell -> cell.offset().equals(BlockPos.ZERO)).findFirst()
                .orElseThrow();
        return new Check(Status.BROKEN, 1, new Fault(anchor, core.shown().rotate(rotation)), List.of(BlockPos.ZERO));
    }

    /** 锅的正中（方块底面高度）：铜傀儡朝这里站、往这里投。 */
    Vec3 middle() {
        return placed() ? PlacedShape.world(anchor, MedicineFurnaces.block(pattern.tier()).shape().origin(),
                rotation.rotate(Direction.NORTH)) : Vec3.atBottomCenterOf(anchor);
    }

    boolean loaded(ServerLevel level) {
        var bounds = pattern.bounds();
        BlockPos corner = anchor.offset(StructureTemplate.transform(bounds.min(), mirror, rotation, BlockPos.ZERO));
        BlockPos opposite = anchor.offset(StructureTemplate.transform(bounds.max(), mirror, rotation, BlockPos.ZERO));
        return level.hasChunksAt(BlockPos.min(corner, opposite), BlockPos.max(corner, opposite));
    }

    boolean nearFires(ServerLevel level) {
        // 一处缺损仍要能定位。先用少数火位筛掉附近同材质的普通建筑。
        int missing = 0;
        for (Cell fire : pattern.fires()) {
            BlockPos pos = world(fire);
            if (!level.hasChunkAt(pos) || !level.getBlockState(pos).is(fire.shown().getBlock())) {
                missing++;
            }
        }
        return missing <= 1;
    }

    static boolean sameMaterial(BlockState expected, BlockState actual) {
        if (expected.is(actual.getBlock())) {
            return true;
        }
        return base(expected.getBlock()) == base(actual.getBlock());
    }

    static Block base(Block material) {
        Block unwaxed = HoneycombItem.WAX_OFF_BY_BLOCK.get().getOrDefault(material, material);
        return WeatheringCopper.getFirst(unwaxed);
    }

    private static boolean matches(ServerLevel level, BlockPos pos, BlockState actual, BlockState expected, Cell cell) {
        return switch (cell.role()) {
            case LIQUID, FEED, CLEAR, VENT -> actual.isAir();
            case HEARTH -> !actual.is(BlockTags.CAMPFIRES);
            case INPUTS -> actual.is(BrewingTags.WOODEN_INPUT_CHESTS) && sameGeometry(actual, expected)
                    && level.getBlockEntity(pos) instanceof Container;
            case OUTPUTS -> actual.is(BlockTags.COPPER_CHESTS) && sameGeometry(actual, expected)
                    && level.getBlockEntity(pos) instanceof Container;
            default -> sameMaterial(expected, actual) && sameGeometry(actual, expected);
        };
    }

    private static boolean sameGeometry(BlockState actual, BlockState expected) {
        for (var property : GEOMETRY) {
            if (expected.hasProperty(property) && (!actual.hasProperty(property)
                    || !actual.getValue(property).equals(expected.getValue(property)))) {
                return false;
            }
        }
        return true;
    }
}
