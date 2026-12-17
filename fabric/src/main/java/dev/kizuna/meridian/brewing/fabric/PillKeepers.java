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
    /** 已成形三阶丹炉的药箱：原版铜傀儡送货时不往里放东西（同药炉的输入木箱）。 */
    private static final Map<ResourceKey<Level>, Map<BlockPos, List<BlockPos>>> INPUTS = new HashMap<>();

    private PillKeepers() {
    }

    static void tend(ServerLevel level, PillFurnaceBlockEntity core) {
        var formed = core.formed().orElse(null);
        BlockPos anchor = core.getBlockPos();
        var inputs = INPUTS.computeIfAbsent(level.dimension(), key -> new HashMap<>());
        if (formed == null) {
            inputs.remove(anchor);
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
        inputs.put(anchor.immutable(), formed.inputs());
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

    static boolean furnaceInput(Level level, BlockPos pos) {
        for (List<BlockPos> each : INPUTS.getOrDefault(level.dimension(), Map.of()).values()) {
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
