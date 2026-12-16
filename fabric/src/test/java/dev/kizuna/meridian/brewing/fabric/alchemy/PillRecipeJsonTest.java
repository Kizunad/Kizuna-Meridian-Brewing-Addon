package dev.kizuna.meridian.brewing.fabric.alchemy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kizuna.meridian.brewing.server.alchemy.PillGrowth;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;

/** 包里带的第一批丹方都能读，字段写错的直接报错。 */
public final class PillRecipeJsonTest {
    private static final List<String> BUNDLED = List.of("zhuangjin", "tiebi", "yangxin", "gushen", "peiyuan", "tiegu");

    @Test
    public void bundledRecipesAllParse() throws Exception {
        for (String id : BUNDLED) {
            PillRecipe recipe = PillRecipeJson.parse(id, read(id));
            assertEquals(id, recipe.id());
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
