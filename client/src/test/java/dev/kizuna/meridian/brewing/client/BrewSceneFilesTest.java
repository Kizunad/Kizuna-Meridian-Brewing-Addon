package dev.kizuna.meridian.brewing.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.kizuna.inventoryui.scene.SceneDocument;
import dev.kizuna.inventoryui.scene.SceneParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;
import org.junit.Test;

/** 代码里点名的示范，文件、里面引用的结构模板和字都得在打包后的资源里。只读类路径，不读源码目录。 */
public class BrewSceneFilesTest {
    private static final List<String> LANGS = List.of("zh_cn", "en_us");

    @Test
    public void everyReferencedSceneIsPackaged() throws IOException {
        for (Identifier id : BrewSceneFiles.all()) {
            SceneDocument document = scene(id);
            assertFalse(id + " 没有步骤", document.steps().isEmpty());
            for (SceneDocument.Structure structure : document.structures()) {
                Identifier template = Identifier.parse(structure.template());
                String path = "data/" + template.getNamespace() + "/structure/" + template.getPath() + ".nbt";
                assertNotNull(id + " 引用的结构没打进资源：" + path,
                        BrewSceneFilesTest.class.getClassLoader().getResource(path));
            }
        }
    }

    @Test
    public void furnaceSetupStepsAreCaptionedInBothLanguages() throws IOException {
        for (int tier = 1; tier <= BrewSceneFiles.TIERS; tier++) {
            placed(tier + " 阶药炉", scene(BrewSceneFiles.setup(tier)), "medicine_furnace_lv" + tier);
        }
        for (int tier : BrewSceneFiles.PILL_TIERS) {
            placed(tier + " 阶丹炉", scene(BrewSceneFiles.pillSetup(tier)), "pill_furnace_lv" + tier);
        }
    }

    /** 炼法从哪一步放起都得看得见这一阶的炉，每种操作都有自己的一段，长短和游标走得一样快。 */
    @Test
    public void everyRecipeStepShowsItsOwnFurnace() throws IOException {
        List<String> names = scene(BrewSceneFiles.CAULDRON_STEPS).steps().stream()
                .map(SceneDocument.Step::name).toList();
        for (int tier = 1; tier <= BrewSceneFiles.TIERS; tier++) {
            SceneDocument document = scene(BrewSceneFiles.furnaceSteps(tier));
            String state = "meridian_brewing:medicine_furnace_lv" + tier + "[";
            assertEquals(tier + " 阶", names, document.steps().stream().map(SceneDocument.Step::name).toList());
            for (SceneDocument.Step step : document.steps()) {
                String name = tier + " 阶「" + step.name() + "」";
                assertEquals(name, BrewScenes.STEP_TICKS, step.ticks());
                assertTrue(name + "没有炉子", step.actions().stream().anyMatch(action ->
                        action instanceof SceneDocument.SetBlock set && set.state().startsWith(state)));
                assertTrue(name + "的汤面要画成圆的", step.actions().stream().allMatch(action ->
                        !(action instanceof SceneDocument.Liquid soup) || soup.round()));
            }
        }
    }

    /** 一段用法：第一步放下的就是那一阶的炉，字也齐。 */
    private static void placed(String name, SceneDocument document, String furnace) throws IOException {
        translated(name, document);
        assertTrue(name + "的示范里没放下炉子", document.steps().getFirst().actions().stream().anyMatch(action ->
                action instanceof SceneDocument.SetBlock set
                        && set.state().startsWith("meridian_brewing:" + furnace + "[")));
        // 整座炉在示范里只算一格，不另撑开范围，镜头会贴到炉身上。
        long corners = document.steps().getFirst().actions().stream().filter(action ->
                action instanceof SceneDocument.SetBlock set && set.state().equals("minecraft:air")).count();
        assertTrue(name + "的示范没有撑开镜头范围", corners == 2);
    }

    /** 每步有说明键，标题、说明、标签两种语言都有字。 */
    private static void translated(String name, SceneDocument document) throws IOException {
        List<String> keys = new ArrayList<>(List.of(document.title()));
        for (SceneDocument.Step step : document.steps()) {
            assertFalse(name + "有一步没有说明键", step.text().isEmpty());
            keys.add(step.text());
            if (!step.detail().isEmpty()) {
                keys.add(step.detail());
            }
            for (SceneDocument.Action action : step.actions()) {
                if (action instanceof SceneDocument.Highlight mark && !mark.label().isEmpty()) {
                    keys.add(mark.label());
                }
            }
        }
        for (String lang : LANGS) {
            JsonObject words = JsonParser.parseString(
                    read("assets/meridian_brewing/lang/" + lang + ".json")).getAsJsonObject();
            for (String key : keys) {
                assertTrue(lang + " 缺 " + key, words.has(key));
            }
        }
    }

    private static SceneDocument scene(Identifier id) throws IOException {
        return SceneParser.parse(read("assets/" + id.getNamespace() + "/scene_demos/" + id.getPath() + ".json"));
    }

    private static String read(String path) throws IOException {
        try (InputStream stream = BrewSceneFilesTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull("资源里没有 " + path, stream);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
