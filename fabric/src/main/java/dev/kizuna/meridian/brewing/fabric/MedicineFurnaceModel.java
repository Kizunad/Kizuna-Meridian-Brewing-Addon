package dev.kizuna.meridian.brewing.fabric;

import com.google.gson.JsonObject;
import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Cell;
import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Pattern;
import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Role;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 整座放下的药炉有多大、哪几格是锅沿、火口和锅膛：读 {@code furnace_model/*.json}。
 *
 * <p>读出来的格子按用处编成一张 {@link Pattern}，和用方块搭的药炉同一种格式，所以添水、投料、火候、炉窗、存档、
 * 铜傀儡都走同一段代码，不分炉子是搭的还是放的。换模型只改 json；发出去以后不能挪主格，不然存档里的炉会散。</p>
 *
 * @param id 炉型标识，和方块、物品同名，存档里认它
 * @param front 正面那一排的中间：摆的时候落在点中的那一格
 * @param fires 火口，点着几处就是几处营火
 * @param rim 锅沿：添水、投料、舀药都点它
 * @param liquid 锅膛里占着但不挡路的格，扔进来的东西落在这里
 * @param feed 锅口上方的空格，扔到锅沿上的东西落在这里
 * @param inputs 木箱的位置；玩家自己放，没放也不算缺格
 * @param outputs 铜箱的位置
 * @param flames 每口火的火苗画在哪（像素，从模型原点算），和 {@code fires} 一一对应
 * @param stands 铜傀儡照料时站的点（像素，从模型原点算）；只有三阶有
 */
record MedicineFurnaceModel(Identifier id, int tier, PlacedShape shape, BlockPos front, List<BlockPos> fires,
                            List<BlockPos> rim, List<BlockPos> liquid, List<BlockPos> feed, List<BlockPos> inputs,
                            List<BlockPos> outputs, List<Vec3> flames, List<Vec3> stands, Soup soup) {
    static final MedicineFurnaceModel FIRST_TIER = load("medicine_furnace_lv1");
    static final MedicineFurnaceModel SECOND_TIER = load("medicine_furnace_lv2");
    static final MedicineFurnaceModel THIRD_TIER = load("medicine_furnace_lv3");
    private static final int VERSION = 1;

    /**
     * 汤（像素）。
     *
     * @param at 满锅时汤面正中，从模型原点算
     * @param drop 水快没了时汤面比满锅低多少
     * @param steam 热气从正中多大一圈里冒
     */
    record Soup(Vec3 at, double drop, double steam) {
        static Soup read(JsonObject json) {
            return new Soup(PlacedShape.point(json, "at"), json.get("drop").getAsDouble(),
                    json.get("steam").getAsDouble());
        }
    }

    private static MedicineFurnaceModel load(String name) {
        return read(PlacedShape.load("/meridian_brewing/furnace_model/" + name + ".json"));
    }

    /** 读一份尺寸表，并核对它自己说得通；说不通就报出是哪一条。 */
    static MedicineFurnaceModel read(JsonObject json) {
        List<BlockPos> liquid = PlacedShape.cells(json, "liquid");
        var model = new MedicineFurnaceModel(Identifier.parse(json.get("id").getAsString()),
                json.get("tier").getAsInt(), PlacedShape.read(json, liquid),
                PlacedShape.cell(json.getAsJsonArray("front")), PlacedShape.cells(json, "fires"),
                PlacedShape.cells(json, "rim"), liquid, PlacedShape.cells(json, "feed"),
                PlacedShape.cells(json, "inputs"), PlacedShape.cells(json, "outputs"),
                PlacedShape.points(json, "flames"), PlacedShape.points(json, "stands"),
                Soup.read(json.getAsJsonObject("soup")));
        model.check();
        return model;
    }

    private void check() {
        // 点得到的格都得占着，要留空的格都不能占；一格只有一种用处，不然点下去不知道算什么。
        Set<BlockPos> used = new LinkedHashSet<>();
        List<BlockPos> solid = new ArrayList<>(fires);
        solid.addAll(rim);
        solid.addAll(liquid);
        for (BlockPos cell : solid) {
            require(shape.cells().containsKey(cell), "这一格没有占住", cell);
            require(used.add(cell), "这一格写了两种用处", cell);
        }
        List<BlockPos> open = new ArrayList<>(feed);
        open.addAll(inputs);
        open.addAll(outputs);
        for (BlockPos cell : open) {
            require(!shape.cells().containsKey(cell), "要留空的格被炉身占了", cell);
            require(used.add(cell), "这一格写了两种用处", cell);
        }
        int hearth = fires.getFirst().getY();
        require(fires.stream().allMatch(cell -> cell.getY() == hearth), "火口不在同一层", fires.getFirst());
        require(rim.stream().allMatch(cell -> cell.getY() > hearth), "锅沿不高过火口", rim.getFirst());
        require(flames.size() == fires.size(), "火苗和火口对不上数", fires.getFirst());
        for (int i = 0; i < flames.size(); i++) {
            require(shape.cellOf(flames.get(i)).equals(fires.get(i)), "火苗没画在自己的火口里", fires.get(i));
        }
        for (BlockPos stand : standing()) {
            require(shape.cells().containsKey(stand), "傀儡站的地方没有踏台", stand);
        }
        // 主格要点得到、算炉底，煤才投得进去；它自己不带燃没燃，所以不能是火口。
        require(!solid.contains(BlockPos.ZERO), "主格不能当火口、锅沿或锅膛", BlockPos.ZERO);
    }

    /** 傀儡站的点各落在哪一格。 */
    List<BlockPos> standing() {
        return stands.stream().map(shape::cellOf).toList();
    }

    private void require(boolean holds, String problem, BlockPos cell) {
        if (!holds) {
            throw new IllegalStateException("药炉尺寸表 " + id + "：" + problem + "（" + cell.toShortString() + "）");
        }
    }

    /** 编成和旧炉同一种格式的格子表；{@code core}、{@code part} 是这种炉的两种方块。 */
    Pattern pattern(BlockState core, PlacedFurnacePart part) {
        List<Cell> cells = new ArrayList<>();
        for (BlockPos cell : shape.cells().keySet()) {
            BlockState shown = cell.equals(BlockPos.ZERO) ? core : part.at(cell, Direction.NORTH);
            cells.add(new Cell(cell, role(cell), shown));
        }
        feed.forEach(cell -> cells.add(new Cell(cell, Role.FEED, Blocks.AIR.defaultBlockState())));
        inputs.forEach(cell -> cells.add(new Cell(cell, Role.INPUTS, Blocks.CHEST.defaultBlockState())));
        outputs.forEach(cell -> cells.add(new Cell(cell, Role.OUTPUTS,
                Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState())));
        BlockPos min = cells.stream().map(Cell::offset).reduce(BlockPos.ZERO, BlockPos::min);
        BlockPos max = cells.stream().map(Cell::offset).reduce(BlockPos.ZERO, BlockPos::max);
        var mouths = cells.stream().filter(cell -> cell.role() == Role.FIRES).toList();
        return new Pattern(id, VERSION, tier, BlockPos.ZERO, List.copyOf(cells), mouths,
                new FurnacePatterns.Bounds(min, max), Map.of(), FurnacePatterns.Kind.PLACED);
    }

    private Role role(BlockPos cell) {
        // 没点名的都是炉身。
        if (fires.contains(cell)) {
            return Role.FIRES;
        }
        if (rim.contains(cell)) {
            return Role.RIM;
        }
        return liquid.contains(cell) ? Role.LIQUID : Role.BODY;
    }
}
