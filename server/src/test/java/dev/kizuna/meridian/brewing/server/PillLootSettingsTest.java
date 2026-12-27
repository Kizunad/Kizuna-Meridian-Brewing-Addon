package dev.kizuna.meridian.brewing.server;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import dev.kizuna.meridian.brewing.server.alchemy.PillSource;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import org.junit.Test;

public class PillLootSettingsTest {
    @Test
    public void defaultsCoverEverySource() throws IOException {
        // 默认配置里靠掉落的来源都有，定下的值照写。
        PillLootSettings settings = PillLootSettings.read(defaults(), (key, fallback) -> {
            throw new AssertionError("默认配置缺 " + key);
        });
        assertEquals(0.25, settings.chance(PillSource.STRONGHOLD_LIBRARY), 1e-12);
        assertEquals(0.15, settings.chance(PillSource.JUNGLE_TEMPLE), 1e-12);
        assertEquals(0.10, settings.chance(PillSource.DESERT_PYRAMID), 1e-12);
        assertEquals(0.05, settings.chance(PillSource.WITCH), 1e-12);
        assertEquals(0.30, settings.chance(PillSource.WITCH_HUT), 1e-12);
        assertEquals(0.30, settings.chance(PillSource.BOSS), 1e-12);
        assertEquals(0.25, settings.chance(PillSource.SHIPWRECK), 1e-12);
        assertEquals(0.10, settings.chance(PillSource.OCEAN_RUIN), 1e-12);
    }

    @Test
    public void missingKeyFallsBackAndOutOfRangeFails() throws IOException {
        // 旧配置缺键：用默认值并报一次；几率超过 1 直接拒绝。
        Properties old = defaults();
        old.remove("pill.scroll_chance.witch");
        List<String> reported = new ArrayList<>();
        PillLootSettings settings = PillLootSettings.read(old, (key, fallback) -> reported.add(key));
        assertEquals(List.of("pill.scroll_chance.witch"), reported);
        assertEquals(0.05, settings.chance(PillSource.WITCH), 1e-12);

        Properties wrong = defaults();
        wrong.setProperty("pill.scroll_chance.jungle_temple", "1.5");
        assertThrows(IllegalArgumentException.class, () -> PillLootSettings.read(wrong, (key, fallback) -> { }));
    }

    private static Properties defaults() throws IOException {
        try (InputStream input = PillLootSettingsTest.class.getResourceAsStream("/meridian-brewing.properties")) {
            var properties = new Properties();
            properties.load(input);
            return properties;
        }
    }
}
