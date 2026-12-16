package dev.kizuna.meridian.brewing.fabric.alchemy;

import com.google.gson.JsonParser;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import java.io.IOException;
import java.io.Reader;
import java.util.Map;
import java.util.Optional;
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
            var files = server.getResourceManager().listResources(DIRECTORY,
                    file -> file.getNamespace().equals(NAMESPACE) && file.getPath().endsWith(".json"));
            for (var entry : files.entrySet()) {
                String id = idOf(entry.getKey().getPath());
                try (Reader reader = entry.getValue().openAsReader()) {
                    recipes.put(id, PillRecipeJson.parse(id, JsonParser.parseReader(reader).getAsJsonObject()));
                } catch (IOException | RuntimeException failure) {
                    LOGGER.warn("跳过读不了的丹方 {}", entry.getKey(), failure);
                }
            }
            cached = Map.copyOf(recipes);
        }
        return cached;
    }

    public static Optional<PillRecipe> find(MinecraftServer server, String id) {
        return Optional.ofNullable(all(server).get(id));
    }

    static String idOf(String path) {
        return path.substring(DIRECTORY.length() + 1, path.length() - ".json".length());
    }
}
