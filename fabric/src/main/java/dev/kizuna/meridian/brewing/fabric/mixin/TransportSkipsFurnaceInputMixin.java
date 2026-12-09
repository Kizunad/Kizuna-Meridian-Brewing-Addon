package dev.kizuna.meridian.brewing.fabric.mixin;

import dev.kizuna.meridian.brewing.fabric.WorkerAccess;
import java.util.Set;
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
 * 原版铜傀儡送货（手上有东西找木箱）时，跳过已成形药炉的输入木箱：选目标时不选，在途复核时放弃。
 * 绑定与否都适用，免得成药被送回输入箱。取货（空手找铜箱）和玩家别处的箱子不变。
 */
@Mixin(TransportItemsBetweenContainers.class)
public abstract class TransportSkipsFurnaceInputMixin {
    @Shadow
    private TransportItemsBetweenContainers.@Nullable TransportItemTarget target;

    @Inject(method = "isTargetValidToPick", at = @At("RETURN"), cancellable = true)
    private void meridianBrewing$skipInput(PathfinderMob body, Level level, BlockEntity blockEntity,
                                          Set<GlobalPos> visited, Set<GlobalPos> unreachable, AABB area,
                                          CallbackInfoReturnable<TransportItemsBetweenContainers.TransportItemTarget> callback) {
        if (callback.getReturnValue() != null && !body.getMainHandItem().isEmpty()
                && WorkerAccess.furnaceInput(level, blockEntity.getBlockPos())) {
            callback.setReturnValue(null);
        }
    }

    @Inject(method = "hasValidTarget", at = @At("HEAD"), cancellable = true)
    private void meridianBrewing$dropInput(Level level, PathfinderMob body, CallbackInfoReturnable<Boolean> callback) {
        if (target != null && !body.getMainHandItem().isEmpty() && WorkerAccess.furnaceInput(level, target.pos())) {
            callback.setReturnValue(false);
        }
    }
}
