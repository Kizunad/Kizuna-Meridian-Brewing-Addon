package dev.kizuna.meridian.brewing.fabric.climb;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** 在真实碰撞面、棱和格中心线上分刻展开 A*。 */
final class SurfaceSearch {
    static final int MAX_RANGE = 32;
    private static final int DETOUR = 6;
    private static final int NODES_PER_TICK = 128;
    private static final int NODE_LIMIT = 24_000;
    private static final double GOAL_WEIGHT = 1.5;
    private static final Comparator<Node> ORDER = Comparator.comparingDouble(Node::priority)
            .thenComparingDouble(Node::remaining);
    private final CopperGolem golem;
    private final Vec3 goal;
    private final AABB bounds;
    private final Map<BlockPos, ClimbSurfaces> cache = new HashMap<>();
    private final Map<Vec3, Node> best = new HashMap<>();
    private final PriorityQueue<Node> open = new PriorityQueue<>(ORDER);
    private boolean missingChunks;
    private List<Vec3> path = List.of();

    SurfaceSearch(CopperGolem golem, Vec3 goal) {
        this.golem = golem;
        this.goal = goal;
        Vec3 start = golem.position();
        bounds = new AABB(start, goal).inflate(DETOUR);
        visit(start, 0, null);
    }

    static Vec3 landing(ClimbSurfaces surfaces, BlockPos target) {
        // 目标是脚所在格，格内的下半砖与正下方的整块都可以落脚。
        Vec3 center = Vec3.atBottomCenterOf(target);
        Vec3 highest = null;
        for (AABB b : surfaces.boxes()) {
            if (b.maxY < center.y || b.maxY >= center.y + 1) {
                continue;
            }
            Vec3 p = center.with(Axis.Y, b.maxY);
            if ((highest == null || p.y > highest.y) && surfaces.floor(p) && surfaces.clear(p)) {
                highest = p;
            }
        }
        return highest;
    }

    CopperClimb.Status advance() {
        // 单刻预算含已被更短路径替换的旧条目。
        for (int work = 0; work < NODES_PER_TICK; work++) {
            if (open.isEmpty()) {
                return missingChunks ? CopperClimb.Status.UNLOADED : CopperClimb.Status.NO_PATH;
            }
            if (best.size() > NODE_LIMIT) {
                return CopperClimb.Status.SEARCH_LIMIT;
            }
            Node node = open.remove();
            if (best.get(node.p()) != node) {
                continue;
            }
            if (node.p().distanceTo(goal) < ClimbSurfaces.EPS) {
                path = reconstruct(node);
                return CopperClimb.Status.ASCENDING;
            }
            expand(node);
        }
        return CopperClimb.Status.SEARCHING;
    }

    private void expand(Node node) {
        Vec3 p = node.p();
        BlockPos cell = BlockPos.containing(p);
        ClimbSurfaces surfaces = cache.computeIfAbsent(cell, key -> ClimbSurfaces.read(golem, key));
        if (surfaces == null) {
            missingChunks = true;
            return;
        }
        if (!surfaces.clear(p)) {
            return;
        }
        for (Direction d : Direction.values()) {
            Axis axis = d.getAxis();
            double from = p.get(axis);
            int sign = d.getAxisDirection().getStep();
            double grid = Math.floor(from / ClimbSurfaces.HALF + ClimbSurfaces.EPS) + 1;
            if (sign < 0) {
                grid = Math.ceil(from / ClimbSurfaces.HALF - ClimbSurfaces.EPS) - 1;
            }
            var planes = surfaces.planes(axis, from, grid * ClimbSurfaces.HALF);
            double next;
            if (sign > 0) {
                next = planes.higher(from);
            } else {
                next = planes.lower(from);
            }
            Vec3 q = p.with(axis, next);
            Vec3 mid = p.with(axis, (from + next) * ClimbSurfaces.HALF);
            if (bounds.contains(q) && surfaces.clear(q) && surfaces.clear(mid)) {
                double edge = Math.abs(next - from) * surfaces.contactCost(mid);
                if (Double.isFinite(edge)) {
                    visit(q, node.cost() + edge, node);
                }
            }
        }
    }

    private void visit(Vec3 p, double cost, Node parent) {
        Node previous = best.get(p);
        if (previous == null || cost < previous.cost() - ClimbSurfaces.EPS) {
            double remaining = Math.abs(p.x - goal.x) + Math.abs(p.y - goal.y) + Math.abs(p.z - goal.z);
            Node node = new Node(p, cost, remaining, cost + GOAL_WEIGHT * remaining, parent);
            best.put(p, node);
            open.add(node);
        }
    }

    private static List<Vec3> reconstruct(Node end) {
        List<Vec3> reverse = new ArrayList<>();
        for (Node node = end; node != null; node = node.parent()) {
            reverse.add(node.p());
        }
        return List.copyOf(reverse.reversed());
    }

    List<Vec3> path() {
        return path;
    }

    private record Node(Vec3 p, double cost, double remaining, double priority, Node parent) {
    }
}
