package dev.kizuna.meridian.brewing.fabric;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/**
 * 整座放下的丹炉有多大、哪里是炉门和火口：读 {@code pill_model/*.json}，按部位给的方盒切到一格一格里。
 *
 * <p>坐标和模型一致：原点是主格底面中心，单位像素，正面朝北（-Z）；格子坐标以主格为 (0, 0, 0)。
 * 换模型只改 json，但已经发出去的版本不能挪主格，不然存档里的炉会散。</p>
 *
 * @param radius 占地从主格往四边各伸几格
 * @param shape 占住哪些格、每格什么形状
 * @param door 炉门那一格：投药、取丹都对着它
 * @param sunFires 固定烧阳火的火口
 * @param soulFires 固定烧阴火的火口
 * @param fires 能换火种的火口，刚放下时都是阳火；和前两种不会同时有
 * @param flames 每口火的火苗画在哪（像素），次序是阳火、阴火、能换的
 * @param inputs 药箱的位置，要玩家自己放箱子；只有三阶有
 * @param outputs 丹盒的位置，同上
 * @param stands 铜傀儡守炉时站的点（像素）；只有三阶有
 * @param lamps 台上的灯，一直亮着
 * @param smoke 盖着时出烟的地方（像素）
 * @param smokeOpen 盖移开后改从炉口出烟的地方（像素）
 */
record PillFurnaceModel(int tier, int radius, PlacedShape shape, BlockPos door, List<BlockPos> sunFires,
                        List<BlockPos> soulFires, List<BlockPos> fires, List<Vec3> flames, List<BlockPos> inputs,
                        List<BlockPos> outputs, List<Vec3> stands, List<BlockPos> lamps, Vec3 smoke,
                        Vec3 smokeOpen) {
    static final PillFurnaceModel SECOND_TIER = load("pill-v2-lv2");
    static final PillFurnaceModel THIRD_TIER = load("pill-v2-lv3");

    /** 一格是哪种火口；{@code EITHER} 能换火种。 */
    enum Mouth { NONE, SUN, SOUL, EITHER }

    private static PillFurnaceModel load(String name) {
        return read(PlacedShape.load("/meridian_brewing/pill_model/" + name + ".json"));
    }

    /** 读一份尺寸表，并核对它自己说得通；说不通就报出是哪一条。 */
    static PillFurnaceModel read(JsonObject json) {
        var model = new PillFurnaceModel(json.get("tier").getAsInt(), json.get("radius").getAsInt(),
                PlacedShape.read(json, List.of()), PlacedShape.cell(json.getAsJsonArray("door")),
                PlacedShape.cells(json, "sun_fires"), PlacedShape.cells(json, "soul_fires"),
                PlacedShape.cells(json, "fires"), PlacedShape.points(json, "flames"),
                PlacedShape.cells(json, "inputs"), PlacedShape.cells(json, "outputs"),
                PlacedShape.points(json, "stands"), PlacedShape.cells(json, "lamps"),
                PlacedShape.point(json, "smoke"),
                PlacedShape.point(json, "smoke_open"));
        model.check();
        return model;
    }

    private void check() {
        // 主格、炉门、火口都得是有实体的格，不然点不着也拆不掉；左右要对称，镜像摆放时才不缺格。
        List<BlockPos> mouths = mouths();
        if (flames.size() != mouths.size()) {
            throw new IllegalStateException("丹炉尺寸表里火苗和火口对不上数");
        }
        for (int i = 0; i < flames.size(); i++) {
            if (!shape.cellOf(flames.get(i)).equals(mouths.get(i))) {
                throw new IllegalStateException("火苗没画在自己的火口里：" + mouths.get(i).toShortString());
            }
        }
        for (List<BlockPos> boxes : List.of(inputs, outputs)) {
            for (BlockPos box : boxes) {
                // 箱子是玩家另外放的，这一格和箱盖要掀开的上面一格都得空着。
                if (shape.cells().containsKey(box) || shape.cells().containsKey(box.above())) {
                    throw new IllegalStateException("箱位被炉身占住了：" + box.toShortString());
                }
            }
        }
        List<BlockPos> needed = new ArrayList<>(mouths);
        needed.addAll(lamps);
        needed.add(door);
        needed.add(BlockPos.ZERO);
        for (BlockPos cell : needed) {
            if (!shape.cells().containsKey(cell)) {
                throw new IllegalStateException("丹炉尺寸表里这一格没有实体：" + cell.toShortString());
            }
        }
        for (BlockPos cell : shape.cells().keySet()) {
            if (Math.abs(cell.getX()) > radius || Math.abs(cell.getZ()) > radius || cell.getY() < 0) {
                throw new IllegalStateException("丹炉尺寸表里这一格超出占地：" + cell.toShortString());
            }
            if (!shape.cells().containsKey(new BlockPos(-cell.getX(), cell.getY(), cell.getZ()))) {
                throw new IllegalStateException("丹炉尺寸表左右不对称：" + cell.toShortString());
            }
        }
    }

    /** 所有火口，次序和 {@link #flames} 一样。 */
    List<BlockPos> mouths() {
        List<BlockPos> mouths = new ArrayList<>(sunFires);
        mouths.addAll(soulFires);
        mouths.addAll(fires);
        return List.copyOf(mouths);
    }

    Mouth mouth(BlockPos cell) {
        // 同一格只会是一种火口。
        if (fires.contains(cell)) {
            return Mouth.EITHER;
        }
        if (sunFires.contains(cell)) {
            return Mouth.SUN;
        }
        return soulFires.contains(cell) ? Mouth.SOUL : Mouth.NONE;
    }

    /** 放在 {@code core}、正面朝 {@code facing} 的一座炉，给炼丹规则用；不看世界里的方块。 */
    PillFurnaceForm.Formed formed(BlockPos core, Direction facing) {
        BlockPos top = BlockPos.containing(PlacedShape.world(core, smoke, facing));
        var station = stands.stream().findFirst().map(stand -> new PillFurnaceForm.Station(
                PlacedShape.world(core, shape.cellOf(stand), facing), shape.spot(core, stand, facing)));
        return new PillFurnaceForm.Formed(tier, core.immutable(), facing, world(core, mouths(), facing),
                world(core, inputs, facing), world(core, outputs, facing), List.of(), List.of(top), station);
    }

    private static List<BlockPos> world(BlockPos core, List<BlockPos> cells, Direction facing) {
        return cells.stream().map(cell -> PlacedShape.world(core, cell, facing)).toList();
    }

    /** 方块状态对应的尺寸表；不是整座放下的丹炉就没有。 */
    static Optional<PillFurnaceModel> of(Block block) {
        return block instanceof PillFurnaceModelBlock placed ? Optional.of(placed.model()) : Optional.empty();
    }
}
