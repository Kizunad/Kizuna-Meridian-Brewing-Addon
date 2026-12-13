package dev.kizuna.meridian.brewing.server;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Properties;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** 0.1.0 导出的旧配置没有轻身散的四个时长键：照常读得进来，取随包默认值。 */
public class BrewQinggongSettingsTest {
    @Test
    public void legacyFileWithoutDurationKeysUsesBundledDefaults() throws IOException {
        // 从随包默认值里删掉四个键当旧文件，读出来要和默认值一样，四个键各报一次。
        var bundled = new Properties();
        try (InputStream input = BrewQinggongSettingsTest.class.getResourceAsStream("/meridian-brewing.properties")) {
            bundled.load(input);
        }
        var legacy = new Properties();
        legacy.putAll(bundled);
        legacy.keySet().removeIf(key -> key.toString().startsWith("qinggong."));
        var missing = new ArrayList<String>();

        var settings = BrewQinggongSettings.read(legacy, (key, fallback) -> missing.add(key));

        assertEquals(BrewQinggongSettings.read(bundled, (key, fallback) -> { }), settings);
        assertEquals(BrewQuality.values().length, missing.size());
    }
}
