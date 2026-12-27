package dev.kizuna.meridian.brewing.fabric;

import com.google.gson.JsonObject;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.phys.Vec3;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/** 三座药炉的尺寸表：占地、火口数、汤面和镜像。 */
public final class MedicineFurnaceModelTest {
    private static final List<MedicineFurnaceModel> ALL = List.of(MedicineFurnaceModel.FIRST_TIER,
            MedicineFurnaceModel.SECOND_TIER, MedicineFurnaceModel.THIRD_TIER);

    @Test
    public void theSizesAreTheAgreedOnes() {
        // 一阶 2×2 高 2，二阶 3×3 高 2，三阶 5×5 高 3；火口照旧炉是二、四、四。
        List<Integer> width = List.of(2, 3, 5);
        List<Integer> height = List.of(2, 2, 3);
        List<Integer> mouths = List.of(2, 4, 4);
        for (int i = 0; i < ALL.size(); i++) {
            var cells = ALL.get(i).shape().cells().keySet();
            for (var axis : List.of(Direction.Axis.X, Direction.Axis.Z)) {
                assertEquals(width.get(i).intValue(),
                        cells.stream().mapToInt(cell -> cell.get(axis)).distinct().count());
            }
            assertEquals(height.get(i) - 1, cells.stream().mapToInt(BlockPos::getY).max().orElseThrow());
            assertEquals(mouths.get(i).intValue(), ALL.get(i).fires().size());
        }
    }

    @Test
    public void theSoupCanBeClickedButNotStoodOn() {
        // 汤面那一格：脚能踩到的只有锅底，准星点得到满锅的汤面。
        for (MedicineFurnaceModel model : ALL) {
            BlockPos cell = model.shape().cellOf(model.soup().at().subtract(0, 1.0e-6, 0));
            double surface = model.soup().at().y / 16;
            double stood = model.shape().at(cell, Direction.EAST).isEmpty() ? 0
                    : model.shape().at(cell, Direction.EAST).max(Direction.Axis.Y, 0.5, 0.5);
            assertTrue(model.id() + " 汤里能站人：" + stood, cell.getY() + stood < surface);
            double seen = model.shape().outline(cell, Direction.EAST).max(Direction.Axis.Y, 0.5, 0.5);
            assertEquals(surface, cell.getY() + seen, 1e-6);
        }
    }

    @Test
    public void theGolemStandsBesideTheRim() {
        // 三阶后面两角的踏台：脚下有实体，两个点左右对称；一、二阶不要傀儡。
        assertTrue(ALL.get(0).stands().isEmpty() && ALL.get(1).stands().isEmpty());
        assertEquals(2, ALL.get(2).standing().size());
        for (Vec3 stand : ALL.get(2).stands()) {
            assertTrue(ALL.get(2).stands().contains(new Vec3(-stand.x, stand.y, stand.z)));
        }
    }

    @Test
    public void mirroringLandsOnTheSameCells() {
        // 镜像以后占的格子仍是某个朝向的同一座炉，一格不多一格不少。
        for (MedicineFurnaceModel model : ALL) {
            var cells = model.shape().cells().keySet();
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                for (Mirror mirror : Mirror.values()) {
                    Direction turned = model.shape().mirrored(mirror, facing);
                    long landed = cells.stream().map(cell -> PlacedShape.mirrored(cell, mirror, facing, turned))
                            .filter(cells::contains).distinct().count();
                    assertEquals(cells.size(), landed);
                }
            }
        }
    }

    @Test
    public void aTableThatContradictsItselfIsRefused() {
        // 火口写到没占住的格、锅沿和火口写成同一格，都读不进来。
        JsonObject outside = PlacedShape.load("/meridian_brewing/furnace_model/medicine_furnace_lv1.json");
        outside.getAsJsonArray("fires").get(0).getAsJsonArray().set(1, new com.google.gson.JsonPrimitive(9));
        assertThrows(IllegalStateException.class, () -> MedicineFurnaceModel.read(outside));
        JsonObject twice = PlacedShape.load("/meridian_brewing/furnace_model/medicine_furnace_lv1.json");
        twice.add("rim", twice.getAsJsonArray("fires").deepCopy());
        assertThrows(IllegalStateException.class, () -> MedicineFurnaceModel.read(twice));
    }
}
