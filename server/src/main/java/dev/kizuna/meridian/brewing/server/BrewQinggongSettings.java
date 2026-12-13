package dev.kizuna.meridian.brewing.server;

import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.function.BiConsumer;

/** 轻身散四档品质各给「轻功」状态多少秒；在 {@code meridian-brewing.properties} 的 {@code qinggong.duration_seconds.*} 里。 */
public record BrewQinggongSettings(Map<BrewQuality, Double> durationSeconds) {
    private static final String DURATION = "qinggong.duration_seconds.";

    public BrewQinggongSettings {
        // 四档都要有、都是有限正数。
        durationSeconds = Map.copyOf(durationSeconds);
        boolean valid = durationSeconds.size() == BrewQuality.values().length
                && durationSeconds.values().stream().allMatch(seconds -> Double.isFinite(seconds) && seconds > 0);
        if (!valid) {
            throw new IllegalArgumentException("炼药配置数值无效：qinggong.duration_seconds.*");
        }
    }

    public static BrewQinggongSettings load(Path path) {
        // 与其他炼药规则共用配置文件及缺键提示。
        return BrewConfig.load(path, "轻身散", BrewQinggongSettings::read);
    }

    public static BrewQinggongSettings read(Properties properties, BiConsumer<String, String> missing) {
        // 有键就按键读，缺键交给调用方提示，值取默认资源。
        var seconds = new EnumMap<BrewQuality, Double>(BrewQuality.class);
        for (BrewQuality quality : BrewQuality.values()) {
            String key = DURATION + quality.name().toLowerCase(Locale.ROOT);
            seconds.put(quality, Double.parseDouble(BrewConfig.value(properties, key, missing)));
        }
        return new BrewQinggongSettings(seconds);
    }

    public double seconds(BrewQuality quality) {
        // 品质越好越久。
        return durationSeconds.get(quality);
    }
}
