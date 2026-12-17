package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.Optional;
import java.util.TreeSet;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/**
 * 丹方：一张纸记一张丹方（组件 {@link AlchemyRegistry#PILL_RECIPE}），读了记进身体的丹方账本，纸不消耗。
 * 和药方羊皮纸分开：药方账本是枚举位图，丹方来自数据包，按 ID 记。
 */
final class PillScrollItem extends Item {
    static final String MESSAGE = "message.meridian_brewing.alchemy.scroll.";

    PillScrollItem(Properties properties) {
        super(properties);
    }

    static ItemStack stack(String recipeId) {
        var stack = new ItemStack(AlchemyRegistry.PILL_SCROLL);
        stack.set(AlchemyRegistry.PILL_RECIPE, recipeId);
        return stack;
    }

    static Optional<String> recipeId(ItemStack stack) {
        return Optional.ofNullable(stack.get(AlchemyRegistry.PILL_RECIPE));
    }

    @Override
    public Component getName(ItemStack stack) {
        // 「丹方：培元丹」；没记丹方的用物品本身的名字。
        return recipeId(stack).<Component>map(id -> Component.translatable(
                        "item.meridian_brewing.pill_scroll.named", Component.translatable(PillItem.NAME_PREFIX + id)))
                .orElseGet(() -> super.getName(stack));
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide() && player instanceof ServerPlayer reader) {
            reader.sendOverlayMessage(read(reader, player.getItemInHand(hand)));
        }
        return InteractionResult.SUCCESS;
    }

    /** 读一张丹方：认不出、身体暂停或不在、已经会了都只提示，不写身体。 */
    static Component read(ServerPlayer reader, ItemStack stack) {
        Optional<String> id = recipeId(stack)
                .filter(recipe -> PillRecipes.find(reader.level().getServer(), recipe).isPresent());
        if (id.isEmpty()) {
            return Component.translatable(MESSAGE + "illegible");
        }
        Component name = Component.translatable(PillItem.NAME_PREFIX + id.orElseThrow());
        BrewBodyHost.Observation observed = BrewBodyHost.observe(reader);
        if (observed.presence() == BrewBodyHost.Presence.PAUSED) {
            return Component.translatable(MESSAGE + "body_paused");
        }
        if (observed.presence() != BrewBodyHost.Presence.BOUND) {
            return Component.translatable(MESSAGE + "no_body");
        }
        BrewBodyHost.Binding binding = observed.found().orElseThrow();
        var known = new TreeSet<>(PillKnowledge.read(binding.body()));
        if (!known.add(id.orElseThrow())) {
            return Component.translatable(MESSAGE + "already_known", name);
        }
        var activity = BodyActivity.newBuilder();
        PillKnowledge.write(activity, known);
        BrewBodyHost.activity(binding, activity.build());
        return Component.translatable(MESSAGE + "learned", name);
    }
}
