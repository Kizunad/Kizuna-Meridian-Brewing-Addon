package dev.kizuna.meridian.brewing.client;

import dev.kizuna.inventoryui.client.scene.ScenePane;
import dev.kizuna.meridian.brewing.protocol.pb.BrewStep;
import dev.kizuna.meridian.brewing.protocol.pb.BrewTimeline;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.network.chat.Component;

/**
 * 步骤演示：一块会动的锅边场景，一步一步演添水、生火、投料、收药，旁边列出全部步骤。炉窗的子视图和药方书打开的
 * 独立画面都画这一块。
 *
 * <p>场景、播放按钮和步骤列表是界面框架的示范面板；这里把一张方的步骤排成示范交给它，再管「返回」。每一步只写
 * 做什么的一行短字，带时机的整句话在「详细」里。</p>
 *
 * <p>演示游标只在本机走：每一步演 {@link #STEP_TICKS} 刻，走到最后一步停住；能暂停、单步、重播，点某一行就跳到
 * 那一步。炉子真正走到哪一步由服务端说了算，经 {@link #follow} 传进来，在那一行末尾立一条青线、写「当前」。</p>
 */
public final class BrewStepsPane implements GlassSubview {
    /** 演示游标在每一步停留的刻数。 */
    public static final int STEP_TICKS = BrewScenes.STEP_TICKS;
    private static final String KEY = BrewNames.SCREEN + "steps.";
    private static final int NONE = -1;
    private static final int GAP = 4;
    private static final int BUTTON_HEIGHT = 16;
    private static final int BUTTON_WIDTH = 56;
    private final Glass.Box box;
    private final BrewTimeline timeline;
    private final List<Component> sentences;
    private final ScenePane scene;
    private int live = NONE;

    BrewStepsPane(Glass.Box box, BrewTimeline timeline) {
        // 句子进来时拼好一次，示范也只排一次。
        this.box = box;
        this.timeline = timeline;
        List<Component> lines = new ArrayList<>();
        for (BrewStep step : timeline.getStepsList()) {
            lines.add(BrewStepText.sentence(step, timeline));
        }
        sentences = List.copyOf(lines);
        scene = new ScenePane(BrewScenes.steps(timeline, sentences), BrewScenes.THEME);
    }

    /** 标题：药名、剂型、炉型，例如「苦黄膏 · 饮用 · 一阶药炉」。 */
    @Override
    public Component title() {
        var choice = timeline.getChoice();
        return Component.translatable(KEY + "title", BrewNames.recipe(choice.getRecipe()),
                BrewNames.form(choice.getForm()), BrewNames.vessel(timeline.getVessel()));
    }

    /** 底下只留一颗「返回」；播放、暂停、单步在示范面板自己那一排。 */
    @Override
    public List<GlassButton> buttons(Runnable back) {
        int y = box.bottom() - BUTTON_HEIGHT;
        return List.of(new GlassButton(new Glass.Box(box.x(), y, BUTTON_WIDTH, BUTTON_HEIGHT),
                Component.translatable(KEY + "back"), pressed -> back.run()));
    }

    /** 炉子真正走到的那一步，传协议里的步骤名；空串表示没有（独立演示，或者这一步不在列表里）。 */
    void follow(String currentStep) {
        live = NONE;
        for (int step = 0; step < timeline.getStepsCount(); step++) {
            if (timeline.getSteps(step).getAction().equals(currentStep)) {
                live = step;
            }
        }
        scene.mark(live, Component.translatable(KEY + "real"));
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        // 示范面板占「返回」那一排以上的全部地方。
        if (sentences.isEmpty()) {
            return;
        }
        scene.extract(graphics, box.x(), box.y(), box.width(), box.height() - BUTTON_HEIGHT - GAP, mouseX, mouseY);
    }

    @Override
    public boolean clicked(double mouseX, double mouseY, int button) {
        return scene.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean dragged(double dx, double dy) {
        return scene.mouseDragged(dx, dy);
    }

    @Override
    public boolean released() {
        return scene.mouseReleased();
    }

    @Override
    public boolean scrolled(double mouseX, double mouseY, double amount) {
        return scene.mouseScrolled(mouseX, mouseY, amount);
    }

    @Override
    public boolean keyPressed(int key) {
        return scene.keyPressed(key);
    }

    @Override
    public void close() {
        scene.close();
    }

    /** 这份演示是哪一批、哪一版选方的；炉窗用它判断要不要换一份。 */
    public BrewTimeline timeline() {
        return timeline;
    }

    /** 每一步带时机的整句话，收在「详细」里的那一份。 */
    public List<Component> sentences() {
        return sentences;
    }

    /** 示范面板，客户端场景拿它核对画面和操作。 */
    public ScenePane scene() {
        return scene;
    }

    /** 演示游标停在第几步，从 0 数。 */
    public int demoStep() {
        return scene.view().timeline().step();
    }

    /** 炉子真正走到第几步，从 0 数；没有就是 -1。 */
    public int realStep() {
        return live;
    }

    public boolean playing() {
        return scene.view().timeline().playing();
    }

    /** 列表里某一步那一行的中心，界面坐标；这一步卷在外面时没有。 */
    public Optional<ScreenPosition> rowCenter(int step) {
        return scene.stepCenter(step);
    }
}
