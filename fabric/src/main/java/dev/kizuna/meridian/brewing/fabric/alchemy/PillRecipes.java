package dev.kizuna.meridian.brewing.fabric.alchemy;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import java.io.IOException;
import java.io.Reader;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 数据包里的丹方，按 ID 排好；数据包重载后下次读时重建。只认本模组命名空间。坏丹方只记日志跳过，不让游戏崩。 */
public final class PillRecipes {
    private static final Logger LOGGER = LoggerFactory.getLogger("meridian_brewing/pill_recipe");
    static final String NAMESPACE = "meridian_brewing";
    static final String DIRECTORY = "pill_recipe";
    private static Map<String, PillRecipe> cached;

    private PillRecipes() {
    }

    static void register() {
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (success) {
                cached = null;
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> cached = null);
    }

    public static Map<String, PillRecipe> all(MinecraftServer server) {
        if (cached == null) {
            var recipes = new TreeMap<String, PillRecipe>();
            var alternatives = new TreeMap<String, JsonObject>();
            var files = server.getResourceManager().listResources(DIRECTORY,
                    file -> file.getNamespace().equals(NAMESPACE) && file.getPath().endsWith(".json"));
            for (var entry : files.entrySet()) {
                String id = idOf(entry.getKey().getPath());
                try (Reader reader = entry.getValue().openAsReader()) {
                    JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                    if (PillRecipeJson.originalOf(json).isPresent()) {
                        alternatives.put(id, json);
                    } else {
                        recipes.put(id, PillRecipeJson.parse(id, json));
                    }
                } catch (IOException | RuntimeException failure) {
                    LOGGER.warn("跳过读不了的丹方 {}", entry.getKey(), failure);
                }
            }
            addAlternatives(recipes, alternatives);
            cached = Map.copyOf(recipes);
        }
        return cached;
    }

    /** 同一种丹的另一张丹方要等原丹都读完再接；原丹没有的、主药和别的丹方撞了的跳过。 */
    static void addAlternatives(Map<String, PillRecipe> recipes, Map<String, JsonObject> alternatives) {
        var taken = new HashSet<Set<String>>();
        recipes.values().forEach(recipe -> taken.add(Set.copyOf(recipe.primaries())));
        alternatives.forEach((id, json) -> {
            try {
                String pill = PillRecipeJson.originalOf(json).orElseThrow();
                PillRecipe original = recipes.get(pill);
                if (original == null) {
                    throw new IllegalArgumentException("没有这种丹：" + pill);
                }
                PillRecipe recipe = PillRecipeJson.parseAlternative(id, json, original);
                // 起火按主药认丹方，两张一样就分不出炼的是哪张。
                if (!taken.add(Set.copyOf(recipe.primaries()))) {
                    throw new IllegalArgumentException("主药和别的丹方一样");
                }
                recipes.put(id, recipe);
            } catch (RuntimeException failure) {
                LOGGER.warn("跳过读不了的另一张丹方 {}", id, failure);
            }
        });
    }

    public static Optional<PillRecipe> find(MinecraftServer server, String id) {
        return Optional.ofNullable(all(server).get(id));
    }

    static String idOf(String path) {
        return path.substring(DIRECTORY.length() + 1, path.length() - ".json".length());
    }
}
