package dev.kizuna.meridian.brewing.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;

/**
 * 本模组用到的示范文件名。集中在这里，单测按这份清单核对每一段都打进了资源。
 *
 * <p>目录名不要用 build、run、out、logs：仓根的 .gitignore 会把这些目录整个吞掉，文件进不了仓库。
 */
final class BrewSceneFiles {
    /** 药炉一共几阶。 */
    static final int TIERS = 3;
    static final Identifier FURNACE_STEPS = id("brew/furnace");
    static final Identifier CAULDRON_STEPS = id("brew/cauldron");
    /** 二阶丹炉的搭法；一阶丹炉只是炉心坐在火上，三阶还没有搭好的样子，都没有示范。 */
    static final Identifier PILL_TIER_TWO = id("setup/pill_tier2");

    private BrewSceneFiles() {
        // 只有静态入口。
    }

    static Identifier setup(int tier) {
        return id("setup/tier" + tier);
    }

    static List<Identifier> all() {
        List<Identifier> ids = new ArrayList<>(List.of(FURNACE_STEPS, CAULDRON_STEPS));
        for (int tier = 1; tier <= TIERS; tier++) {
            ids.add(setup(tier));
        }
        ids.add(PILL_TIER_TWO);
        return ids;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(BrewingClient.MOD_ID, path);
    }
}
