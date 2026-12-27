package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewQuality;
import java.util.Optional;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.level.Level;

/**
 * 一颗丹：哪张丹方和什么品质都记在组件上，所以六张丹方共用这一个物品身份，名字和图标按丹方分开。
 * 服丹走公共饮食动作（原版吃的动作；公共饮食动作池做好以后换过去），吃完由 {@link PillEating} 结算。
 */
final class PillItem extends Item {
    static final String NAME_PREFIX = "pill.meridian_brewing.";
    /** 一颗丹含下去比吃一口饭快；1.2 秒是用户 12-18 定的。 */
    private static final float SWALLOW_SECONDS = 1.2F;

    /** 丹能吃：不看饱不饱，吃的动作和声音用公共饮食那一套。 */
    static Properties edible(Properties properties) {
        return properties.component(DataComponents.CONSUMABLE, Consumable.builder()
                .consumeSeconds(SWALLOW_SECONDS)
                .animation(ItemUseAnimation.EAT)
                .sound(SoundEvents.GENERIC_EAT)
                .hasConsumeParticles(false)
                .build());
    }

    PillItem(Properties properties) {
        super(properties);
    }

    static ItemStack create(String recipeId, BrewQuality quality, int count) {
        var stack = new ItemStack(AlchemyRegistry.PILL, count);
        stack.set(AlchemyRegistry.PILL_RECIPE, recipeId);
        stack.set(BrewingComponents.QUALITY, quality.componentValue());
        return stack;
    }

    static Optional<String> recipeId(ItemStack stack) {
        return Optional.ofNullable(stack.get(AlchemyRegistry.PILL_RECIPE));
    }

    @Override
    public Component getName(ItemStack stack) {
        // 没记丹方的（指令直接给的空丹）用物品本身的名字。
        return recipeId(stack).<Component>map(id -> Component.translatable(NAME_PREFIX + id))
                .orElseGet(() -> super.getName(stack));
    }

    @Override
    public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
        // 只有玩家服丹长身体（NPC 暂不）；丹方不认得、身体暂停或眼下吃不得时丹留在手里。
        if (level.isClientSide() || !(entity instanceof ServerPlayer player)) {
            return stack;
        }
        if (!PillEating.eat(player, stack)) {
            return stack;
        }
        return super.finishUsingItem(stack, level, entity);
    }
}
