package dev.kizuna.meridian.brewing.fabric.climb;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * 贴着方块外表面走的一段路：上行到目标格后停住贴面，下行回到起点后交还原版物理。
 * 每段出发时重新找路；路上方块变了就贴住原地等，隔一阵从原地重找。状态随实体存读。
 */
public final class CopperClimb {
    private static final String KEY = "meridian_brewing:climb";
    /** 原版铜傀儡移动速度属性的基准值；爬速按实际属性等比缩放。 */
    private static final double BASE_ATTRIBUTE = 0.2;
    private static final double BASE_SPEED = 0.125;
    private static final int RETRY_TICKS = 10;
    private static final int REPLAN_TICKS = 60;
    private static final int ROUND_TRIP_PAUSE = 20;
    /** 原版生物一步迈得上的高度。 */
    private static final double STEP = 0.6;
    private BlockPos target;
    /** 挂墙的点（脚底中心，贴着墙面）；null 表示爬到能站住的格。 */
    private Vec3 hang;
    private Vec3 home;
    private Leg leg = Leg.UP;
    private List<Vec3> path = List.of();
    private SurfaceSearch search;
    private int cursor;
    private int pause;
    private int stuck;
    private boolean roundTrip;
    private Status status = Status.IDLE;

    public enum Status {
        IDLE, BUSY, TOO_FAR, NO_FOOTING, SEARCHING, ASCENDING, AT_TARGET, RETURNING, COMPLETE,
        NO_PATH, SEARCH_LIMIT, TARGET_BLOCKED, ROUTE_BROKEN, UNLOADED;

        /** 停下等待、需要上层决定下一步的结果。 */
        public boolean failed() {
            return this == TOO_FAR || this == NO_FOOTING || this == NO_PATH || this == SEARCH_LIMIT
                    || this == TARGET_BLOCKED || this == ROUTE_BROKEN || this == UNLOADED || this == BUSY;
        }
    }

    public interface Holder {
        CopperClimb meridianBrewing$climb();
    }

    private enum Leg { UP, DOWN }

    public static CopperClimb of(CopperGolem golem) {
        return ((Holder) golem).meridianBrewing$climb();
    }

    public Status status() {
        return status;
    }

    public boolean active() {
        return target != null;
    }

    /** 已经停在目标格、贴面不动。 */
    public boolean atTarget() {
        return active() && status == Status.AT_TARGET;
    }

    /** 身体此刻离开地面贴在墙上或底面上（供动作选择）；半格高的台阶照走路算。 */
    public boolean clinging(CopperGolem golem) {
        return active() && !golem.onGround() && !stepping();
    }

    /** 正在上下的这一段立面不比一步高：它前后都是平地。 */
    private boolean stepping() {
        if (cursor + 1 >= path.size() || !vertical(cursor)) {
            return false;
        }
        int first = cursor;
        while (first > 0 && vertical(first - 1)) {
            first--;
        }
        int last = cursor + 1;
        while (last + 1 < path.size() && vertical(last)) {
            last++;
        }
        return Math.abs(path.get(last).y - path.get(first).y) <= STEP;
    }

    private boolean vertical(int from) {
        return !ClimbSurfaces.near(path.get(from).y, path.get(from + 1).y);
    }

    public BlockPos target() {
        return target;
    }

    /** 这一格里（或正下方方块顶上）能站住、身体放得下。 */
    public static boolean standable(CopperGolem golem, BlockPos cell) {
        ClimbSurfaces site = ClimbSurfaces.read(golem, cell);
        return site != null && SurfaceSearch.landing(site, cell) != null;
    }

    /** 调试用：到顶停一秒后自己下来。 */
    public Status roundTrip(CopperGolem golem, BlockPos destination) {
        Status result = start(golem, destination);
        roundTrip = active();
        return result;
    }

    public Status start(CopperGolem golem, BlockPos destination) {
        return begin(golem, destination, null);
    }

    /**
     * 爬上墙挂在 {@code point}（脚底中心，必须贴着墙面、在搜索的半格线上）不落地，守丹炉的傀儡用。
     * 到了以后 {@link #atTarget()} 为真、{@link #hanging()} 为真，下来照样用 {@link #descend}。
     */
    public Status startHang(CopperGolem golem, Vec3 point) {
        return begin(golem, BlockPos.containing(point), point);
    }

    /** 正挂在墙上的点；没在挂墙返回 null。 */
    public Vec3 hangPoint() {
        return active() ? hang : null;
    }

    public boolean hanging() {
        return atTarget() && hang != null;
    }

    private Status begin(CopperGolem golem, BlockPos destination, Vec3 point) {
        if (active() || golem.isPassenger() || !(golem.level() instanceof ServerLevel)) {
            return Status.BUSY;
        }
        Vec3 start = golem.position();
        if (start.distanceTo(Vec3.atCenterOf(destination)) > SurfaceSearch.MAX_RANGE) {
            return finish(Status.TOO_FAR);
        }
        ClimbSurfaces here = ClimbSurfaces.read(golem, golem.blockPosition());
        if (here == null) {
            return finish(Status.UNLOADED);
        }
        if (!here.clear(start) || !here.floor(start)) {
            return finish(Status.NO_FOOTING);
        }
        target = destination.immutable();
        hang = point;
        home = start;
        leg = Leg.UP;
        roundTrip = false;
        golem.getNavigation().stop();
        status = plan(golem);
        return status;
    }

    /** 从目标格原路方向下到起点。只有停在目标格时有效。 */
    public boolean descend(CopperGolem golem) {
        if (!atTarget()) {
            return false;
        }
        leg = Leg.DOWN;
        status = plan(golem);
        return true;
    }

    private Status plan(CopperGolem golem) {
        path = List.of();
        cursor = 0;
        stuck = 0;
        Vec3 goal = home;
        if (leg == Leg.UP) {
            ClimbSurfaces site = ClimbSurfaces.read(golem, target);
            if (site == null) {
                return hold(golem, Status.UNLOADED);
            }
            goal = hang != null ? hangable(site, hang) : SurfaceSearch.landing(site, target);
            if (goal == null) {
                return hold(golem, Status.TARGET_BLOCKED);
            }
        } else {
            goal = homeLanding(golem);
        }
        search = new SurfaceSearch(golem, goal);
        return Status.SEARCHING;
    }

    /**
     * 下行的落脚点。搜索只在半格线和碰撞面上落点，起点 {@code home} 是走路停下的任意坐标，一般不在这些点上，
     * 直接拿它当终点永远搜不到（第五轮傀儡卡在锅沿就是这个）。改取起点所在格及四周格里离起点最近、站得住的格心。
     */
    private Vec3 homeLanding(CopperGolem golem) {
        BlockPos cell = BlockPos.containing(home);
        Vec3 best = null;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos each = cell.offset(dx, 0, dz);
                ClimbSurfaces site = ClimbSurfaces.read(golem, each);
                Vec3 landing = site == null ? null : SurfaceSearch.landing(site, each);
                if (landing != null && (best == null || landing.distanceToSqr(home) < best.distanceToSqr(home))) {
                    best = landing;
                }
            }
        }
        return best == null ? home : best;
    }

    /** 每刻由实体的 travel 调用；返回 true 表示本刻已接管位移。 */
    public boolean travel(CopperGolem golem) {
        if (!active()) {
            return false;
        }
        golem.resetFallDistance();
        if (status == Status.ROUTE_BROKEN && path.isEmpty() && search == null) {
            // 失手落下：交给原版重力，落地后整段作废，由上层重新安排。
            if (golem.onGround()) {
                finish(Status.ROUTE_BROKEN);
            }
            return false;
        }
        golem.setDeltaMovement(Vec3.ZERO);
        if (pause > 0) {
            pause--;
            if (pause == 0 && status == Status.AT_TARGET && roundTrip) {
                descend(golem);
            }
            return true;
        }
        if (search != null) {
            advanceSearch(golem);
        } else if (path.isEmpty()) {
            status = plan(golem);
        } else if (status != Status.AT_TARGET) {
            follow(golem);
        }
        return true;
    }

    private void advanceSearch(CopperGolem golem) {
        Status result = search.advance();
        if (result == Status.ASCENDING) {
            path = search.path();
            search = null;
            cursor = 0;
            status = leg == Leg.UP ? Status.ASCENDING : Status.RETURNING;
            if (path.size() <= 1) {
                arrived(golem);
            }
        } else if (result != Status.SEARCHING) {
            search = null;
            if (golem.onGround() && leg == Leg.UP && stuck == 0) {
                // 还没离地就找不到路：整段放弃，原版重新接手走路。
                finish(result);
            } else {
                hold(golem, result);
            }
        }
    }

    private void follow(CopperGolem golem) {
        Vec3 here = golem.position();
        ClimbSurfaces surfaces = ClimbSurfaces.read(golem, golem.blockPosition());
        if (surfaces == null) {
            hold(golem, Status.UNLOADED);
            return;
        }
        if (leg == Leg.UP && !landingClear(golem)) {
            hold(golem, Status.TARGET_BLOCKED);
            return;
        }
        if (cursor + 1 >= path.size()) {
            arrived(golem);
            return;
        }
        Vec3 waypoint = path.get(cursor + 1);
        Vec3 offset = waypoint.subtract(here);
        double distance = offset.length();
        double speed = speed(golem);
        Vec3 next = waypoint;
        if (distance > speed) {
            next = here.add(offset.scale(speed / distance));
        }
        if (distance > ClimbSurfaces.EPS && !Double.isFinite(surfaces.segment(here, next))) {
            broken(golem);
            return;
        }
        stuck = 0;
        status = leg == Leg.UP ? Status.ASCENDING : Status.RETURNING;
        face(golem, offset, surfaces);
        golem.setPos(next);
        boolean floor = surfaces.floor(next);
        golem.setOnGround(floor);
        if (floor) {
            golem.calculateEntityAnimation(false /* includeHeight */);
        }
        if (next.distanceTo(waypoint) <= ClimbSurfaces.EPS) {
            cursor++;
            if (cursor + 1 >= path.size()) {
                arrived(golem);
            }
        }
    }

    /** 每刻贴面位移上限，按铜傀儡实际移动速度属性缩放。 */
    public static double speed(CopperGolem golem) {
        return BASE_SPEED * golem.getAttributeValue(Attributes.MOVEMENT_SPEED) / BASE_ATTRIBUTE;
    }

    private boolean landingClear(CopperGolem golem) {
        ClimbSurfaces site = ClimbSurfaces.read(golem, target);
        if (site == null) {
            return false;
        }
        Vec3 last = path.getLast();
        if (hang != null) {
            return hangable(site, last) != null;
        }
        return site.clear(last) && site.floor(last);
    }

    /** 挂墙点身体放得下、贴着侧墙才算数。 */
    private static Vec3 hangable(ClimbSurfaces site, Vec3 point) {
        return site.clear(point) && site.wallDirection(point).isPresent() ? point : null;
    }

    private void broken(CopperGolem golem) {
        if (!holding(golem)) {
            fall(golem);
            return;
        }
        hold(golem, Status.ROUTE_BROKEN);
    }

    private static boolean holding(CopperGolem golem) {
        // 棱上转面的一瞬间可能只有线接触，用轻微膨胀的碰撞箱判断是否还抓得住。
        var touch = golem.getBoundingBox().inflate(ClimbSurfaces.EPS * 10);
        return golem.level().getBlockCollisions(golem, touch).iterator().hasNext();
    }

    private void fall(CopperGolem golem) {
        path = List.of();
        search = null;
        golem.setOnGround(false);
        status = Status.ROUTE_BROKEN;
    }

    private Status hold(CopperGolem golem, Status reason) {
        // 贴住原地等；断得久了从原地重新找路，找不到就继续等。
        status = reason;
        pause = RETRY_TICKS;
        stuck += RETRY_TICKS;
        if (stuck >= REPLAN_TICKS && reason != Status.UNLOADED) {
            int waited = stuck;
            plan(golem);
            stuck = waited - REPLAN_TICKS;
            if (search != null) {
                status = reason;
            }
        }
        return reason;
    }

    private void arrived(CopperGolem golem) {
        if (leg == Leg.UP) {
            status = Status.AT_TARGET;
            path = List.of(golem.position());
            cursor = 0;
            golem.setOnGround(hang == null);
            if (roundTrip) {
                pause = ROUND_TRIP_PAUSE;
            }
        } else {
            golem.setOnGround(true);
            finish(Status.COMPLETE);
        }
    }

    private static void face(CopperGolem golem, Vec3 motion, ClimbSurfaces surfaces) {
        // 平地朝移动方向；贴侧面时面朝抓住的墙。
        Vec3 facing = surfaces.wallDirection(golem.position()).orElse(motion);
        if (facing.horizontalDistanceSqr() > ClimbSurfaces.EPS) {
            float yaw = (float) Math.toDegrees(Math.atan2(-facing.x, facing.z));
            golem.setYRot(yaw);
            golem.setYBodyRot(yaw);
            golem.setYHeadRot(yaw);
        }
    }

    /** 不管走到哪，改成从原地下回起点（炉坏了、工人被解雇时用，免得从墙上掉下来）。 */
    public void retreat(CopperGolem golem) {
        if (!active()) {
            return;
        }
        roundTrip = false;
        leg = Leg.DOWN;
        pause = 0;
        if (!golem.onGround() && !holding(golem)) {
            // 脚下和手边的方块都没了（整座炉被收走）：没有路可退，照原版落地。
            fall(golem);
            return;
        }
        status = plan(golem);
    }

    /** 放弃当前一段，原地交还原版物理。 */
    public void cancel() {
        finish(Status.IDLE);
    }

    private Status finish(Status result) {
        target = null;
        hang = null;
        path = List.of();
        search = null;
        pause = 0;
        stuck = 0;
        roundTrip = false;
        status = result;
        return result;
    }

    public void save(ValueOutput output) {
        if (active()) {
            ValueOutput value = output.child(KEY);
            value.store("target", BlockPos.CODEC, target);
            value.store("home", Vec3.CODEC, home);
            if (hang != null) {
                value.store("hang", Vec3.CODEC, hang);
            }
            value.store("path", Vec3.CODEC.listOf(), path);
            value.putInt("cursor", cursor);
            value.putString("status", status.name());
            value.putString("leg", leg.name());
            value.putBoolean("round_trip", roundTrip);
        }
    }

    public void load(ValueInput input) {
        finish(Status.IDLE);
        input.child(KEY).ifPresent(value -> {
            target = value.read("target", BlockPos.CODEC).orElse(null);
            home = value.read("home", Vec3.CODEC).orElse(null);
            hang = value.read("hang", Vec3.CODEC).orElse(null);
            path = value.read("path", Vec3.CODEC.listOf()).orElse(List.of());
            cursor = value.getIntOr("cursor", 0);
            roundTrip = value.getBooleanOr("round_trip", false);
            try {
                status = Status.valueOf(value.getStringOr("status", Status.SEARCHING.name()));
                leg = Leg.valueOf(value.getStringOr("leg", Leg.UP.name()));
            } catch (IllegalArgumentException invalid) {
                finish(Status.NO_PATH);
                return;
            }
            if (target == null || home == null || cursor < 0 || cursor >= Math.max(1, path.size())) {
                finish(Status.NO_PATH);
            }
            // 读档后不信任半路上的搜索；没走完的一段在下一刻从原地重找。
            if (active() && status != Status.AT_TARGET) {
                path = List.of();
                status = Status.SEARCHING;
            }
        });
    }
}
