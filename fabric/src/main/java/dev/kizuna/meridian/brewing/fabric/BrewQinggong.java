package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewPotency;
import dev.kizuna.meridian.brewing.server.BrewQinggongSettings;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.qinggong.QinggongEffects;
import java.nio.file.Path;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;

/** 轻身散：喝下得轻功附属的「轻功」状态。状态本身与按键、体力都在轻功附属，这里只管给多久。 */
final class BrewQinggong {
    private static final int TICKS_PER_SECOND = 20;
    private static BrewQinggongSettings settings;

    private BrewQinggong() {
        // 只有静态入口，持续时间从炼药配置读。
    }

    static void initialize(Path config) {
        // 与其他药共用一次配置加载。
        settings = BrewQinggongSettings.load(config);
    }

    static BrewQinggongSettings settings() {
        // 接线顺序错误必须显式失败，不能用另一份默认状态。
        if (settings == null) {
            throw new IllegalStateException("轻身散配置还没有加载");
        }
        return settings;
    }

    static void drink(LivingEntity target, BrewQuality quality, BrewPotency potency) {
        // 持续时间 = 配置按品质给的秒数 × 功法持续倍率。再喝一份是刷新到更长的那个，不叠加。
        double seconds = settings().seconds(quality) * potency.duration();
        int ticks = Math.max(1, (int) Math.ceil(seconds * TICKS_PER_SECOND));
        MobEffectInstance current = target.getEffect(QinggongEffects.qinggong());
        if (current != null && current.getDuration() >= ticks) {
            return;
        }
        target.addEffect(new MobEffectInstance(QinggongEffects.qinggong(), ticks, 0,
                false /* ambient */, false /* showParticles */, true /* showIcon */));
    }
}
