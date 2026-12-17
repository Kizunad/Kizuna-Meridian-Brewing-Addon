package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** 铜傀儡混入与包内工人工序之间的桥：工序类不公开，混入只经这里调用。 */
public interface WorkerAccess {
    Object meridianBrewing$job();

    static Object create() {
        return new GolemJobs(new FurnaceWorker(), new PillKeeperWorker());
    }

    private static GolemJobs jobs(WorkerAccess holder) {
        return (GolemJobs) holder.meridianBrewing$job();
    }

    /** 一只傀儡同时只绑一座炉：绑了丹炉就走守丹炉的工序，否则走药炉的。 */
    static void tick(WorkerAccess holder, ServerLevel level, CopperGolem golem) {
        GolemJobs jobs = jobs(holder);
        if (jobs.pill().core() != null) {
            jobs.pill().tick(level, golem);
        } else {
            jobs.brew().tick(level, golem);
        }
    }

    static boolean owns(WorkerAccess holder, CopperGolem golem) {
        return jobs(holder).brew().owns(golem) || jobs(holder).pill().owns(golem);
    }

    static void dropBasket(WorkerAccess holder, CopperGolem golem) {
        jobs(holder).brew().dropBasket(golem);
        jobs(holder).pill().dropBasket(golem);
    }

    static void save(WorkerAccess holder, ValueOutput output) {
        jobs(holder).brew().save(output);
        jobs(holder).pill().save(output);
    }

    /** 已成形药炉的输入木箱：原版铜傀儡送货时不往里放（取成药的铜箱照旧让它搬）。 */
    static boolean furnaceInput(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        return FurnaceWorkers.furnaceInput(level, pos);
    }

    /** 已成形三阶丹炉的药箱、丹盒：原版铜傀儡取、放都跳过。 */
    static boolean pillFurnaceBox(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        return PillKeepers.furnaceBox(level, pos);
    }

    static void load(WorkerAccess holder, ValueInput input) {
        jobs(holder).brew().load(input);
        jobs(holder).pill().load(input);
    }

    /** 混入里挂的两份工序：药炉工人、丹炉守炉。 */
    record GolemJobs(FurnaceWorker brew, PillKeeperWorker pill) {
    }
}
