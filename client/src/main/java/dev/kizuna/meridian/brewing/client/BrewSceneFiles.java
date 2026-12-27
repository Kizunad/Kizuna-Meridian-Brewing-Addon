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
    static final Identifier CAULDRON_STEPS = id("brew/cauldron");
    /** 有示范的丹炉是哪几阶；一阶只是炉心坐在火上，没有示范。 */
    static final List<Integer> PILL_TIERS = List.of(2, 3);

    private BrewSceneFiles() {
        // 只有静态入口。
    }

    /** 某一阶药炉的炼法模板。 */
    static Identifier furnaceSteps(int tier) {
        return id("brew/tier" + tier);
    }

    static Identifier setup(int tier) {
        return id("setup/tier" + tier);
    }

    static Identifier pillSetup(int tier) {
        return id("setup/pill_tier" + tier);
    }

    static List<Identifier> all() {
        List<Identifier> ids = new ArrayList<>(List.of(CAULDRON_STEPS));
        for (int tier = 1; tier <= TIERS; tier++) {
            ids.add(furnaceSteps(tier));
            ids.add(setup(tier));
        }
        PILL_TIERS.forEach(tier -> ids.add(pillSetup(tier)));
        return ids;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(BrewingClient.MOD_ID, path);
    }
}
