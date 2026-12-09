package dev.kizuna.meridian.brewing.client;

import java.util.function.Function;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * 整块只画一面立体示范的独立画面：底板和炉窗一样大、摆在同一处，不压暗世界。「返回」或 Esc 回到来时的画面；
 * 没有来处（在世界里直接弹出来的）就回到游戏。
 *
 * @param <V> 画的是哪一种示范
 */
abstract class GlassSubviewScreen<V extends GlassSubview> extends Screen {
    private final Function<Glass.Box, V> factory;
    private final Screen parent;
    private V view;

    /**
     * @param factory 给一块内容区，造出要画的那一面
     * @param parent 返回时回到哪个画面；没有就传 null，回到游戏
     */
    GlassSubviewScreen(Component title, Function<Glass.Box, V> factory, Screen parent) {
        super(title);
        this.factory = factory;
        this.parent = parent;
    }

    @Override
    protected void init() {
        // 窗口尺寸变了会重进这里，示范从头再放。
        if (view != null) {
            view.close();
        }
        view = factory.apply(Glass.content(Glass.window(width, height)));
        view.buttons(this::onClose).forEach(this::addRenderableWidget);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        // 和炉窗一样只画半透明底板；字幕照原版在背景这一层登记。
        Glass.Box panel = Glass.window(width, height);
        Glass.panel(graphics, panel);
        Glass.title(graphics, font, view.title(), panel);
        minecraft.gui.hud.extractDeferredSubtitles();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        super.extractRenderState(graphics, mouseX, mouseY, a);
        view.draw(graphics, mouseX, mouseY);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        // 先给底下那排按钮；其余都交给示范：点步骤跳步、点播放暂停、在画面上按住拖动转视角。
        if (super.mouseClicked(event, doubleClick)) {
            return true;
        }
        return view.clicked(event.x(), event.y(), event.button());
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        return view.dragged(dx, dy) || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return view.released() || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        return view.scrolled(mouseX, mouseY, scrollY);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        return view.keyPressed(event.key()) || super.keyPressed(event);
    }

    @Override
    public void removed() {
        view.close();
        super.removed();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean isInGameUi() {
        return true;
    }

    /** 正在画的那一面。 */
    V view() {
        return view;
    }
}
