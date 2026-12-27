package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;

/**
 * 丹丸和丹方悬浮说明里的几句。丹方只在服务端，客户端算不出来，所以进服和数据包重载时把拼好的句子发一份，
 * 和图鉴用的是 {@link PillTexts} 同一份。
 */
public final class PillNotes {
    private PillNotes() {
    }

    static void register() {
        PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
        ServerLifecycleEvents.SYNC_DATA_PACK_CONTENTS.register((player, joined) -> {
            if (ServerPlayNetworking.canSend(player, Payload.TYPE)) {
                ServerPlayNetworking.send(player, new Payload(notes(player.level().getServer())));
            }
        });
    }

    /** 每张丹方的说明：吃了加什么，再加炉阶和丹毒。 */
    static Map<String, List<Component>> notes(MinecraftServer server) {
        var notes = new HashMap<String, List<Component>>();
        PillRecipes.all(server).forEach((id, recipe) -> {
            List<Component> lines = new ArrayList<>(PillTexts.effects(recipe));
            lines.add(PillTexts.furnace(recipe));
            lines.add(PillTexts.toxin(recipe));
            notes.put(id, List.copyOf(lines));
        });
        return Map.copyOf(notes);
    }

    /** 这件是丹丸或丹方时，按它记的丹方取说明；别的物品、认不出的丹方是空表。 */
    public static List<Component> of(ItemStack stack, Map<String, List<Component>> notes) {
        if (!stack.is(AlchemyRegistry.PILL) && !stack.is(AlchemyRegistry.PILL_SCROLL)) {
            return List.of();
        }
        return PillItem.recipeId(stack).map(id -> notes.getOrDefault(id, List.of())).orElse(List.of());
    }

    /** 丹方 ID 到说明各行。 */
    public record Payload(Map<String, List<Component>> notes) implements CustomPacketPayload {
        public static final Type<Payload> TYPE =
                new Type<>(Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, "pill_notes"));
        static final StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC = StreamCodec.composite(
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.STRING_UTF8,
                        ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list())),
                payload -> new HashMap<>(payload.notes()), Payload::new);

        @Override
        public Type<Payload> type() {
            return TYPE;
        }
    }
}
