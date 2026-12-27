package dev.kizuna.meridian.brewing.server.alchemy;

import java.util.List;
import java.util.Locale;

/**
 * 丹方从哪里来，丹方数据的 {@code sources} 写这里的名字（小写）。
 * 掉落按 {@link #tables()} 往原版或本仓的战利品表加池；药铺没有表，由商人附属的货单出售。
 */
public enum PillSource {
    APOTHECARY,
    WITCH_HUT("meridian_brewing:chests/witch_hut"),
    STRONGHOLD_LIBRARY("minecraft:chests/stronghold_library"),
    JUNGLE_TEMPLE("minecraft:chests/jungle_temple"),
    DESERT_PYRAMID("minecraft:chests/desert_pyramid"),
    SHIPWRECK("minecraft:chests/shipwreck_treasure"),
    OCEAN_RUIN("minecraft:chests/underwater_ruin_big", "minecraft:chests/underwater_ruin_small"),
    WITCH("minecraft:entities/witch"),
    BOSS("minecraft:entities/wither", "minecraft:entities/warden", "minecraft:entities/elder_guardian");

    private final List<String> tables;

    PillSource(String... tables) {
        this.tables = List.of(tables);
    }

    /** 数据文件、配置和语言键里的名字。 */
    public String path() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** 往哪几张战利品表里加；空表示不靠掉落。 */
    public List<String> tables() {
        return tables;
    }

    /** 这几张表是不是生物掉落（箱子不看是谁打死的）。 */
    public boolean entity() {
        return this == WITCH || this == BOSS;
    }

    public static PillSource of(String path) {
        for (PillSource source : values()) {
            if (source.path().equals(path)) {
                return source;
            }
        }
        throw new IllegalArgumentException("不认得的丹方来路：" + path);
    }
}
