package dev.kizuna.meridian.brewing.fabric;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 三阶丹炉一侧的守炉傀儡管理（照 {@link FurnaceWorkers}）：每秒由炉心调用，认出三阶炉就招工、核对工人在不在，
 * 认不出就解雇。招工范围和三级药炉一样走原版铜傀儡的搜箱盒：药箱或丹盒落在它水平 32、竖直 8 格里才招得到。
 */
final class PillKeepers {
    /** 工人实体暂时找不到（未加载）时保留登记的秒数。 */
    private static final int MISSING_GRACE_SECONDS = 10;
    private static final Map<UUID, Integer> MISSING = new HashMap<>();
    /**
     * 已成形三阶丹炉的药箱和丹盒：原版铜傀儡搬运时两头都跳过，不从这里取，也不往这里放。
     * 丹盒是任意箱子（常用铜箱），不拦的话炼出的丹会被别的傀儡搬去别处，药箱是铜箱时药也会被搬空。
     */
    private static final Map<ResourceKey<Level>, Map<BlockPos, List<BlockPos>>> BOXES = new HashMap<>();

    private PillKeepers() {
    }

    static void tend(ServerLevel level, PillFurnaceBlockEntity core) {
        var formed = core.keptForm().orElse(null);
        BlockPos anchor = core.getBlockPos();
        var boxes = BOXES.computeIfAbsent(level.dimension(), key -> new HashMap<>());
        if (formed == null) {
            boxes.remove(anchor);
            CopperGolem golem = present(level, core);
            if (golem != null && anchor.equals(PillKeeperWorker.of(golem).core())) {
                PillKeeperWorker.of(golem).release(golem);
            }
            if (core.keeper() != null) {
                MISSING.remove(core.keeper());
                core.keeper(null);
            }
            return;
        }
        List<BlockPos> both = new ArrayList<>(formed.inputs());
        both.addAll(formed.outputs());
        boxes.put(anchor.immutable(), List.copyOf(both));
        CopperGolem worker = worker(level, core);
        if (worker == null && core.keeper() != null) {
            Entity entity = level.getEntity(core.keeper());
            int missing = MISSING.merge(core.keeper(), 1, Integer::sum);
            if (entity != null || missing > MISSING_GRACE_SECONDS) {
                MISSING.remove(core.keeper());
                core.keeper(null);
            }
        } else if (worker != null) {
            MISSING.remove(core.keeper());
        }
        if (core.keeper() == null) {
            recruit(level, core, formed);
        }
    }

    /** 某个箱子是不是已成形三阶丹炉的药箱或丹盒。 */
    static boolean furnaceBox(Level level, BlockPos pos) {
        for (List<BlockPos> each : BOXES.getOrDefault(level.dimension(), Map.of()).values()) {
            if (each.contains(pos)) {
                return true;
            }
        }
        return false;
    }

    /** 绑在这座炉上、实体在场的守炉傀儡；没有返回 null。 */
    static CopperGolem worker(ServerLevel level, PillFurnaceBlockEntity core) {
        CopperGolem golem = present(level, core);
        if (golem != null && core.getBlockPos().equals(PillKeeperWorker.of(golem).core())) {
            return golem;
        }
        return null;
    }

    private static CopperGolem present(ServerLevel level, PillFurnaceBlockEntity core) {
        UUID id = core.keeper();
        if (id == null) {
            return null;
        }
        return level.getEntity(id) instanceof CopperGolem golem && golem.isAlive() ? golem : null;
    }

    private static void recruit(ServerLevel level, PillFurnaceBlockEntity core, PillFurnaceForm.Formed formed) {
        List<BlockPos> chests = new ArrayList<>(formed.inputs());
        chests.addAll(formed.outputs());
        AABB area = new AABB(core.getBlockPos()).inflate(FurnaceWorkers.SEARCH_HORIZONTAL + 3,
                FurnaceWorkers.SEARCH_VERTICAL + 3, FurnaceWorkers.SEARCH_HORIZONTAL + 3);
        var found = level.getEntitiesOfClass(CopperGolem.class, area, golem -> golem.isAlive()
                        && !golem.isPassenger() && !golem.isLeashed()
                        && free(golem)
                        && chests.stream().anyMatch(chest -> FurnaceWorkers.searches(golem, chest)))
                .stream().min(Comparator.comparingDouble(golem -> golem.distanceToSqr(
                        Vec3.atCenterOf(core.getBlockPos()))));
        if (found.isEmpty()) {
            return;
        }
        CopperGolem golem = found.orElseThrow();
        core.keeper(golem.getUUID());
        PillKeeperWorker.of(golem).bind(core.getBlockPos());
    }

    /** 没被药炉或别的丹炉招去。 */
    static boolean free(CopperGolem golem) {
        return FurnaceWorker.of(golem).furnace() == null && PillKeeperWorker.of(golem).core() == null;
    }
}
