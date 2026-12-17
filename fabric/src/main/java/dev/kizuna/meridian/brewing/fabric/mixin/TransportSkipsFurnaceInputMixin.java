package dev.kizuna.meridian.brewing.fabric.mixin;

import dev.kizuna.meridian.brewing.fabric.WorkerAccess;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.behavior.TransportItemsBetweenContainers;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 原版铜傀儡搬运时跳过炉子的箱子：选目标时不选，在途复核时放弃。绑定与否都适用。
 * <ul>
 *   <li>已成形药炉的输入木箱：送货（手上有东西）时跳过，免得成药被送回输入箱；取成药的铜箱照旧让它搬。</li>
 *   <li>已成形三阶丹炉的药箱、丹盒：取货、送货都跳过，丹留在丹盒里，药留在药箱里，也不往里塞别的东西。</li>
 * </ul>
 * 玩家别处的箱子不变。
 */
@Mixin(TransportItemsBetweenContainers.class)
public abstract class TransportSkipsFurnaceInputMixin {
    @Shadow
    private TransportItemsBetweenContainers.@Nullable TransportItemTarget target;

    @Inject(method = "isTargetValidToPick", at = @At("RETURN"), cancellable = true)
    private void meridianBrewing$skipInput(PathfinderMob body, Level level, BlockEntity blockEntity,
                                          Set<GlobalPos> visited, Set<GlobalPos> unreachable, AABB area,
                                          CallbackInfoReturnable<TransportItemsBetweenContainers.TransportItemTarget> callback) {
        if (callback.getReturnValue() != null && skips(level, body, blockEntity.getBlockPos())) {
            callback.setReturnValue(null);
        }
    }

    @Inject(method = "hasValidTarget", at = @At("HEAD"), cancellable = true)
    private void meridianBrewing$dropInput(Level level, PathfinderMob body, CallbackInfoReturnable<Boolean> callback) {
        if (target != null && skips(level, body, target.pos())) {
            callback.setReturnValue(false);
        }
    }

    private static boolean skips(Level level, PathfinderMob body, BlockPos pos) {
        return WorkerAccess.pillFurnaceBox(level, pos)
                || !body.getMainHandItem().isEmpty() && WorkerAccess.furnaceInput(level, pos);
    }
}
