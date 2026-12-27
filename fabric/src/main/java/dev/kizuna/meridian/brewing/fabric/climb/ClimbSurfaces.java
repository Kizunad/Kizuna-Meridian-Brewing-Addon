package dev.kizuna.meridian.brewing.fabric.climb;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** 把方块碰撞盒按傀儡的宽高外扩，此后只需检查脚底中心的线段。 */
record ClimbSurfaces(List<AABB> boxes, List<AABB> hazards) {
    static final double EPS = 1.0e-7;
    static final double HALF = 0.5;
    private static final double QUERY_MARGIN = 2;
    /** 伤脚的方块（岩浆块）站在顶面上也会受伤，禁区往上多算一点，贴顶面站也算进去。 */
    private static final double HAZARD_TOP = 0.05;
    private static final double UNDERSIDE_COST = 6;

    static ClimbSurfaces read(CopperGolem golem, BlockPos cell) {
        // 每个查询覆盖本格及一步内的移动，连边前先确认整个碰撞查询带已加载。
        ServerLevel level = (ServerLevel) golem.level();
        double radius = golem.getBbWidth() * HALF;
        double height = golem.getBbHeight();
        AABB query = new AABB(cell).inflate(1 + radius + EPS).expandTowards(0, height, 0);
        AABB chunks = query.inflate(QUERY_MARGIN);
        if (!level.hasChunksAt(BlockPos.containing(chunks.getMinPosition()),
                BlockPos.containing(chunks.getMaxPosition()))) {
            return null;
        }
        List<AABB> boxes = new ArrayList<>();
        for (VoxelShape shape : level.getBlockCollisions(golem, query)) {
            for (AABB box : shape.toAabbs()) {
                boxes.add(new AABB(box.minX - radius, box.minY - height, box.minZ - radius,
                        box.maxX + radius, box.maxY, box.maxZ + radius));
            }
        }
        // 点着的营火、火、岩浆块、熔岩、仙人掌这类会伤身体的格整格不许身体进入：炉膛里的营火只有矮碰撞盒，
        // 不排除的话爬墙路线会从营火顶上走过，每趟掉几点血，几趟下来傀儡就烧死了（第八轮两批连熬）。
        List<AABB> hazards = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(query.getMinPosition()),
                BlockPos.containing(query.getMaxPosition()))) {
            if (hurts(level.getBlockState(pos))) {
                hazards.add(new AABB(pos.getX() - radius, pos.getY() - height, pos.getZ() - radius,
                        pos.getX() + 1 + radius, pos.getY() + 1 + HAZARD_TOP, pos.getZ() + 1 + radius));
            }
        }
        return new ClimbSurfaces(boxes, hazards);
    }

    static boolean hurts(BlockState state) {
        return state.is(BlockTags.FIRE) || CampfireBlock.isLitCampfire(state) || state.is(Blocks.MAGMA_BLOCK)
                || state.getBlock() instanceof ClimbHazard hazard && hazard.burns(state)
                || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                || state.getFluidState().is(FluidTags.LAVA);
    }

    boolean clear(Vec3 p) {
        // 共面的接触有效，只有严格进入盒内才发生穿模；身体也不许严格进入伤身的格。
        for (AABB box : hazards) {
            if (inside(p.x, box.minX, box.maxX) && inside(p.y, box.minY, box.maxY)
                    && inside(p.z, box.minZ, box.maxZ)) {
                return false;
            }
        }
        for (AABB box : boxes) {
            if (inside(p.x, box.minX, box.maxX) && inside(p.y, box.minY, box.maxY)
                    && inside(p.z, box.minZ, box.maxZ)) {
                return false;
            }
        }
        return true;
    }

    boolean floor(Vec3 p) {
        // 锅沿等半砖使用碰撞盒的真实顶面。
        for (AABB b : boxes) {
            if (near(p.y, b.maxY) && inside(p.x, b.minX, b.maxX) && inside(p.z, b.minZ, b.maxZ)) {
                return true;
            }
        }
        return false;
    }

    Optional<Vec3> wallDirection(Vec3 p) {
        for (AABB b : boxes) {
            if (!inside(p.y, b.minY, b.maxY)) {
                continue;
            }
            if (inside(p.z, b.minZ, b.maxZ) && (near(p.x, b.minX) || near(p.x, b.maxX))) {
                return Optional.of(new Vec3(near(p.x, b.minX) ? 1 : -1, 0, 0));
            }
            if (inside(p.x, b.minX, b.maxX) && (near(p.z, b.minZ) || near(p.z, b.maxZ))) {
                return Optional.of(new Vec3(0, 0, near(p.z, b.minZ) ? 1 : -1));
            }
        }
        return Optional.empty();
    }

    double contactCost(Vec3 p) {
        // 每段内部要求面接触有正面积；底面也可借力，等长路线优先用侧壁。
        double cost = Double.POSITIVE_INFINITY;
        for (AABB b : boxes) {
            boolean x = inside(p.x, b.minX, b.maxX);
            boolean y = inside(p.y, b.minY, b.maxY);
            boolean z = inside(p.z, b.minZ, b.maxZ);
            if (x && z && near(p.y, b.maxY)
                    || y && z && (near(p.x, b.minX) || near(p.x, b.maxX))
                    || x && y && (near(p.z, b.minZ) || near(p.z, b.maxZ))) {
                return 1;
            }
            if (x && z && near(p.y, b.minY)) {
                cost = UNDERSIDE_COST;
            }
        }
        return cost;
    }

    TreeSet<Double> planes(Axis axis, double from, double to) {
        // 两个相邻边界之间，每个坐标的内外和贴面关系都恒定。
        TreeSet<Double> result = new TreeSet<>();
        result.add(from);
        result.add(to);
        double lo = Math.min(from, to) + EPS;
        double hi = Math.max(from, to) - EPS;
        for (AABB b : boxes) {
            double first = b.min(axis);
            double last = b.max(axis);
            if (first > lo && first < hi) {
                result.add(first);
            }
            if (last > lo && last < hi) {
                result.add(last);
            }
        }
        return result;
    }

    double segment(Vec3 p, Vec3 q) {
        // 路上方块可在任意两刻间变化，跨过新增的碰撞边界时逐段重验。
        Axis axis = axis(p, q);
        if (axis == null || !clear(p) || !clear(q)) {
            return Double.POSITIVE_INFINITY;
        }
        double low = Math.min(p.get(axis), q.get(axis));
        double cost = 0;
        for (double high : planes(axis, p.get(axis), q.get(axis))) {
            if (high > low) {
                Vec3 middle = p.with(axis, (low + high) * HALF);
                if (!clear(middle)) {
                    return Double.POSITIVE_INFINITY;
                }
                cost += (high - low) * contactCost(middle);
                low = high;
            }
        }
        return cost;
    }

    static Axis axis(Vec3 p, Vec3 q) {
        // 一条边只沿一条坐标轴，转角必须经过两面共有的边。
        Axis axis = null;
        for (Axis candidate : Axis.values()) {
            if (!near(p.get(candidate), q.get(candidate))) {
                if (axis != null) {
                    return null;
                }
                axis = candidate;
            }
        }
        return axis;
    }

    private static boolean inside(double value, double lo, double hi) {
        return value > lo + EPS && value < hi - EPS;
    }

    static boolean near(double a, double b) {
        return Math.abs(a - b) <= EPS;
    }
}
