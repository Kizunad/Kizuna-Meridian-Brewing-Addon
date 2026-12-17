package dev.kizuna.meridian.brewing.fabric;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kizuna.meridian.brewing.server.FireKind;
import dev.kizuna.meridian.brewing.server.HeatSourceKind;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 三阶丹炉的认炉规则：按角色格 {@code pill-v1-lv3-auto} 只认功能格——炉心、火位（点着的营火）、药箱、丹盒、
 * 空腔和傀儡那一列净空、出气孔、炉膛格不许有火，再加傀儡爬的那面墙是实面、脚下站得住。
 * 炉身、炉盖用什么方块都不比对（Agent 搭的样子、玩家换外墙材质都认）。四个朝向、左右镜像都认。
 */
final class PillFurnaceForm {
    static final String RULE = "pill-v1-lv3-auto";
    static final int TIER = 3;
    private static final Rule LV3 = Rule.load(RULE);

    private PillFurnaceForm() {
    }

    /** 认出来的一座三阶炉，坐标都是世界坐标。 */
    record Formed(BlockPos core, Direction front, List<BlockPos> fires, List<BlockPos> inputs, List<BlockPos> outputs,
                  List<BlockPos> column) {
        /** 傀儡挂墙的那一格（炉心正前方、低半格的那一层）。 */
        BlockPos hangCell() {
            return core.relative(front).below();
        }

        /**
         * 傀儡贴墙挂住时脚底中心：炉心正前方那一列的中线上，比炉心低半格（剪辑里身子会抬半格，手正对炉心），
         * 身体贴着炉心下面那格墙面。{@code radius} 是傀儡碰撞箱半宽。
         */
        Vec3 hangPoint(double radius) {
            Vec3 face = Vec3.atCenterOf(core).relative(front, 0.5);
            return new Vec3(face.x, core.getY() - 0.5, face.z).add(Vec3.atLowerCornerOf(front.getUnitVec3i())
                    .scale(radius));
        }

        /** 傀儡离开炉子走回地面后站的格：那一列最底下一格。 */
        BlockPos foot() {
            return column.stream().min(Comparator.comparingInt(BlockPos::getY)).orElseThrow();
        }

        /** 火位上点着的营火给的火：全是营火给阳火，全是魂火给阴火，混着的不认。 */
        HeatSourceKind heat(Level level) {
            HeatSourceKind kind = HeatSourceKind.NONE;
            for (BlockPos pos : fires) {
                BlockState state = level.getBlockState(pos);
                if (!CampfireBlock.isLitCampfire(state)) {
                    continue;
                }
                HeatSourceKind each = state.is(Blocks.SOUL_CAMPFIRE) ? HeatSourceKind.SOUL_CAMPFIRE
                        : HeatSourceKind.SUN_CAMPFIRE;
                if (kind != HeatSourceKind.NONE && kind != each) {
                    return HeatSourceKind.NONE;
                }
                kind = each;
            }
            return kind;
        }

        FireKind fireKind(Level level) {
            return heat(level).fireKind();
        }
    }

    /** 从炉心认三阶炉；认不出返回空。 */
    static Optional<Formed> match(Level level, BlockPos core) {
        for (int turns = 0; turns < 4; turns++) {
            for (boolean mirror : new boolean[] {false, true}) {
                Optional<Formed> formed = LV3.match(level, core, turns, mirror);
                if (formed.isPresent()) {
                    return formed;
                }
            }
        }
        return Optional.empty();
    }

    /** 认不出时第一处不对的格和原因（GameTest 和炉窗提示用）；按炉正面朝 {@code front}、不镜像比对。 */
    static String firstProblem(Level level, BlockPos core, Direction front) {
        int turns = 0;
        for (Direction side = Direction.SOUTH; side != front; side = side.getClockWise()) {
            turns++;
        }
        return LV3.problem(level, core, turns, false);
    }

    /**
     * 测试夹具用：角色格里每一格相对炉心的位置和角色名（body、fires、inputs、outputs、clear、hearth、lid、vent），
     * 按转几次、镜不镜像摆好。只给 GameTest 和实拍临时摆方块，不生成任何结构文件。
     */
    static java.util.Map<BlockPos, String> fixture(int turns, boolean mirror) {
        java.util.Map<BlockPos, String> cells = new java.util.LinkedHashMap<>();
        LV3.roles().forEach((cell, role) -> cells.put(LV3.at(BlockPos.ZERO, cell, turns, mirror), role));
        return cells;
    }

    private record Cell(int x, int y, int z) {
    }

    private record Rule(Cell anchor, List<Cell> fires, List<Cell> inputs, List<Cell> outputs, List<Cell> clear,
                        List<Cell> vents, List<Cell> hearth, List<Cell> column, List<Cell> climb, Cell floor,
                        java.util.Map<Cell, String> roles) {
        private static final List<String> ROLE_NAMES = List.of("body", "fires", "inputs", "outputs", "clear",
                "hearth", "lid", "vent");

        static Rule load(String name) {
            String path = "/meridian_brewing/pill_form/" + name + ".json";
            try (InputStream input = PillFurnaceForm.class.getResourceAsStream(path)) {
                if (input == null) {
                    throw new IllegalStateException("缺认炉规则 " + path);
                }
                JsonObject json = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8))
                        .getAsJsonObject();
                JsonArray a = json.getAsJsonArray("anchor");
                Cell anchor = new Cell(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
                List<Cell> clear = cells(json, "clear");
                List<Cell> body = cells(json, "body");
                // 傀儡那一列：炉心正前方（南一格）的净空格；它背后的炉身格就是爬的墙面，列底下那格是落脚处。
                List<Cell> column = clear.stream()
                        .filter(c -> c.x() == anchor.x() && c.z() == anchor.z() + 1).toList();
                if (column.isEmpty()) {
                    throw new IllegalStateException(name + " 没给傀儡留那一列净空");
                }
                List<Cell> climb = column.stream().map(c -> new Cell(c.x(), c.y(), anchor.z()))
                        .filter(c -> !c.equals(anchor) && body.contains(c)).toList();
                int bottom = column.stream().mapToInt(Cell::y).min().orElseThrow();
                Cell floor = new Cell(anchor.x(), bottom - 1, anchor.z() + 1);
                java.util.Map<Cell, String> roles = new java.util.LinkedHashMap<>();
                for (String role : ROLE_NAMES) {
                    cells(json, role).forEach(cell -> roles.put(cell, role));
                }
                return new Rule(anchor, cells(json, "fires"), cells(json, "inputs"), cells(json, "outputs"), clear,
                        cells(json, "vent"), cells(json, "hearth"), column, climb, floor, java.util.Map.copyOf(roles));
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }

        private static List<Cell> cells(JsonObject json, String role) {
            List<Cell> cells = new ArrayList<>();
            if (!json.has(role)) {
                return cells;
            }
            for (var element : json.getAsJsonArray(role)) {
                JsonArray row = element.getAsJsonArray();
                int y = row.get(0).getAsInt();
                int z = row.get(1).getAsInt();
                for (int x = row.get(2).getAsInt(); x <= row.get(3).getAsInt(); x++) {
                    cells.add(new Cell(x, y, z));
                }
            }
            return List.copyOf(cells);
        }

        Optional<Formed> match(Level level, BlockPos core, int turns, boolean mirror) {
            if (problem(level, core, turns, mirror) != null) {
                return Optional.empty();
            }
            Direction front = rotate(Direction.SOUTH, turns);
            return Optional.of(new Formed(core.immutable(), front, world(core, fires, turns, mirror),
                    world(core, inputs, turns, mirror), world(core, outputs, turns, mirror),
                    world(core, column, turns, mirror)));
        }

        /** 第一处不对的格；都对返回 null。 */
        String problem(Level level, BlockPos core, int turns, boolean mirror) {
            if (!(level.getBlockEntity(core) instanceof PillFurnaceBlockEntity)) {
                return "炉心不是丹炉 " + core;
            }
            Direction front = rotate(Direction.SOUTH, turns);
            for (Cell cell : fires) {
                BlockPos pos = at(core, cell, turns, mirror);
                BlockState state = level.getBlockState(pos);
                if (!state.is(Blocks.CAMPFIRE) && !state.is(Blocks.SOUL_CAMPFIRE)) {
                    return "火位不是营火 " + pos;
                }
            }
            for (Cell cell : inputs) {
                BlockPos pos = at(core, cell, turns, mirror);
                if (!(level.getBlockEntity(pos) instanceof Container)) {
                    return "药箱位不是箱子 " + pos;
                }
            }
            for (Cell cell : outputs) {
                BlockPos pos = at(core, cell, turns, mirror);
                if (!(level.getBlockEntity(pos) instanceof Container)) {
                    return "丹盒位不是箱子 " + pos;
                }
            }
            for (Cell cell : clear) {
                BlockPos pos = at(core, cell, turns, mirror);
                if (!level.getBlockState(pos).isAir()) {
                    return "该空的格不空 " + pos;
                }
            }
            for (Cell cell : vents) {
                BlockPos pos = at(core, cell, turns, mirror);
                if (!level.getBlockState(pos).isAir()) {
                    return "出气孔堵了 " + pos;
                }
            }
            for (Cell cell : hearth) {
                BlockPos pos = at(core, cell, turns, mirror);
                BlockState state = level.getBlockState(pos);
                if (state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.FIRE)
                        || state.is(Blocks.SOUL_FIRE)) {
                    return "炉膛格多塞了火 " + pos;
                }
            }
            for (Cell cell : climb) {
                BlockPos pos = at(core, cell, turns, mirror);
                if (!level.getBlockState(pos).isFaceSturdy(level, pos, front)) {
                    return "傀儡爬的墙面不实 " + pos;
                }
            }
            BlockPos floor = at(core, this.floor, turns, mirror);
            if (!level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) {
                return "傀儡落脚的地面站不住 " + floor;
            }
            return null;
        }

        private List<BlockPos> world(BlockPos core, List<Cell> cells, int turns, boolean mirror) {
            return cells.stream().map(cell -> at(core, cell, turns, mirror)).toList();
        }

        private BlockPos at(BlockPos core, Cell cell, int turns, boolean mirror) {
            int dx = cell.x() - anchor.x();
            int dz = cell.z() - anchor.z();
            if (mirror) {
                dx = -dx;
            }
            for (int turn = 0; turn < turns; turn++) {
                int x = -dz;
                dz = dx;
                dx = x;
            }
            return core.offset(dx, cell.y() - anchor.y(), dz);
        }

        private static Direction rotate(Direction side, int turns) {
            Direction result = side;
            for (int turn = 0; turn < turns; turn++) {
                result = result.getClockWise();
            }
            return result;
        }
    }
}
