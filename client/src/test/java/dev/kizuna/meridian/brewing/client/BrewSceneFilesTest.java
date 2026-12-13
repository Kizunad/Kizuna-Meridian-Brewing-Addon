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
            SceneDocument document = scene(BrewSceneFiles.setup(tier));
            List<String> keys = new ArrayList<>(List.of(document.title()));
            int built = 0;
            for (SceneDocument.Step step : document.steps()) {
                assertFalse(tier + " 阶有一步没有说明键", step.text().isEmpty());
                keys.add(step.text());
                if (!step.detail().isEmpty()) {
                    keys.add(step.detail());
                }
                for (SceneDocument.Action action : step.actions()) {
                    if (action instanceof SceneDocument.Highlight mark && !mark.label().isEmpty()) {
                        keys.add(mark.label());
                    }
                    if (action instanceof SceneDocument.Build) {
                        built++;
                    }
                }
            }
            assertTrue(tier + " 阶一层方块都没搭", built > 0);
            for (String lang : LANGS) {
                JsonObject words = JsonParser.parseString(
                        read("assets/meridian_brewing/lang/" + lang + ".json")).getAsJsonObject();
                for (String key : keys) {
                    assertTrue(lang + " 缺 " + key, words.has(key));
                }
            }
            assertEquals("meridian_brewing:cauldron-v2-lv" + tier + (tier == 3 ? "-auto" : ""),
                    document.structures().getFirst().template());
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
