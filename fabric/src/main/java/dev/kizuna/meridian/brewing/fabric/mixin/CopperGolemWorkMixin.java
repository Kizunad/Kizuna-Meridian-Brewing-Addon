package dev.kizuna.meridian.brewing.fabric.mixin;

import dev.kizuna.meridian.brewing.fabric.GolemWorkPose;
import dev.kizuna.meridian.brewing.fabric.WorkerAccess;
import dev.kizuna.meridian.brewing.fabric.climb.CopperClimb;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.AnimationState;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.golem.AbstractGolem;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 铜傀儡接上药炉工人：贴面爬、炉上工序、专用动作的同步值。工人干活或在爬时原版大脑整段让开，
 * 空闲时交回原版分拣。
 */
@Mixin(CopperGolem.class)
public abstract class CopperGolemWorkMixin extends AbstractGolem
        implements CopperClimb.Holder, GolemWorkPose.Holder, GolemWorkPose.Animated, WorkerAccess {
    @Unique
    private static final EntityDataAccessor<Byte> MERIDIAN_BREWING$WORK_POSE =
            SynchedEntityData.defineId(CopperGolem.class, EntityDataSerializers.BYTE);
    @Unique
    private final CopperClimb meridianBrewing$route = new CopperClimb();
    @Unique
    private final Object meridianBrewing$job = WorkerAccess.create();
    @Unique
    private final AnimationState[] meridianBrewing$animations = meridianBrewing$states();
    @Unique
    private byte meridianBrewing$shownPose;
    @Unique
    private boolean meridianBrewing$owning;

    @Unique
    private static AnimationState[] meridianBrewing$states() {
        AnimationState[] states = new AnimationState[GolemWorkPose.values().length];
        for (int i = 0; i < states.length; i++) {
            states[i] = new AnimationState();
        }
        return states;
    }

    protected CopperGolemWorkMixin(EntityType<? extends AbstractGolem> type, Level level) {
        super(type, level);
    }

    @Override
    public CopperClimb meridianBrewing$climb() {
        return meridianBrewing$route;
    }

    @Override
    public Object meridianBrewing$job() {
        return meridianBrewing$job;
    }

    @Override
    public byte meridianBrewing$workPose() {
        return entityData.get(MERIDIAN_BREWING$WORK_POSE);
    }

    @Override
    public void meridianBrewing$setWorkPose(byte packed) {
        entityData.set(MERIDIAN_BREWING$WORK_POSE, packed);
    }

    @Override
    public AnimationState meridianBrewing$animation(GolemWorkPose pose) {
        return meridianBrewing$animations[pose.ordinal()];
    }

    @Inject(method = "defineSynchedData", at = @At("TAIL"))
    private void meridianBrewing$definePose(SynchedEntityData.Builder builder, CallbackInfo callback) {
        builder.define(MERIDIAN_BREWING$WORK_POSE, (byte) 0);
    }

    @Inject(method = "customServerAiStep", at = @At("HEAD"), cancellable = true)
    private void meridianBrewing$work(ServerLevel level, CallbackInfo callback) {
        CopperGolem self = (CopperGolem) (Object) this;
        WorkerAccess.tick(this, level, self);
        boolean owning = meridianBrewing$route.active()
                || WorkerAccess.owns(this, self);
        if (owning && !meridianBrewing$owning) {
            // 接管那一刻结束原版的搬运目标、关掉它开着的箱盖，路线和视线都交给工人。
            @SuppressWarnings("unchecked")
            Brain<CopperGolem> brain = (Brain<CopperGolem>) self.getBrain();
            brain.stopAll(level, self);
            brain.eraseMemory(MemoryModuleType.WALK_TARGET);
            brain.eraseMemory(MemoryModuleType.LOOK_TARGET);
        }
        meridianBrewing$owning = owning;
        if (owning) {
            callback.cancel();
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void meridianBrewing$animate(CallbackInfo callback) {
        // 客户端：同步值一变就重起对应剪辑，其余剪辑停下；爬墙一直循环。
        if (!level().isClientSide()) {
            return;
        }
        byte packed = meridianBrewing$workPose();
        if (packed == meridianBrewing$shownPose) {
            return;
        }
        meridianBrewing$shownPose = packed;
        GolemWorkPose pose = GolemWorkPose.of(packed);
        for (GolemWorkPose each : GolemWorkPose.values()) {
            meridianBrewing$animations[each.ordinal()].stop();
        }
        if (pose != GolemWorkPose.NONE) {
            meridianBrewing$animations[pose.ordinal()].start(tickCount);
        }
    }

    @Override
    public void travel(Vec3 input) {
        if (level() instanceof ServerLevel && meridianBrewing$route.travel((CopperGolem) (Object) this)) {
            return;
        }
        super.travel(input);
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean killedByPlayer) {
        super.dropCustomDeathLoot(level, source, killedByPlayer);
        WorkerAccess.dropBasket(this, (CopperGolem) (Object) this);
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void meridianBrewing$save(ValueOutput output, CallbackInfo callback) {
        meridianBrewing$route.save(output);
        WorkerAccess.save(this, output);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void meridianBrewing$load(ValueInput input, CallbackInfo callback) {
        meridianBrewing$route.load(input);
        WorkerAccess.load(this, input);
    }
}
