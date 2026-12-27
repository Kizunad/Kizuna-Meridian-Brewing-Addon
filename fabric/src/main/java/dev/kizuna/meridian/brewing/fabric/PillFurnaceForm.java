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
 * 二、三阶丹炉的认炉规则：按角色格 {@code pill-v1-lv2}、{@code pill-v1-lv3-auto} 只认功能格——炉心、火位（营火）、
 * 空腔、出气孔、炉膛格不许多塞火；三阶另认药箱、丹盒、傀儡那一列净空、傀儡爬的那面墙是实面、脚下站得住。
 * 炉身、炉盖用什么方块都不比对（搭好的样子、玩家换外墙材质都认）。四个朝向、左右镜像都认。
 *
 * <p>二阶是人手炼：没有药箱丹盒，不招铜傀儡；两口火可以一口营火、一口魂火，丹方要哪种火就用哪一口。</p>
 */
final class PillFurnaceForm {
    static final int FIRST_TIER = 1;
    static final int SECOND_TIER = 2;
    static final int THIRD_TIER = 3;
    private static final Rule LV2 = Rule.load("pill-v1-lv2");
    private static final Rule LV3 = Rule.load("pill-v1-lv3-auto");

    private PillFurnaceForm() {
    }

    /**
     * 整座放下的三阶炉上，傀儡走上台阶站着守炉的地方。
     *
     * @param cell 先走到这一格
     * @param at 再挪到这一点，脚底中心
     */
    record Station(BlockPos cell, Vec3 at) {
    }

    /**
     * 认出来的一座二阶或三阶炉，坐标都是世界坐标；二阶的药箱、丹盒和傀儡那一列都是空的。
     * 搭的三阶炉傀儡挂在 {@code column} 那一列的墙上，整座放下的站在 {@code station}。
     */
    record Formed(int tier, BlockPos core, Direction front, List<BlockPos> fires, List<BlockPos> inputs,
                  List<BlockPos> outputs, List<BlockPos> column, List<BlockPos> vents, Optional<Station> station) {
        /** 这座炉由铜傀儡守（只有三阶）。 */
        boolean keptByGolem() {
            return tier == THIRD_TIER;
        }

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

        /**
         * 火位上点着的营火给 {@code wanted} 这种火的丹方供什么热。二阶两口火各烧各的，有一口对得上就算；
         * 三阶四口火要一样：全是营火给阳火，全是魂火给阴火，混着的不认。
         */
        HeatSourceKind heat(Level level, FireKind wanted) {
            if (tier == SECOND_TIER) {
                HeatSourceKind right = wanted == FireKind.SOUL_FIRE ? HeatSourceKind.SOUL_CAMPFIRE
                        : HeatSourceKind.SUN_CAMPFIRE;
                boolean burning = fires.stream().map(level::getBlockState).anyMatch(state -> burning(state) == right);
                return burning ? right : HeatSourceKind.NONE;
            }
            HeatSourceKind kind = HeatSourceKind.NONE;
            for (BlockPos pos : fires) {
                HeatSourceKind each = burning(level.getBlockState(pos));
                if (each == HeatSourceKind.NONE) {
                    continue;
                }
                if (kind != HeatSourceKind.NONE && kind != each) {
                    return HeatSourceKind.NONE;
                }
                kind = each;
            }
            return kind;
        }
    }

    /** 一口火位上现在是什么火：搭的炉是点着的营火、魂火营火，整座放下的炉是点着的火口。 */
    private static HeatSourceKind burning(BlockState state) {
        if (state.getBlock() instanceof PillFurnacePartBlock) {
            return PillFurnacePartBlock.burning(state);
        }
        if (!CampfireBlock.isLitCampfire(state)) {
            return HeatSourceKind.NONE;
        }
        return state.is(Blocks.SOUL_CAMPFIRE) ? HeatSourceKind.SOUL_CAMPFIRE
                : state.is(Blocks.CAMPFIRE) ? HeatSourceKind.SUN_CAMPFIRE : HeatSourceKind.NONE;
    }

    /** 从炉心认二、三阶炉；认不出返回空。两套角色格的火位高低不同，同一座炉不会两阶都对得上。 */
    static Optional<Formed> match(Level level, BlockPos core) {
        for (Rule rule : List.of(LV3, LV2)) {
            for (int turns = 0; turns < 4; turns++) {
                for (boolean mirror : new boolean[] {false, true}) {
                    Optional<Formed> formed = rule.match(level, core, turns, mirror);
                    if (formed.isPresent()) {
                        return formed;
                    }
                }
            }
        }
        return Optional.empty();
    }

    /** 认不出时第一处不对的格和原因（GameTest 和实拍报错用）；按炉正面朝 {@code front}、不镜像比对。 */
    static String firstProblem(int tier, Level level, BlockPos core, Direction front) {
        int turns = 0;
        for (Direction side = Direction.SOUTH; side != front; side = side.getClockWise()) {
            turns++;
        }
        return rule(tier).problem(level, core, turns, false);
    }

    /**
     * 测试夹具用：角色格里每一格相对炉心的位置和角色名（body、fires、inputs、outputs、clear、hearth、lid、vent），
     * 按转几次、镜不镜像摆好。只给 GameTest 和实拍临时摆方块，不生成任何结构文件。
     */
    static java.util.Map<BlockPos, String> fixture(int tier, int turns, boolean mirror) {
        Rule rule = rule(tier);
        java.util.Map<BlockPos, String> cells = new java.util.LinkedHashMap<>();
        rule.roles().forEach((cell, role) -> cells.put(rule.at(BlockPos.ZERO, cell, turns, mirror), role));
        return cells;
    }

    private static Rule rule(int tier) {
        // 一阶是炉心直接坐在火上，没有角色格。
        return switch (tier) {
            case SECOND_TIER -> LV2;
            case THIRD_TIER -> LV3;
            default -> throw new IllegalArgumentException("没有 " + tier + " 阶丹炉的角色格");
        };
    }

    private record Cell(int x, int y, int z) {
    }

    /** 一套角色格；没有傀儡那一列的炉（二阶）{@code column}、{@code climb} 是空的，{@code floor} 为 null。 */
    private record Rule(int tier, Cell anchor, List<Cell> fires, List<Cell> inputs, List<Cell> outputs,
                        List<Cell> clear, List<Cell> vents, List<Cell> hearth, List<Cell> column,
                        List<Cell> climb, Cell floor, java.util.Map<Cell, String> roles) {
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
                int tier = json.get("tier").getAsInt();
                if (column.isEmpty() && tier == THIRD_TIER) {
                    throw new IllegalStateException(name + " 没给傀儡留那一列净空");
                }
                List<Cell> climb = column.stream().map(c -> new Cell(c.x(), c.y(), anchor.z()))
                        .filter(c -> !c.equals(anchor) && body.contains(c)).toList();
                Cell floor = column.stream().min(Comparator.comparingInt(Cell::y))
                        .map(c -> new Cell(c.x(), c.y() - 1, c.z())).orElse(null);
                java.util.Map<Cell, String> roles = new java.util.LinkedHashMap<>();
                for (String role : ROLE_NAMES) {
                    cells(json, role).forEach(cell -> roles.put(cell, role));
                }
                return new Rule(tier, anchor, cells(json, "fires"), cells(json, "inputs"), cells(json, "outputs"),
                        clear, cells(json, "vent"), cells(json, "hearth"), column, climb, floor,
                        java.util.Map.copyOf(roles));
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
            return Optional.of(new Formed(tier, core.immutable(), front, world(core, fires, turns, mirror),
                    world(core, inputs, turns, mirror), world(core, outputs, turns, mirror),
                    world(core, column, turns, mirror), world(core, vents, turns, mirror), Optional.empty()));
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
            if (this.floor == null) {
                return null;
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
