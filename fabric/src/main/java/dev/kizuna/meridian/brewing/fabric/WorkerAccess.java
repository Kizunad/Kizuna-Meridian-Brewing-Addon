package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/** 铜傀儡混入与包内工人工序之间的桥：工序类不公开，混入只经这里调用。 */
public interface WorkerAccess {
    Object meridianBrewing$job();

    static Object create() {
        return new FurnaceWorker();
    }

    private static FurnaceWorker job(WorkerAccess holder) {
        return (FurnaceWorker) holder.meridianBrewing$job();
    }

    static void tick(WorkerAccess holder, ServerLevel level, CopperGolem golem) {
        job(holder).tick(level, golem);
    }

    static boolean owns(WorkerAccess holder, CopperGolem golem) {
        return job(holder).owns(golem);
    }

    static void dropBasket(WorkerAccess holder, CopperGolem golem) {
        job(holder).dropBasket(golem);
    }

    static void save(WorkerAccess holder, ValueOutput output) {
        job(holder).save(output);
    }

    static boolean furnaceInput(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        return FurnaceWorkers.furnaceInput(level, pos);
    }

    static void load(WorkerAccess holder, ValueInput input) {
        job(holder).load(input);
    }
}
