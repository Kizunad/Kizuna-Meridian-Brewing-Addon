package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.PillLootSettings;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.loot.v3.LootTableEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.functions.SetComponentsFunction;
import net.minecraft.world.level.storage.loot.predicates.LootItemKilledByPlayerCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemRandomChanceCondition;

/**
 * 丹方从哪来：几处原版遗迹箱子各有几率出一张，修炼者女巫被玩家打死时也有小几率掉；六张丹方等权抽一张。
 * 几率在配置 {@code pill.scroll_chance.*}，默认值是用户 12-18 定的。只往原版自带的表加池，数据包替换过的表不动。
 */
final class PillLoot {
    private static final String CHESTS = "chests/";
    /** 掉落里出现的丹方：本仓自带的六张。数据包另加的丹方要自己配来源。 */
    private static final List<String> RECIPES = List.of("peiyuan", "tiegu", "tiebi", "zhuangjin", "yangxin", "gushen");
    private static PillLootSettings settings;

    private PillLoot() {
    }

    static List<String> recipes() {
        return RECIPES;
    }

    static void register() {
        LootTableEvents.MODIFY.register((key, table, source, registries) -> {
            if (!source.isBuiltin() || !key.identifier().getNamespace().equals(Identifier.DEFAULT_NAMESPACE)) {
                return;
            }
            String path = key.identifier().getPath();
            if (path.startsWith(CHESTS) && PillLootSettings.CHEST_SOURCES.contains(path.substring(CHESTS.length()))) {
                double chance = settings().chance(path.substring(CHESTS.length()));
                table.withPool(scrolls(LootPool.lootPool().when(LootItemRandomChanceCondition.randomChance((float) chance))));
            } else if (key.identifier().equals(BrewingLoot.WITCH_TABLE)) {
                double chance = settings().chance(PillLootSettings.WITCH);
                table.withPool(scrolls(LootPool.lootPool()
                        .when(LootItemKilledByPlayerCondition.killedByPlayer())
                        .when(LootItemRandomChanceCondition.randomChance((float) chance))
                        .when(() -> BrewingLoot.CultivatorCondition.INSTANCE)));
            }
        });
    }

    private static PillLootSettings settings() {
        // 第一次载入战利品表时才读：那时配置文件已由档位配置装好。
        if (settings == null) {
            Path config = FabricLoader.getInstance().getConfigDir().resolve("meridian-brewing.properties");
            settings = PillLootSettings.load(config);
        }
        return settings;
    }

    private static LootPool.Builder scrolls(LootPool.Builder pool) {
        for (String recipe : RECIPES) {
            pool.add(LootItem.lootTableItem(AlchemyRegistry.PILL_SCROLL)
                    .apply(SetComponentsFunction.setComponent(AlchemyRegistry.PILL_RECIPE, recipe)));
        }
        return pool;
    }
}
