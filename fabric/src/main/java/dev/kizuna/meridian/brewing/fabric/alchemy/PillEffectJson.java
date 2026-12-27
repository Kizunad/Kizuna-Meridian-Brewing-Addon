package dev.kizuna.meridian.brewing.fabric.alchemy;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.kizuna.meridian.brewing.server.alchemy.PillEffect;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 丹方 {@code effects} 一栏：每条写 {@code type} 和这一类自己的数，字段缺了、多了都报错。 */
final class PillEffectJson {
    private static final String SECONDS = "seconds";
    private static final String MULTIPLIER = "multiplier";

    private PillEffectJson() {
    }

    static List<PillEffect> parse(JsonArray array) {
        var result = new ArrayList<PillEffect>();
        array.forEach(element -> result.add(effect(element.getAsJsonObject())));
        return List.copyOf(result);
    }

    private static PillEffect effect(JsonObject json) {
        String type = json.get("type").getAsString();
        return switch (type) {
            case "oxygen_bonus" -> {
                keys(json, "bonus", SECONDS);
                yield new PillEffect.OxygenBonus(number(json, "bonus"), number(json, SECONDS));
            }
            case "cure_and_ward" -> {
                keys(json, "effects", SECONDS);
                yield new PillEffect.CureAndWard(texts(json, "effects"), number(json, SECONDS));
            }
            case "food" -> {
                keys(json, "food", "saturation");
                yield new PillEffect.Food(json.get("food").getAsInt(), number(json, "saturation"));
            }
            case "hunger_rate" -> {
                keys(json, MULTIPLIER, SECONDS);
                yield new PillEffect.HungerRate(number(json, MULTIPLIER), number(json, SECONDS));
            }
            case "natural_healing" -> {
                keys(json, MULTIPLIER, SECONDS);
                yield new PillEffect.NaturalHealing(number(json, MULTIPLIER), number(json, SECONDS));
            }
            case "fatigue_recovery" -> {
                keys(json, "target", "half_life_seconds", SECONDS);
                yield new PillEffect.FatigueRecovery(
                        PillEffect.FatigueTarget.valueOf(PillRecipeJson.upper(json.get("target").getAsString())),
                        number(json, "half_life_seconds"), number(json, SECONDS));
            }
            case "tissue_healing" -> {
                keys(json, "tissue_kinds", "max_hp_ratio", SECONDS);
                yield new PillEffect.TissueHealing(texts(json, "tissue_kinds"), number(json, "max_hp_ratio"),
                        number(json, SECONDS));
            }
            case "qi_restore" -> {
                keys(json, "attribute", "amount", SECONDS);
                yield new PillEffect.QiRestore(json.get("attribute").getAsString(), number(json, "amount"),
                        number(json, SECONDS));
            }
            case "clear_pill_toxin" -> {
                keys(json, "levels", "cooldown_seconds");
                yield new PillEffect.ClearPillToxin(json.get("levels").getAsInt(), number(json, "cooldown_seconds"));
            }
            default -> throw new IllegalArgumentException("不认得的药效：" + type);
        };
    }

    private static void keys(JsonObject json, String... own) {
        var expected = new HashSet<>(Set.of(own));
        expected.add("type");
        PillRecipeJson.exactKeys(json, expected, json.get("type").getAsString());
    }

    private static double number(JsonObject json, String key) {
        return json.get(key).getAsDouble();
    }

    private static List<String> texts(JsonObject json, String key) {
        var values = new ArrayList<String>();
        for (JsonElement element : json.getAsJsonArray(key)) {
            values.add(element.getAsString());
        }
        return values;
    }
}
