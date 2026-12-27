package dev.kizuna.meridian.brewing.fabric.alchemy;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.kizuna.meridian.brewing.server.BrewQiRule;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.FireKind;
import dev.kizuna.meridian.brewing.server.HeatBand;
import dev.kizuna.meridian.brewing.server.TimingWindow;
import dev.kizuna.meridian.brewing.server.alchemy.PillEffect;
import dev.kizuna.meridian.brewing.server.alchemy.PillGrowth;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import dev.kizuna.meridian.brewing.server.alchemy.PillSource;
import dev.kizuna.meridian.brewing.server.alchemy.PillStage;
import dev.kizuna.meridian.brewing.server.alchemy.PillStageRule;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 把 {@code data/<ns>/pill_recipe/<id>.json} 读成丹方；字段缺了、多了或写错都直接报错，不猜默认值。
 * 只有两栏可以不写：{@code effects}（药效，没有就是只给成长）和 {@code pill}（出哪种丹，不写就是和文件同名的丹）。
 */
public final class PillRecipeJson {
    private static final Set<String> TOP = Set.of("fire", "stages", "primaries", "accessory", "catalyst", "qi",
            "tempering_qi_per_second", "growth", "toxin", "yield", "sources");
    private static final String EFFECTS = "effects";
    private static final String PILL = "pill";
    /** 另一张丹方不写这几栏，全照原丹。 */
    private static final Set<String> FROM_ORIGINAL = Set.of("growth", "toxin");

    private PillRecipeJson() {
    }

    /** 同一种丹的另一张丹方：写明出哪种丹；寻常丹方是空。 */
    static Optional<String> originalOf(JsonObject json) {
        return Optional.ofNullable(json.get(PILL)).map(JsonElement::getAsString);
    }

    public static PillRecipe parse(String id, JsonObject json) {
        try {
            var expected = new HashSet<>(TOP);
            if (json.has(EFFECTS)) {
                expected.add(EFFECTS);
            }
            exactKeys(json, expected, "丹方");
            JsonObject toxin = json.getAsJsonObject("toxin");
            exactKeys(toxin, Set.of("element", "levels"), "toxin");
            return brewed(id, id, json, new Given(growth(json.getAsJsonArray("growth")),
                    json.has(EFFECTS) ? PillEffectJson.parse(json.getAsJsonArray(EFFECTS)) : List.of(),
                    toxin.get("element").getAsString(), toxin.get("levels").getAsInt()));
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException("丹方读不了 " + id + "：" + failure.getMessage(), failure);
        }
    }

    /** 同一种丹的另一张丹方：只写怎么炼，服下去怎样全照原丹，写了成长、药效、丹毒就报错。 */
    public static PillRecipe parseAlternative(String id, JsonObject json, PillRecipe original) {
        try {
            var expected = new HashSet<>(TOP);
            expected.removeAll(FROM_ORIGINAL);
            expected.add(PILL);
            exactKeys(json, expected, "另一张丹方");
            if (!originalOf(json).orElseThrow().equals(original.id()) || original.alternative()) {
                throw new IllegalArgumentException("pill 要写原丹的编号");
            }
            return brewed(id, original.id(), json, new Given(original.growth(), original.effects(),
                    original.toxinElement(), original.toxinLevels()));
        } catch (RuntimeException failure) {
            throw new IllegalArgumentException("丹方读不了 " + id + "：" + failure.getMessage(), failure);
        }
    }

    /** 服一颗给什么、留什么。 */
    private record Given(List<PillGrowth> growth, List<PillEffect> effects, String toxinElement, int toxinLevels) {
    }

    private static PillRecipe brewed(String id, String pill, JsonObject json, Given given) {
        var stages = new EnumMap<PillStage, PillStageRule>(PillStage.class);
        JsonObject stageJson = json.getAsJsonObject("stages");
        exactKeys(stageJson, stageKeys(), "stages");
        for (PillStage stage : PillStage.values()) {
            JsonObject rule = stageJson.getAsJsonObject(stage.path());
            exactKeys(rule, Set.of("heat", "seconds"), stage.path());
            stages.put(stage, new PillStageRule(band(rule.getAsJsonArray("heat")), rule.get("seconds").getAsDouble()));
        }
        var primaries = new ArrayList<String>();
        json.getAsJsonArray("primaries").forEach(item -> primaries.add(item.getAsString()));
        JsonObject accessory = json.getAsJsonObject("accessory");
        JsonObject catalyst = json.getAsJsonObject("catalyst");
        exactKeys(accessory, Set.of("item", "window"), "accessory");
        exactKeys(catalyst, Set.of("item", "window"), "catalyst");
        return new PillRecipe(id, pill, FireKind.valueOf(upper(json.get("fire").getAsString())), stages, primaries,
                accessory.get("item").getAsString(), window(accessory.getAsJsonArray("window")),
                catalyst.get("item").getAsString(), window(catalyst.getAsJsonArray("window")),
                qi(json.getAsJsonObject("qi")), json.get("tempering_qi_per_second").getAsDouble(),
                given.growth(), given.effects(), given.toxinElement(), given.toxinLevels(),
                yieldTable(json.getAsJsonObject("yield")), sources(json.getAsJsonArray("sources")));
    }

    private static Set<String> stageKeys() {
        var keys = new HashSet<String>();
        for (PillStage stage : PillStage.values()) {
            keys.add(stage.path());
        }
        return keys;
    }

    private static BrewQiRule qi(JsonObject json) {
        exactKeys(json, Set.of("source", "min_ambient_concentration", "min_self_density", "min_furnace_tier",
                "attributes"), "qi");
        var attributes = new HashSet<String>();
        json.getAsJsonArray("attributes").forEach(item -> attributes.add(item.getAsString()));
        return new BrewQiRule(BrewQiRule.Source.valueOf(upper(json.get("source").getAsString())),
                json.get("min_ambient_concentration").getAsDouble(), json.get("min_self_density").getAsDouble(),
                json.get("min_furnace_tier").getAsInt(), attributes);
    }

    private static List<PillGrowth> growth(JsonArray array) {
        var result = new ArrayList<PillGrowth>();
        for (JsonElement element : array) {
            JsonObject item = element.getAsJsonObject();
            exactKeys(item, Set.of("target", "amount", "recipe_cap"), "growth");
            result.add(new PillGrowth(target(item.getAsJsonObject("target")), item.get("amount").getAsDouble(),
                    item.get("recipe_cap").getAsDouble()));
        }
        return result;
    }

    private static PillGrowth.Target target(JsonObject json) {
        String type = json.get("type").getAsString();
        return switch (type) {
            case "muscle" -> {
                exactKeys(json, Set.of("type", "id", "stat"), "muscle");
                yield new PillGrowth.Muscle(json.get("id").getAsString(),
                        PillGrowth.MuscleStat.valueOf(upper(json.get("stat").getAsString())));
            }
            case "organ" -> {
                exactKeys(json, Set.of("type", "id", "stat"), "organ");
                yield new PillGrowth.Organ(json.get("id").getAsString(),
                        PillGrowth.OrganStat.valueOf(upper(json.get("stat").getAsString())));
            }
            case "part_hp" -> {
                exactKeys(json, Set.of("type", "id"), "part_hp");
                yield new PillGrowth.PartHp(json.get("id").getAsString());
            }
            case "part_hardness" -> {
                exactKeys(json, Set.of("type", "id"), "part_hardness");
                yield new PillGrowth.PartHardness(json.get("id").getAsString());
            }
            default -> throw new IllegalArgumentException("不认得的成长对象：" + type);
        };
    }

    private static Set<PillSource> sources(JsonArray array) {
        var result = EnumSet.noneOf(PillSource.class);
        for (JsonElement element : array) {
            if (!result.add(PillSource.of(element.getAsString()))) {
                throw new IllegalArgumentException("丹方来路重复：" + element.getAsString());
            }
        }
        return result;
    }

    private static Map<BrewQuality, Integer> yieldTable(JsonObject json) {
        var keys = new HashSet<String>();
        var result = new EnumMap<BrewQuality, Integer>(BrewQuality.class);
        for (BrewQuality quality : BrewQuality.values()) {
            String key = quality.name().toLowerCase(Locale.ROOT);
            keys.add(key);
            if (json.has(key)) {
                result.put(quality, json.get(key).getAsInt());
            }
        }
        exactKeys(json, keys, "yield");
        return result;
    }

    private static HeatBand band(JsonArray pair) {
        requirePair(pair, "heat");
        return new HeatBand(pair.get(0).getAsDouble(), pair.get(1).getAsDouble());
    }

    private static TimingWindow window(JsonArray pair) {
        requirePair(pair, "window");
        return new TimingWindow(pair.get(0).getAsDouble(), pair.get(1).getAsDouble());
    }

    private static void requirePair(JsonArray pair, String label) {
        if (pair == null || pair.size() != 2) {
            throw new IllegalArgumentException(label + " 要写成两个数");
        }
    }

    static void exactKeys(JsonObject json, Set<String> expected, String label) {
        if (json == null) {
            throw new IllegalArgumentException("缺 " + label);
        }
        if (!json.keySet().equals(expected)) {
            var missing = new HashSet<>(expected);
            missing.removeAll(json.keySet());
            var extra = new HashSet<>(json.keySet());
            extra.removeAll(expected);
            throw new IllegalArgumentException(label + " 字段不对，缺 " + missing + "，多 " + extra);
        }
    }

    static String upper(String value) {
        return value.toUpperCase(Locale.ROOT);
    }
}
