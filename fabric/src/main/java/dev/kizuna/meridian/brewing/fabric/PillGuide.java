package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import dev.kizuna.meridian.brewing.server.BrewElixirSettings;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.ConfirmationDialog;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.action.StaticAction;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.ItemBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStackTemplate;

/**
 * 图鉴的「丹药」一节：炼药图鉴页底下的「丹药」按钮点开，服务端照眼下的丹方数据现拼一页发回去。
 * 没学会的丹也列；页面是原版对话框，新旧两套界面都从暂停菜单进，看到的是同一页。
 */
public final class PillGuide {
    /** 图鉴页「丹药」按钮带的动作。 */
    static final Identifier ACTION = Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, "pill_guide");
    private static final ResourceKey<Dialog> HERBS = ResourceKey.create(Registries.DIALOG,
            Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, "herbs_guide"));
    private static final String PREFIX = "guide.meridian_brewing.pills.";
    private static final int TEXT_WIDTH = 300;
    private static final int ICON_SIZE = 16;
    private static final int BUTTON_WIDTH = 150;

    private PillGuide() {
    }

    /** 对话框按钮点进来：是「丹药」就发那一页，别的动作原样交回去。 */
    public static boolean clicked(ServerPlayer player, ServerboundCustomClickActionPacket packet) {
        if (!packet.id().equals(ACTION)) {
            return false;
        }
        player.openDialog(Holder.direct(page(player)));
        return true;
    }

    static Dialog page(ServerPlayer player) {
        Map<String, PillRecipe> recipes = PillRecipes.all(player.level().getServer());
        Set<String> known = BrewBodyHost.observe(player).found()
                .<Set<String>>map(binding -> PillKnowledge.read(binding.body())).orElse(Set.of());
        List<DialogBody> body = new ArrayList<>();
        body.add(new PlainMessage(toxinRule(), TEXT_WIDTH));
        // 一种丹一行；同一种丹的另一张丹方不另起一行，写在原丹那一行底下。
        for (String id : PillOrder.sort(recipes.keySet())) {
            if (!recipes.get(id).alternative()) {
                body.add(entry(recipes.get(id), alternatives(recipes, id), known));
            }
        }
        var common = new CommonDialogData(Component.translatable(PREFIX + "title"), Optional.empty(), true, true,
                DialogAction.CLOSE, List.copyOf(body), List.of());
        Holder<Dialog> herbs = player.registryAccess().lookupOrThrow(Registries.DIALOG).getOrThrow(HERBS);
        return new ConfirmationDialog(common,
                button(Component.translatable(PREFIX + "back"),
                        Optional.of(new StaticAction(new ClickEvent.ShowDialog(herbs)))),
                button(Component.translatable("gui.done"), Optional.empty()));
    }

    private static ActionButton button(Component label, Optional<StaticAction> action) {
        return new ActionButton(new CommonButtonData(label, BUTTON_WIDTH), action.map(value -> value));
    }

    /** 开头那段讲丹毒怎么算，数字从丹毒设置里取。 */
    static Component toxinRule() {
        BrewElixirSettings settings = BrewElixirs.settings();
        return Component.translatable(PREFIX + "note", PillTexts.number(settings.toxinSeconds()),
                PillTexts.number(settings.repeatFactor() * 100) + "%", settings.maxToxinLevel());
    }

    private static List<PillRecipe> alternatives(Map<String, PillRecipe> recipes, String pill) {
        return PillOrder.sort(recipes.keySet()).stream().map(recipes::get)
                .filter(recipe -> recipe.alternative() && recipe.pill().equals(pill)).toList();
    }

    private static Component learned(Set<String> known, PillRecipe recipe) {
        boolean knows = known.contains(recipe.id());
        return Component.translatable(PREFIX + (knows ? "known" : "unknown"))
                .withStyle(knows ? ChatFormatting.GREEN : ChatFormatting.GRAY);
    }

    private static DialogBody entry(PillRecipe recipe, List<PillRecipe> alternatives, Set<String> known) {
        String key = PillItem.NAME_PREFIX + recipe.id();
        MutableComponent text = Component.empty()
                .append(Component.translatable(key).withStyle(ChatFormatting.GOLD))
                .append(" ")
                .append(learned(known, recipe));
        // 数据包另加的丹没写介绍时这一行空着，不露出语言键。
        text.append("\n").append(Component.translatableWithFallback(key + ".description", "")
                .withStyle(ChatFormatting.GRAY));
        PillTexts.effects(recipe).forEach(line -> text.append("\n").append(line));
        text.append("\n").append(PillTexts.furnace(recipe));
        text.append("\n").append(PillTexts.toxin(recipe));
        text.append("\n").append(PillTexts.sources(recipe));
        for (PillRecipe other : alternatives) {
            text.append("\n").append(Component.translatable(PREFIX + "alternative",
                            Component.translatable(PillItem.NAME_PREFIX + other.id())).withStyle(ChatFormatting.GOLD))
                    .append(" ").append(learned(known, other));
            text.append("\n").append(PillTexts.furnace(other));
            text.append("\n").append(PillTexts.sources(other));
        }
        var pill = PillItem.create(recipe.id(), BrewQuality.COMMON, 1);
        return new ItemBody(ItemStackTemplate.fromNonEmptyStack(pill),
                Optional.of(new PlainMessage(text, TEXT_WIDTH)), false, false, ICON_SIZE, ICON_SIZE);
    }
}
