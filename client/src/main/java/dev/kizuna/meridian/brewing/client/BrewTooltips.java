package dev.kizuna.meridian.brewing.client;

import dev.kizuna.meridian.brewing.fabric.BrewTooltipLines;
import dev.kizuna.meridian.brewing.fabric.PillNotes;
import dev.kizuna.meridian.brewing.fabric.PreparedIngredientItem;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;

/** 把巫药的品质和药效、炮制药材的天数、丹丸和丹方的功效插在物品名下面。 */
final class BrewTooltips {
    private static final int BELOW_NAME = 1;
    /** 丹的一句功效可能很长，悬浮说明自己不折行，按这个宽度折。 */
    private static final int PILL_LINE_WIDTH = 220;
    /** 服务端发来的各丹方说明，离开服务器就清掉。 */
    private static Map<String, List<Component>> pillNotes = Map.of();

    private BrewTooltips() {
    }

    static void register() {
        ClientPlayNetworking.registerGlobalReceiver(PillNotes.Payload.TYPE,
                (payload, context) -> pillNotes = Map.copyOf(payload.notes()));
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> pillNotes = Map.of());
        ItemTooltipCallback.EVENT.register((stack, context, flag, lines) -> {
            List<Component> brewLines = BrewTooltipLines.lines(stack);
            if (!brewLines.isEmpty()) {
                lines.addAll(Math.min(BELOW_NAME, lines.size()), brewLines);
            }
            List<Component> pill = new ArrayList<>();
            PillNotes.of(stack, pillNotes).forEach(line -> pill.addAll(wrap(line)));
            lines.addAll(Math.min(BELOW_NAME, lines.size()), pill);
            // 炮制药材的天数要对着现在的游戏日算；还没进世界时不写。
            var level = Minecraft.getInstance().level;
            if (level != null) {
                List<Component> prepared = BrewTooltipLines.preparedLines(stack, PreparedIngredientItem.gameDay(level));
                lines.addAll(Math.min(BELOW_NAME, lines.size()), prepared);
            }
        });
    }

    private static List<Component> wrap(Component line) {
        return Minecraft.getInstance().font.getSplitter().splitLines(line, PILL_LINE_WIDTH, Style.EMPTY).stream()
                .map(BrewTooltips::plain).toList();
    }

    private static Component plain(FormattedText text) {
        // 折开的是带样式的片段，这几句本来就没有样式，拼回一行灰字。
        var joined = new StringBuilder();
        text.visit(part -> {
            joined.append(part);
            return Optional.empty();
        });
        return Component.literal(joined.toString()).withStyle(ChatFormatting.GRAY);
    }
}
