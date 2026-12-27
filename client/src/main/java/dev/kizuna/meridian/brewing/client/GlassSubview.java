package dev.kizuna.meridian.brewing.client;

import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * 盖在琉璃底板上的一面立体示范：炼法步骤、炉子的用法。炉窗把它当子视图换进来，独立画面整块只画它；
 * 鼠标和按键原样转给它，它不要的再由画面自己处理。
 */
interface GlassSubview extends AutoCloseable {
    /** 底板标题栏写的字。 */
    Component title();

    /** 这一面自己的按钮，由画面加进控件里；back 是「返回」要做的事。 */
    List<GlassButton> buttons(Runnable back);

    void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY);

    boolean clicked(double mouseX, double mouseY, int button);

    boolean dragged(double dx, double dy);

    boolean released();

    boolean scrolled(double mouseX, double mouseY, double amount);

    boolean keyPressed(int key);

    @Override
    void close();
}
