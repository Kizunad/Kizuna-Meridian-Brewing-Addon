package dev.kizuna.meridian.brewing.fabric;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

/** 整座放下的丹炉的尺寸表：切格、转向、自查。 */
public class PillFurnaceModelTest {
    private static final String BASE = """
            {"tier": 2, "radius": 1, "door": [0, 0, -1], "sun_fires": [], "soul_fires": [], "smoke": [0, 16, 0],
             "lamps": [], "smoke_open": [0, 8, 0],
             "boxes": [%s]}""";

    @Test
    public void boxesAreCutAlongCellBorders() {
        // 宽 20 像素的方盒：正中一格占满，两边各伸出 2 像素，贴着正中那一侧。
        var model = read("{\"from\": [-10, 0, -24], \"to\": [10, 4, 8]}");
        assertEquals(6, model.shape().cells().size());
        var east = model.shape().at(new BlockPos(1, 0, 0), Direction.NORTH).bounds();
        assertEquals(0, east.minX, 1e-9);
        assertEquals(2 / 16.0, east.maxX, 1e-9);
        assertEquals(4 / 16.0, east.maxY, 1e-9);
        assertTrue(model.shape().at(new BlockPos(0, 1, 0), Direction.NORTH).isEmpty());
    }

    @Test
    public void cellsAndPointsTurnTheSameWay() {
        // 正面那一格转到哪边，像素点也要转到哪边。
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            BlockPos cell = PlacedShape.world(BlockPos.ZERO, new BlockPos(0, 2, -1), facing);
            assertEquals(BlockPos.ZERO.above(2).relative(facing), cell);
            Vec3 point = PlacedShape.world(BlockPos.ZERO, new Vec3(0, 40, -16), facing);
            assertEquals(cell, BlockPos.containing(point));
        }
    }

    @Test
    public void lopsidedOrMissingCellsAreRefused() {
        // 左右不对称、炉门悬空的尺寸表读不进来。
        assertThrows(IllegalStateException.class, () -> read("{\"from\": [-8, 0, -24], \"to\": [24, 4, 8]}"));
        assertThrows(IllegalStateException.class, () -> read("{\"from\": [-8, 0, -8], \"to\": [8, 4, 8]}"));
    }

    @Test
    public void theShippedTableFitsTheBlockState() {
        // 占位格的方块状态只记得下东西南北各两格、高六格。
        PillFurnaceModel model = PillFurnaceModel.SECOND_TIER;
        assertEquals(2, model.radius());
        assertTrue(model.shape().cells().keySet().stream().allMatch(cell -> cell.getY() <= 5));
        assertEquals(1, model.sunFires().size());
        assertEquals(1, model.soulFires().size());
    }

    @Test
    public void theGreatFurnaceLeavesRoomForChestsAndGolem() {
        // 三阶：九格见方、九格高，四口火都能换火种；箱位空着，傀儡站在炉门正前方的踏台上。
        PillFurnaceModel model = PillFurnaceModel.THIRD_TIER;
        assertEquals(4, model.radius());
        assertEquals(8, model.shape().cells().keySet().stream().mapToInt(BlockPos::getY).max().orElseThrow());
        assertEquals(4, model.fires().size());
        assertTrue(model.fires().stream().allMatch(cell -> model.mouth(cell) == PillFurnaceModel.Mouth.EITHER));
        var stand = model.stands().getFirst();
        var formed = model.formed(BlockPos.ZERO, Direction.NORTH);
        assertTrue(formed.keptByGolem());
        assertEquals(new BlockPos(2, 2, -2), formed.inputs().getFirst());
        assertEquals(new BlockPos(-2, 2, -2), formed.outputs().getFirst());
        assertEquals(0.5, formed.station().orElseThrow().at().x, 1e-9);
        // 踏台的格里真有踏台，顶面就是脚底的高度。
        double top = model.shape().at(model.shape().cellOf(stand), Direction.NORTH).max(Direction.Axis.Y);
        assertEquals(stand.y / 16, model.shape().cellOf(stand).getY() + top, 1e-9);
    }

    @Test
    public void theLidMeetsTheMotionCues() {
        lidMeetsTheCues(PillFurnaceLid.SECOND_TIER);
        lidMeetsTheCues(PillFurnaceLid.THIRD_TIER);
    }

    @Test
    public void theClayLidRestsOnTheShelf() {
        // 小泥炉的盖跟着手走：第 22 刻搁稳，搁着不浮；提着时离炉口最高；顶上压着方块时只提一点，不进那个方块。
        PillFurnaceLid lid = PillFurnaceLid.FIRST_TIER;
        var aside = lid.at(PillFurnaceLid.Clip.OPEN, 22);
        assertEquals(aside, lid.resting(PillFurnaceBlock.Lid.EAST, 0));
        assertEquals(aside, lid.resting(PillFurnaceBlock.Lid.EAST, 10));
        assertEquals(aside, lid.at(PillFurnaceLid.Clip.CLOSE, 0));
        assertEquals(PillFurnaceLid.Pose.SHUT, lid.at(PillFurnaceLid.Clip.CLOSE, 20));
        assertEquals(PillFurnaceLid.Pose.SHUT, lid.at(PillFurnaceLid.Clip.TAKE, 23));
        assertTrue(lid.resting(PillFurnaceBlock.Lid.AJAR, 0).y() > 4);
        assertTrue(lid.resting(PillFurnaceBlock.Lid.RAISED, 0).y() + 15.2 < 16.01);
    }

    private static void lidMeetsTheCues(PillFurnaceLid lid) {
        // 炼丹剪辑的事件刻上，盖要正好到位：第 17 刻移开，封炉第 20 刻盖上，取丹第 17 刻开着，出丹渣第 12 刻落回。
        var aside = lid.resting(PillFurnaceBlock.Lid.WEST, 0);
        assertEquals(aside, lid.at(PillFurnaceLid.Clip.OPEN, 17));
        assertEquals(aside, lid.at(PillFurnaceLid.Clip.CLOSE, 0));
        assertEquals(PillFurnaceLid.Pose.SHUT, lid.at(PillFurnaceLid.Clip.CLOSE, 20));
        assertEquals(aside, lid.at(PillFurnaceLid.Clip.TAKE, 17));
        assertEquals(PillFurnaceLid.Pose.SHUT, lid.at(PillFurnaceLid.Clip.FAIL, 12));
        assertEquals(lid.resting(PillFurnaceBlock.Lid.RAISED, 0), lid.at(PillFurnaceLid.Clip.TAKE, 10));
    }

    private static PillFurnaceModel read(String box) {
        return PillFurnaceModel.read(JsonParser.parseString(BASE.formatted(box)).getAsJsonObject());
    }
}
