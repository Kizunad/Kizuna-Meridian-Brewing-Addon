package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.alchemy.PillEffect;
import dev.kizuna.meridian.brewing.server.alchemy.PillGrowth;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import dev.kizuna.meridian.brewing.server.alchemy.PillSource;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.GrowthSource;
import dev.kizuna.meridian.human.server.HumanGrowthRules;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

/**
 * 「吃了加什么」这几句，从丹方数据拼出来：图鉴、丹丸和丹方的悬浮说明用的是同一份，数据一改都跟着变。
 * 一颗里数值相同的部位并成一句，左右成对的不分开写；上限取丹方写的和成长账许丹药给的两者里小的那个。
 */
public final class PillTexts {
    private static final String PREFIX = "pill_effect.meridian_brewing.";
    private static final int DECIMALS = 2;
    private static final int PERCENT = 100;
    private static final String LEFT = "left_";
    private static final String RIGHT = "right_";
    private static final List<String> LIMBS =
            List.of("upper_arm", "forearm", "hand", "thigh", "lower_leg", "foot");
    private static final List<Region> PART_REGIONS = List.of(
            new Region("whole_body", union(List.of("head", "neck", "chest", "abdomen", "pelvis"), sides(LIMBS))),
            new Region("arms", sides(List.of("upper_arm", "forearm", "hand"))),
            new Region("legs", sides(List.of("thigh", "lower_leg", "foot"))));
    private static final List<Region> MUSCLE_REGIONS = List.of(
            new Region("arm_muscles", sides(List.of("biceps_brachii", "triceps_brachii", "brachioradialis"))),
            new Region("leg_muscles", sides(List.of("gluteus_maximus", "rectus_femoris", "gastrocnemius"))));

    private PillTexts() {
    }

    /** 几个对象凑齐了就用一个总称。 */
    private record Region(String key, Set<String> members) {
    }

    /** 数值和项目都一样的成长并成一句。 */
    private record Same(String kind, String stat, double amount, double cap) {
    }

    /** 这张丹方吃了加什么，一句一行。 */
    public static List<Component> effects(PillRecipe recipe) {
        var groups = new LinkedHashMap<Same, Set<String>>();
        for (PillGrowth growth : recipe.growth()) {
            double cap = Math.min(growth.recipeCap(), pillCap(growth.target()));
            groups.computeIfAbsent(same(growth, cap), key -> new LinkedHashSet<>()).add(id(growth.target()));
        }
        List<Component> lines = new ArrayList<>();
        groups.forEach((same, ids) -> lines.add(Component.translatable(
                PREFIX + (ids.size() == 1 ? "growth_one" : "growth_each"), targets(same.kind(), ids),
                Component.translatable(PREFIX + "stat." + same.stat()), amount(same.kind(), same.amount()),
                amount(same.kind(), same.cap()))));
        recipe.effects().forEach(effect -> lines.add(boon(effect)));
        return List.copyOf(lines);
    }

    /** 一项药效一句，数字都从丹方来。 */
    private static Component boon(PillEffect effect) {
        String key = PREFIX + "boon.";
        return switch (effect) {
            case PillEffect.OxygenBonus oxygen -> Component.translatable(key + "oxygen_bonus",
                    number(oxygen.seconds()), number(1 + oxygen.bonus()));
            case PillEffect.CureAndWard ward -> Component.translatable(key + "cure_and_ward",
                    join(ward.effects().stream().<Component>map(id -> Component.translatable(
                            Util.makeDescriptionId("effect", Identifier.parse(id)))).toList()),
                    number(ward.seconds()));
            case PillEffect.Food food -> Component.translatable(key + "food", food.food(), number(food.saturation()));
            case PillEffect.HungerRate hunger -> Component.translatable(key + "hunger_rate",
                    number(hunger.seconds()), percent(hunger.multiplier()));
            case PillEffect.NaturalHealing healing -> Component.translatable(key + "natural_healing",
                    number(healing.seconds()), number(healing.multiplier()));
            case PillEffect.FatigueRecovery fatigue -> Component.translatable(
                    key + "fatigue_recovery." + lower(fatigue.target()), number(fatigue.seconds()),
                    number(fatigue.halfLifeSeconds()));
            case PillEffect.TissueHealing tissue -> Component.translatable(key + "tissue_healing",
                    number(tissue.seconds()), join(tissue.tissueKinds().stream().<Component>map(kind ->
                            Component.translatable(PREFIX + "tissue." + path(kind))).toList()),
                    percent(tissue.maxHpRatio()));
            case PillEffect.QiRestore qi -> Component.translatable(key + "qi_restore", number(qi.seconds()),
                    number(qi.amount()), Component.translatable(PREFIX + "qi." + path(qi.attribute())));
            case PillEffect.ClearPillToxin clear -> Component.translatable(key + "clear_pill_toxin",
                    clear.levels(), number(clear.cooldownSeconds()));
        };
    }

    /** 服一颗留多少丹毒。 */
    public static Component toxin(PillRecipe recipe) {
        if (recipe.toxinLevels() == 0) {
            return Component.translatable(PREFIX + "toxin.none");
        }
        return Component.translatable(PREFIX + "toxin",
                Component.translatable("effect.meridian_brewing." + path(recipe.toxinElement()) + "_toxin"), recipe.toxinLevels());
    }

    /** 要几阶炉。 */
    public static Component furnace(PillRecipe recipe) {
        return Component.translatable(PREFIX + "furnace", recipe.qi().minVesselTier());
    }

    /** 丹方从哪里来；没写来路的说眼下寻不到。 */
    public static Component sources(PillRecipe recipe) {
        List<Component> places = new ArrayList<>();
        for (PillSource source : PillSource.values()) {
            if (recipe.sources().contains(source)) {
                places.add(Component.translatable(PREFIX + "source." + source.path()));
            }
        }
        return places.isEmpty() ? Component.translatable(PREFIX + "source.none")
                : Component.translatable(PREFIX + "sources", join(places));
    }

    /** 成长账里丹药对这一类对象合计最多给多少。 */
    public static double pillCap(PillGrowth.Target target) {
        HumanGrowthRules.Kind kind = switch (target) {
            case PillGrowth.Muscle muscle -> HumanGrowthRules.Kind.valueOf("MUSCLE_" + muscle.stat().name());
            case PillGrowth.Organ organ -> HumanGrowthRules.Kind.valueOf("ORGAN_" + organ.stat().name());
            case PillGrowth.PartHp part -> HumanGrowthRules.Kind.PART_HP;
            case PillGrowth.PartHardness part -> HumanGrowthRules.Kind.PART_HARDNESS;
        };
        return HumanGrowthRules.configured().sourceCap(kind, GrowthSource.GROWTH_SOURCE_PILL);
    }

    private static Same same(PillGrowth growth, double cap) {
        return switch (growth.target()) {
            case PillGrowth.Muscle muscle -> new Same("muscle", lower(muscle.stat()), growth.amount(), cap);
            case PillGrowth.Organ organ -> new Same("organ", lower(organ.stat()), growth.amount(), cap);
            case PillGrowth.PartHp part -> new Same("part", "part_hp", growth.amount(), cap);
            case PillGrowth.PartHardness part -> new Same("part", "part_hardness", growth.amount(), cap);
        };
    }

    private static String id(PillGrowth.Target target) {
        return switch (target) {
            case PillGrowth.Muscle muscle -> muscle.tissueId();
            case PillGrowth.Organ organ -> organ.organId();
            case PillGrowth.PartHp part -> part.partId();
            case PillGrowth.PartHardness part -> part.partId();
        };
    }

    private static Component targets(String kind, Set<String> ids) {
        // 先看凑没凑齐总称，剩下的左右成对写「两侧」，单边的写明左右。
        var left = new LinkedHashSet<>(ids);
        List<Component> names = new ArrayList<>();
        List<Region> regions = switch (kind) {
            case "part" -> PART_REGIONS;
            case "muscle" -> MUSCLE_REGIONS;
            default -> List.of();
        };
        for (Region region : regions) {
            if (left.containsAll(region.members())) {
                left.removeAll(region.members());
                names.add(Component.translatable(PREFIX + "region." + region.key()));
            }
        }
        while (!left.isEmpty()) {
            String id = left.iterator().next();
            left.remove(id);
            names.add(name(id, left));
        }
        return join(names);
    }

    private static Component name(String id, Set<String> rest) {
        String base = id.startsWith(LEFT) ? id.substring(LEFT.length())
                : id.startsWith(RIGHT) ? id.substring(RIGHT.length()) : id;
        Component name = Component.translatable(PREFIX + "target." + base);
        if (base.equals(id)) {
            return name;
        }
        boolean both = rest.remove((id.startsWith(LEFT) ? RIGHT : LEFT) + base);
        String side = both ? "both" : id.startsWith(LEFT) ? "left" : "right";
        return Component.translatable(PREFIX + "side." + side, name);
    }

    private static Component amount(String kind, double value) {
        // 肌肉、器官的成长是比例，写成百分数；部位血量和硬度是点数。
        if (kind.equals("part")) {
            return Component.translatable(PREFIX + "points", number(value));
        }
        return percent(value);
    }

    private static Component percent(double value) {
        return Component.literal(number(value * PERCENT) + "%");
    }

    private static String path(String id) {
        return id.substring(id.indexOf(':') + 1);
    }

    static Component join(List<Component> parts) {
        MutableComponent joined = Component.empty();
        for (int index = 0; index < parts.size(); index++) {
            if (index > 0) {
                joined.append(Component.translatable(PREFIX + "separator"));
            }
            joined.append(parts.get(index));
        }
        return joined;
    }

    static String number(double value) {
        return BigDecimal.valueOf(value).setScale(DECIMALS, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static Set<String> sides(List<String> bases) {
        var ids = new LinkedHashSet<String>();
        for (String base : bases) {
            ids.add(LEFT + base);
            ids.add(RIGHT + base);
        }
        return ids;
    }

    private static Set<String> union(List<String> middle, Set<String> sides) {
        var ids = new LinkedHashSet<>(middle);
        ids.addAll(sides);
        return ids;
    }
}
