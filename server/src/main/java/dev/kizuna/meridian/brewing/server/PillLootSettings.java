package dev.kizuna.meridian.brewing.server;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.BiConsumer;

/**
 * 丹方掉落几率，在 {@code meridian-brewing.properties} 的 {@code pill.scroll_chance.*} 里，默认值是用户 12-18 定的。
 * 键名是来源：{@link #CHEST_SOURCES} 里的原版箱子表路径（去掉 {@code chests/}），加修炼者女巫 {@code witch}。
 */
public record PillLootSettings(Map<String, Double> chances) {
    public static final String PREFIX = "pill.scroll_chance.";
    public static final List<String> CHEST_SOURCES = List.of("stronghold_library", "jungle_temple", "desert_pyramid");
    public static final String WITCH = "witch";

    public PillLootSettings {
        chances = Map.copyOf(chances);
        boolean valid = chances.keySet().containsAll(CHEST_SOURCES) && chances.containsKey(WITCH)
                && chances.values().stream().allMatch(chance -> Double.isFinite(chance) && chance >= 0 && chance <= 1);
        if (!valid) {
            throw new IllegalArgumentException("炼药配置数值无效：" + PREFIX + "*（要在 0 到 1 之间）");
        }
    }

    public static PillLootSettings load(Path path) {
        return BrewConfig.load(path, "丹方掉落", PillLootSettings::read);
    }

    public static PillLootSettings read(Properties properties, BiConsumer<String, String> missing) {
        var chances = new LinkedHashMap<String, Double>();
        for (String source : CHEST_SOURCES) {
            chances.put(source, Double.parseDouble(BrewConfig.value(properties, PREFIX + source, missing)));
        }
        chances.put(WITCH, Double.parseDouble(BrewConfig.value(properties, PREFIX + WITCH, missing)));
        return new PillLootSettings(chances);
    }

    public double chance(String source) {
        return chances.get(source);
    }
}
