package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.alchemy.PillBoon;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeMap;

/** 丹药药性的状态效果：只管图标、倒计时和每秒叫一次，数值和规则都在 {@link PillBoons}。 */
final class PillBoonEffect extends MobEffect {
    private static final int TICKS_PER_SECOND = 20;
    private final PillBoon boon;

    PillBoonEffect(PillBoon boon) {
        super(MobEffectCategory.BENEFICIAL, boon.color());
        this.boon = boon;
    }

    @Override
    public void onEffectStarted(LivingEntity entity, int amplifier) {
        if (boon == PillBoon.BREATH) {
            PillBoons.breathe(entity);
        }
    }

    @Override
    public void removeAttributeModifiers(AttributeMap attributes) {
        if (boon == PillBoon.BREATH) {
            PillBoons.stopBreathing(attributes);
        }
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return boon.everySecond() && duration % TICKS_PER_SECOND == 0;
    }

    @Override
    public boolean applyEffectTick(ServerLevel level, LivingEntity entity, int amplifier) {
        PillBoons.tick(entity, boon);
        return true;
    }
}
