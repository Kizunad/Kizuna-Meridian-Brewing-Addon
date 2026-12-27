package dev.kizuna.meridian.brewing.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import dev.kizuna.meridian.brewing.server.PillLootSettings;
import dev.kizuna.meridian.brewing.server.alchemy.PillSource;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.functions.LootItemConditionalFunction;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemKilledByPlayerCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceCondition;

/**
 * 丹方从哪来：每张丹方在数据里写自己的来路（{@link PillSource}），抽中一张时才从写了这处来路的丹方里等权挑一张，
 * 所以数据包加、改丹方不用动这里。几率在配置 {@code pill.scroll_chance.*}。
 * 只往原版和模组自带的表加池，数据包替换过的表不动。
 */
final class PillLoot {
    private static final Identifier FUNCTION_ID =
            Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, "pill_scroll_from");
    private static PillLootSettings settings;

    private PillLoot() {
    }

    /** 写了这处来路的丹方，次序固定。 */
    static List<String> recipes(MinecraftServer server, PillSource source) {
        return PillOrder.sort(PillRecipes.all(server).values().stream()
                .filter(recipe -> recipe.sources().contains(source)).map(recipe -> recipe.id()).toList());
    }

    static void register() {
        Registry.register(BuiltInRegistries.LOOT_FUNCTION_TYPE, FUNCTION_ID, ScrollFrom.CODEC);
        LootTableEvents.MODIFY.register((key, table, origin, registries) -> {
            if (!origin.isBuiltin()) {
                return;
            }
            String id = key.identifier().toString();
            for (PillSource source : PillLootSettings.dropping()) {
                if (source.tables().contains(id)) {
                    table.withPool(pool(source));
                }
            }
        });
    }

    private static LootPool.Builder pool(PillSource source) {
        LootPool.Builder pool = LootPool.lootPool();
        if (source.entity()) {
            pool.when(LootItemKilledByPlayerCondition.killedByPlayer());
        }
        pool.when(LootItemRandomChanceCondition.randomChance((float) settings().chance(source)));
        if (source == PillSource.WITCH) {
            pool.when(() -> BrewingLoot.CultivatorCondition.INSTANCE);
        }
        return pool.add(LootItem.lootTableItem(AlchemyRegistry.PILL_SCROLL).apply(ScrollFrom.of(source)));
    }

    private static PillLootSettings settings() {
        // 第一次载入战利品表时才读：那时配置文件已由档位配置装好。
        if (settings == null) {
            Path config = FabricLoader.getInstance().getConfigDir().resolve("meridian-brewing.properties");
            settings = PillLootSettings.load(config);
        }
        return settings;
    }

    /** 战利品函数：给丹方纸挑一张写了这处来路的丹方；一张都没有时什么也不出。 */
    static final class ScrollFrom extends LootItemConditionalFunction {
        static final MapCodec<ScrollFrom> CODEC = RecordCodecBuilder.mapCodec(instance -> commonFields(instance)
                .and(Codec.STRING.comapFlatMap(ScrollFrom::source, PillSource::path).fieldOf("source")
                        .forGetter(function -> function.source))
                .apply(instance, ScrollFrom::new));
        private final PillSource source;

        private ScrollFrom(List<LootItemCondition> conditions, PillSource source) {
            super(conditions);
            this.source = source;
        }

        private static DataResult<PillSource> source(String path) {
            // 数据包写错来路时报成数据错误，不让载入崩掉。
            try {
                return DataResult.success(PillSource.of(path));
            } catch (IllegalArgumentException unknown) {
                return DataResult.error(unknown::getMessage);
            }
        }

        static LootItemConditionalFunction.Builder<?> of(PillSource source) {
            return simpleBuilder(conditions -> new ScrollFrom(conditions, source));
        }

        @Override
        public MapCodec<ScrollFrom> codec() {
            return CODEC;
        }

        @Override
        protected ItemStack run(ItemStack stack, LootContext context) {
            List<String> recipes = recipes(context.getLevel().getServer(), source);
            if (recipes.isEmpty()) {
                return ItemStack.EMPTY;
            }
            stack.set(AlchemyRegistry.PILL_RECIPE, recipes.get(context.getRandom().nextInt(recipes.size())));
            return stack;
        }
    }
}
