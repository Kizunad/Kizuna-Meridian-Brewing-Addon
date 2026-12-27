package dev.kizuna.meridian.brewing.client;

import dev.kizuna.inventoryui.client.scene.SceneActors;
import dev.kizuna.inventoryui.client.scene.SceneLibrary;
import dev.kizuna.inventoryui.client.scene.SceneScript;
import dev.kizuna.inventoryui.client.scene.SceneTheme;
import dev.kizuna.inventoryui.scene.SceneDocument;
import dev.kizuna.inventoryui.scene.SceneDocument.Action;
import dev.kizuna.inventoryui.scene.SceneDocument.Box;
import dev.kizuna.inventoryui.scene.SceneDocument.Camera;
import dev.kizuna.inventoryui.scene.SceneDocument.Cell;
import dev.kizuna.inventoryui.scene.SceneDocument.Highlight;
import dev.kizuna.inventoryui.scene.SceneDocument.Span;
import dev.kizuna.inventoryui.scene.SceneDocument.Step;
import dev.kizuna.inventoryui.scene.SceneDocument.Structure;
import dev.kizuna.inventoryui.scene.SceneDocument.Tone;
import dev.kizuna.meridian.brewing.protocol.pb.BrewStep;
import dev.kizuna.meridian.brewing.protocol.pb.BrewTimeline;
import dev.kizuna.meridian.brewing.protocol.pb.FurnaceBlueprint;
import dev.kizuna.meridian.brewing.protocol.pb.FurnaceCell;
import dev.kizuna.meridian.brewing.server.VesselKind;
import dev.kizuna.playeranimation.client.PlayerAnimations;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * 把炼药的数据排成立体示范：一张方的炼法步骤套进这一阶药炉的场景模板，每一阶药炉、丹炉各有一段怎么放、怎么用，没成形的药炉把不对的
 * 格子用红框标在图样上。场景本身都在资源里（{@code assets/meridian_brewing/scene_demos/}），这里只管挑步骤、配字。
 */
final class BrewScenes {
    /**
     * 示范画面的底：不透明的灰蓝，从上往下加深。药炉多是黑石和深板岩，底色比它们亮才看得清轮廓；不透明是为了
     * 不让窗口后面的真炉子透过来和示范叠在一起。标签和「详细」垫的底是近乎不透的底板色。
     */
    private static final int STAGE_TOP = 0xFF5B6B78;
    private static final int STAGE_BOTTOM = 0xFF36424C;
    private static final int LABEL_BACK = 0xE00A1012;
    /** 和炉窗的琉璃底板配套的颜色。 */
    static final SceneTheme THEME = new SceneTheme(STAGE_TOP, STAGE_BOTTOM, Glass.BUTTON_EDGE, Glass.TEXT,
            Glass.DIM, Glass.ACCENT, Glass.HOVER, Glass.SELECTED, LABEL_BACK, Glass.TEXT);
    /** 炼法示范里每一步演多少刻；模板里各步都按这个长度写。 */
    static final int STEP_TICKS = 50;
    static final int TIERS = BrewSceneFiles.TIERS;
    private static final String KEY = BrewNames.SCREEN + "demo.build.";
    /** 手熬模板里 pose 动作的 driver 写这个名字；带上模组名，免得和别的模组登记的撞名。 */
    private static final String POSE_DRIVER = BrewingClient.MOD_ID + ":player_animation";
    private static final String ITEM = "$item";
    private static final String WHEN = "$when";
    private static final String OTHER_ITEM = "other_item";
    private static final String OTHER_FIRE = "other_fire";
    private static final String FAULTS_STRUCTURE = "furnace";
    private static final int FAULTS_TICKS = 60;
    private static final float FAULTS_YAW = 35;
    private static final float FAULTS_PITCH = 30;

    private BrewScenes() {
        // 只有静态入口。
    }

    static void register() {
        // 界面框架不认识任何一套动画：这里把 Kizuna Players Animation 接上去，手熬示范里的人按进度摆出熬药式的某一刻。
        SceneActors.registerDriver(POSE_DRIVER, new SceneActors.Driver() {
            @Override
            public void pose(LivingEntity actor, String animation, float progress) {
                if (actor instanceof AbstractClientPlayer player) {
                    PlayerAnimations.scrubPuppet(player, animation, progress);
                }
            }

            @Override
            public void release(LivingEntity actor) {
                if (actor instanceof AbstractClientPlayer player) {
                    PlayerAnimations.releasePuppet(player);
                }
            }
        });
    }

    /**
     * 一张方的炼法：每一步从模板里按动作名挑出那一段场景，换上这一步的物品和时机，短字写「做什么」，
     * 整句话收进详细。模板没读到时步骤照列，只是没有画面。
     *
     * @param sentences 每一步的整句话，和 timeline 的步骤一一对应
     */
    static SceneScript steps(BrewTimeline timeline, List<Component> sentences) {
        Optional<SceneDocument> template = SceneLibrary.find(template(timeline));
        List<Step> steps = new ArrayList<>();
        List<Component> captions = new ArrayList<>();
        Map<String, ItemStack> items = new HashMap<>();
        for (int index = 0; index < timeline.getStepsCount(); index++) {
            BrewStep step = timeline.getSteps(index);
            String item = "step" + index;
            items.put(item, BrewStepText.icon(step));
            Step scene = template.flatMap(document -> pick(document, step)).orElseGet(BrewScenes::blankStep);
            steps.add(scene.bound(ITEM, "$" + item).bound(WHEN, BrewStepText.when(step).getString()));
            captions.add(BrewStepText.what(step, timeline));
        }
        List<Component> details = new ArrayList<>(sentences);
        if (steps.isEmpty()) {
            // 服务端一步都没给：示范面板至少要一步，垫一步空的；调用方看到没有句子就不画。
            steps.add(blankStep());
            captions.add(Component.empty());
            details.add(Component.empty());
        }
        SceneDocument document = template
                .map(found -> found.withSteps(steps))
                .orElseGet(() -> new SceneDocument("", defaultCamera(), List.of(), List.of(), List.of(), steps));
        return new SceneScript(document, Component.empty(), captions, details, items);
    }

    private static Step blankStep() {
        return new Step("", "", "", STEP_TICKS, List.of());
    }

    private static Identifier template(BrewTimeline timeline) {
        // 三阶药炉各画各的，釜都是手熬；认不出的炉型按一阶药炉画。
        for (int tier = 1; tier <= TIERS; tier++) {
            if (VesselKind.forTier(tier).name().equals(timeline.getVessel())) {
                return BrewSceneFiles.furnaceSteps(tier);
            }
        }
        boolean portable = Arrays.stream(VesselKind.values())
                .anyMatch(kind -> kind.portable() && kind.name().equals(timeline.getVessel()));
        return portable ? BrewSceneFiles.CAULDRON_STEPS : BrewSceneFiles.furnaceSteps(1);
    }

    private static Optional<Step> pick(SceneDocument template, BrewStep step) {
        // 先按动作名找；模板里没有这个动作时，有物品的按投料画，没有的按调火画。
        Optional<Step> named = template.step(step.getAction().toLowerCase(Locale.ROOT));
        if (named.isPresent()) {
            return named;
        }
        return template.step(step.getItem().isEmpty() ? OTHER_FIRE : OTHER_ITEM);
    }

    /** 某一阶丹炉怎么放、怎么用；示范没读到时为空。 */
    static Optional<SceneScript> buildPillFurnace(int tier) {
        return SceneLibrary.find(BrewSceneFiles.pillSetup(tier)).map(SceneScript::of);
    }

    /** 某一阶药炉怎么放、怎么用；这一阶的示范没读到时为空。 */
    static Optional<SceneScript> build(int tier) {
        return SceneLibrary.find(BrewSceneFiles.setup(tier)).map(SceneScript::of);
    }

    /** 没成形的药炉：整座炉按图样画出来，不对的格子套红框，可以逐层看。 */
    static SceneScript faults(FurnaceBlueprint blueprint) {
        List<Action> marks = new ArrayList<>();
        for (FurnaceCell fault : blueprint.getFaultsList()) {
            Cell cell = new Cell(fault.getX(), fault.getY(), fault.getZ());
            // 只在第一个框上写字，别的框多了字会叠在一起。
            String label = marks.isEmpty() ? KEY + "faults.label" : "";
            marks.add(new Highlight(Span.WHOLE, new Box(cell, cell), Tone.WRONG, label, true /* keep */));
        }
        Step step = new Step("", "", "", FAULTS_TICKS, marks);
        Structure furnace = new Structure(FAULTS_STRUCTURE, blueprint.getStructure(), new Cell(0, 0, 0));
        SceneDocument document = new SceneDocument("", defaultCamera(), List.of(furnace), List.of(), List.of(),
                List.of(step));
        Component caption = Component.translatable(KEY + "faults.caption", blueprint.getFaultCount());
        return new SceneScript(document, Component.translatable(KEY + "faults"), List.of(caption),
                List.of(Component.empty()), Map.of());
    }

    private static Camera defaultCamera() {
        return new Camera(FAULTS_YAW, FAULTS_PITCH, 1, Optional.empty());
    }
}
