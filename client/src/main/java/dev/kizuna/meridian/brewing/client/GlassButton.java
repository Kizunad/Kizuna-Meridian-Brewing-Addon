package dev.kizuna.meridian.brewing.client;

import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** 琉璃样式的按钮：点击、键盘和旁白都沿用原版按钮，只换画法；选中与否每帧向所属画面问。 */
final class GlassButton extends Button {
    /** 字离按钮左右边各留这么多。 */
    static final int LABEL_MARGIN = 3;
    private static final BooleanSupplier NEVER = () -> false;
    private final BooleanSupplier selected;

    GlassButton(Glass.Box box, Component message, OnPress onPress) {
        this(box, message, onPress, NEVER);
    }

    GlassButton(Glass.Box box, Component message, OnPress onPress, BooleanSupplier selected) {
        super(box.x(), box.y(), box.width(), box.height(), message, onPress, DEFAULT_NARRATION);
        this.selected = selected;
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
        // 字居中；一行放不下时，按钮够高就折成两行，不够高才截断。不可用时字和边都淡下去。
        Font font = Minecraft.getInstance().font;
        Glass.Box box = new Glass.Box(getX(), getY(), getWidth(), getHeight());
        Glass.button(graphics, box, face());
        List<FormattedCharSequence> lines = labelLines(font, getMessage(), getWidth(), getHeight());
        int y = getY() + (getHeight() - font.lineHeight * lines.size()) / 2 + 1;
        int color = active ? Glass.TEXT : Glass.FAINT;
        for (FormattedCharSequence line : lines) {
            Glass.text(graphics, font, line, getX() + (getWidth() - font.width(line)) / 2, y, color);
            y += font.lineHeight;
        }
    }

    /** 按钮上画出来的几行字：放得下就一行；放不下且按钮高得下两行就折行；都不行才截断。 */
    static List<FormattedCharSequence> labelLines(Font font, Component message, int width, int height) {
        int inner = width - LABEL_MARGIN * 2;
        int rows = Math.max(1, (height - 2) / font.lineHeight);
        if (font.width(message) <= inner || rows < 2) {
            return List.of(Glass.clip(font, message, inner));
        }
        return Glass.wrap(font, message, inner, rows);
    }

    Glass.Face face() {
        if (!active) {
            return Glass.Face.DISABLED;
        }
        if (selected.getAsBoolean()) {
            return Glass.Face.SELECTED;
        }
        return isHoveredOrFocused() ? Glass.Face.HOVERED : Glass.Face.IDLE;
    }
}
