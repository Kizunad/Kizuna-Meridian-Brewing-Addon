package dev.kizuna.meridian.brewing.fabric.alchemy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertThrows;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kizuna.meridian.brewing.fabric.PillOrder;
import dev.kizuna.meridian.brewing.fabric.PillTexts;
import dev.kizuna.meridian.brewing.server.alchemy.PillEffect;
import dev.kizuna.meridian.brewing.server.alchemy.PillGrowth;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.Test;

/** 包里带的丹方都能读，字段写错的直接报错。 */
public final class PillRecipeJsonTest {
    private static final List<String> BUNDLED = PillOrder.IDS;

    @Test
    public void bundledRecipesAllParse() throws Exception {
        for (String id : BUNDLED) {
            PillRecipe recipe = PillRecipeJson.parse(id, read(id));
            assertEquals(id, recipe.id());
        }
    }

    @Test
    public void orderListsExactlyTheBundledFiles() throws Exception {
        Path folder = Path.of(PillRecipeJsonTest.class.getResource("/data/meridian_brewing/pill_recipe").toURI());
        try (var files = Files.list(folder)) {
            Set<String> ids = new HashSet<>(files.map(file -> file.getFileName().toString().replace(".json", ""))
                    .toList());
            assertEquals(ids, new HashSet<>(BUNDLED));
        }
        assertEquals(new HashSet<>(BUNDLED).size(), BUNDLED.size());
    }

    @Test
    public void everyBundledRecipeHasItsOwnPrimariesAndASource() throws Exception {
        // 起火按主药组合认丹方，两张一样就只认得出一张；没写来路的玩家拿不到。
        var seen = new HashMap<Set<String>, String>();
        for (String id : BUNDLED) {
            PillRecipe recipe = PillRecipeJson.parse(id, read(id));
            String other = seen.put(Set.copyOf(recipe.primaries()), id);
            assertNull(id + " 和 " + other + " 主药一样", other);
            assertFalse(id + " 没有来路", recipe.sources().isEmpty());
        }
    }

    @Test
    public void capsOfAllPillsFitTheShareGrowthAllowsPills() throws Exception {
        // 每张丹方的上限、所有丹方对同一处的上限合计，都不超过成长账许丹药给的那一份，图鉴写的数才吃得到。
        var totals = new HashMap<PillGrowth.Target, Double>();
        for (String id : BUNDLED) {
            for (PillGrowth growth : PillRecipeJson.parse(id, read(id)).growth()) {
                double cap = PillTexts.pillCap(growth.target());
                assertTrue(id + " 的上限超过丹药那一份：" + growth, growth.recipeCap() <= cap + 1e-9);
                double total = totals.merge(growth.target(), growth.recipeCap(), Double::sum);
                assertTrue("各丹合计超过丹药那一份：" + growth.target() + " " + total, total <= cap + 1e-9);
            }
        }
    }

    @Test
    public void bundledRecipesCoverMuscleOrganPartHpAndHardness() throws Exception {
        assertEquals(PillGrowth.Muscle.class, PillRecipeJson.parse("zhuangjin", read("zhuangjin")).growth().get(0)
                .target().getClass());
        assertEquals(PillGrowth.Organ.class, PillRecipeJson.parse("yangxin", read("yangxin")).growth().get(0)
                .target().getClass());
        assertEquals(PillGrowth.PartHp.class, PillRecipeJson.parse("peiyuan", read("peiyuan")).growth().get(0)
                .target().getClass());
        assertEquals(PillGrowth.PartHardness.class, PillRecipeJson.parse("tiegu", read("tiegu")).growth().get(0)
                .target().getClass());
    }

    @Test
    public void alternativeFormulaTakesEverythingButTheBrewingFromTheOriginal() throws Exception {
        var recipes = new TreeMap<String, PillRecipe>();
        recipes.put("tiebi", PillRecipeJson.parse("tiebi", read("tiebi")));
        JsonObject good = alternative("tiebi", "minecraft:rabbit_hide");
        JsonObject samePrimaries = alternative("tiebi", null);
        JsonObject noSuchPill = alternative("no_such_pill", "minecraft:rabbit_foot");
        JsonObject ownGrowth = alternative("tiebi", "minecraft:feather");
        ownGrowth.add("growth", read("tiebi").get("growth"));
        PillRecipes.addAlternatives(recipes, new TreeMap<>(Map.of("a_good", good, "b_same", samePrimaries,
                "c_lost", noSuchPill, "d_growth", ownGrowth)));
        assertEquals(Set.of("tiebi", "a_good"), recipes.keySet());
        PillRecipe original = recipes.get("tiebi");
        PillRecipe other = recipes.get("a_good");
        assertEquals("tiebi", other.pill());
        assertEquals(original.growth(), other.growth());
        assertEquals(original.growthSourceId(), other.growthSourceId());
        assertEquals(original.toxinLevels(), other.toxinLevels());
    }

    private static JsonObject alternative(String pill, String primary) throws Exception {
        JsonObject json = read("tiebi");
        json.remove("growth");
        json.remove("toxin");
        json.addProperty("pill", pill);
        if (primary != null) {
            var primaries = new JsonArray();
            primaries.add(primary);
            json.add("primaries", primaries);
        }
        return json;
    }

    @Test
    public void effectsRejectUnknownKindsAndExtraFields() throws Exception {
        assertEquals(new PillEffect.OxygenBonus(2, 180), PillRecipeJson.parse("biqi", read("biqi")).effects().get(0));
        JsonObject unknown = read("biqi");
        unknown.getAsJsonArray("effects").get(0).getAsJsonObject().addProperty("type", "flight");
        assertThrows(IllegalArgumentException.class, () -> PillRecipeJson.parse("biqi", unknown));
        JsonObject extra = read("biqi");
        extra.getAsJsonArray("effects").get(0).getAsJsonObject().addProperty("level", 2);
        assertThrows(IllegalArgumentException.class, () -> PillRecipeJson.parse("biqi", extra));
    }

    @Test
    public void extraOrMissingFieldsAreRejected() throws Exception {
        JsonObject extra = read("zhuangjin");
        extra.addProperty("bonus", 1);
        assertThrows(IllegalArgumentException.class, () -> PillRecipeJson.parse("zhuangjin", extra));
        JsonObject missing = read("zhuangjin");
        missing.getAsJsonObject("stages").remove("tempering");
        assertThrows(IllegalArgumentException.class, () -> PillRecipeJson.parse("zhuangjin", missing));
    }

    @Test
    public void resourcePathGivesRecipeId() {
        assertEquals("zhuangjin", PillRecipes.idOf("pill_recipe/zhuangjin.json"));
    }

    private static JsonObject read(String id) throws Exception {
        var stream = PillRecipeJsonTest.class.getResourceAsStream("/data/meridian_brewing/pill_recipe/" + id + ".json");
        assertNotNull(id, stream);
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }
}
