package dev.kizuna.meridian.brewing.server;

import dev.kizuna.meridian.brewing.server.alchemy.PillSource;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.BiConsumer;

/**
 * 丹方掉落几率，在 {@code meridian-brewing.properties} 的 {@code pill.scroll_chance.*} 里，键名是 {@link PillSource#path()}。
 * 前四处的默认值是用户 12-18 定的；沼泽小屋和三种高级 Boss 是 12-26 加的初值，沉船和海底废墟是 12-27 加的初值。
 */
public record PillLootSettings(Map<PillSource, Double> chances) {
    public static final String PREFIX = "pill.scroll_chance.";

    public PillLootSettings {
        chances = Map.copyOf(chances);
        boolean valid = chances.keySet().containsAll(dropping())
                && chances.values().stream().allMatch(chance -> Double.isFinite(chance) && chance >= 0 && chance <= 1);
        if (!valid) {
            throw new IllegalArgumentException("炼药配置数值无效：" + PREFIX + "*（要在 0 到 1 之间）");
        }
    }

    /** 靠掉落的来路，配置里各有一个几率。 */
    public static List<PillSource> dropping() {
        return Arrays.stream(PillSource.values()).filter(source -> !source.tables().isEmpty()).toList();
    }

    public static PillLootSettings load(Path path) {
        return BrewConfig.load(path, "丹方掉落", PillLootSettings::read);
    }

    public static PillLootSettings read(Properties properties, BiConsumer<String, String> missing) {
        var chances = new EnumMap<PillSource, Double>(PillSource.class);
        for (PillSource source : dropping()) {
            chances.put(source, Double.parseDouble(BrewConfig.value(properties, PREFIX + source.path(), missing)));
        }
        return new PillLootSettings(chances);
    }

    public double chance(PillSource source) {
        return chances.get(source);
    }
}
