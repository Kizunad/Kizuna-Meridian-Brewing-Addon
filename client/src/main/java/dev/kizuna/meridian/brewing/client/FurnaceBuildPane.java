package dev.kizuna.meridian.brewing.client;

import dev.kizuna.inventoryui.client.scene.ScenePane;
import dev.kizuna.inventoryui.client.scene.SceneScript;
import dev.kizuna.meridian.brewing.protocol.pb.FurnaceBlueprint;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.ToIntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * 炉子的用法：三阶药炉和二、三阶丹炉各一段怎么放、怎么用的立体示范，底下一排按钮换着看。点到搭坏了的旧药炉时多一面
 * 「不对的格子」，整座炉按图样画出来，不对的格子套红框，可以切到某一层单看。
 */
public final class FurnaceBuildPane implements GlassSubview {
    /** 「不对的格子」那一面的编号；一、二、三阶就用阶数。 */
    public static final int FAULTS = 0;
    /** 二阶丹炉那一面的编号，排在三阶药炉后面；三阶丹炉跟着它。 */
    public static final int PILL_FURNACE = BrewScenes.TIERS + 1;
    public static final int GREAT_PILL_FURNACE = PILL_FURNACE + 1;
    private static final int PILL_FIRST_TIER = 2;
    private static final String KEY = BrewNames.SCREEN + "demo.build.";
    private static final int GAP = 4;
    private static final int BUTTON_HEIGHT = 16;
    private static final int BACK_WIDTH = 56;
    /** 各阶按钮至少这么宽；字长的按字宽放宽，两边再各留 {@link #TAB_PADDING}。 */
    private static final int TAB_WIDTH = 76;
    private static final int TAB_PADDING = 6;
    /** 一排放不下各按钮的整行字时，按钮加高到放得下两行字。 */
    private static final int TALL_HEIGHT = 22;
    private final Glass.Box box;
    private final Optional<FurnaceBlueprint> blueprint;
    private int shown;
    private int rowHeight = BUTTON_HEIGHT;
    private Optional<ScenePane> scene = Optional.empty();

    /**
     * @param tier 先看哪一阶；带了 blueprint 时先看「不对的格子」
     */
    FurnaceBuildPane(Glass.Box box, int tier, Optional<FurnaceBlueprint> blueprint) {
        this.box = box;
        this.blueprint = blueprint;
        show(blueprint.isPresent() ? FAULTS : tier);
    }

    private void show(int page) {
        // 换一面就换一份示范，旧的那份先关掉；这一阶的示范没读到时画面空着，按钮照常能换。
        scene.ifPresent(ScenePane::close);
        shown = page;
        Optional<SceneScript> script = page == FAULTS ? blueprint.map(BrewScenes::faults)
                : page >= PILL_FURNACE ? BrewScenes.buildPillFurnace(pillTier(page)) : BrewScenes.build(page);
        scene = script.map(found -> new ScenePane(found, BrewScenes.THEME));
    }

    @Override
    public Component title() {
        return Component.translatable(KEY + (shown >= PILL_FURNACE ? "pill_title" : "title"));
    }

    @Override
    public List<GlassButton> buttons(Runnable back) {
        // 左边「返回」，右边一排是各阶；有不对的格子时它排在最前。各阶按钮按字宽放，
        // 一排放不下（英文长、又多了「不对的格子」）时按钮加高、字折两行，先保证各自的两行字放得下。
        List<Integer> pages = new ArrayList<>();
        if (blueprint.isPresent()) {
            pages.add(FAULTS);
        }
        for (int tier = 1; tier <= BrewScenes.TIERS; tier++) {
            pages.add(tier);
        }
        pages.add(PILL_FURNACE);
        pages.add(GREAT_PILL_FURNACE);
        Font font = Minecraft.getInstance().font;
        int[] widths = tabWidths(pages.stream().mapToInt(page -> font.width(label(page))).toArray(),
                pages.stream().mapToInt(page -> twoLineWidth(label(page).getString(), font::width)).toArray(),
                box.width() - BACK_WIDTH - GAP * pages.size());
        rowHeight = fitsOneLine(font, pages, widths) ? BUTTON_HEIGHT : TALL_HEIGHT;
        List<GlassButton> buttons = new ArrayList<>();
        int y = box.bottom() - rowHeight;
        buttons.add(new GlassButton(new Glass.Box(box.x(), y, BACK_WIDTH, rowHeight),
                Component.translatable(KEY + "back"), pressed -> back.run()));
        int x = box.right() - java.util.Arrays.stream(widths).sum() - (pages.size() - 1) * GAP;
        for (int index = 0; index < pages.size(); index++) {
            int page = pages.get(index);
            buttons.add(new GlassButton(new Glass.Box(x, y, widths[index], rowHeight), label(page),
                    pressed -> show(page), () -> shown == page));
            x += widths[index] + GAP;
        }
        return buttons;
    }

    /**
     * 各阶按钮的宽：每个取字宽加两边留白，不窄于 {@link #TAB_WIDTH}。加起来超过 room 时折两行，
     * 每个先给够自己两行字的宽，剩下的平分；连两行都放不下才按两行字的宽按比例分。
     *
     * @param labelWidths 各按钮整行字的宽
     * @param twoLineWidths 各按钮的字折成两行时较长那行的宽，见 {@link #twoLineWidth}
     * @param room 各阶按钮（不含它们之间的空隙）一共能占多宽
     */
    static int[] tabWidths(int[] labelWidths, int[] twoLineWidths, int room) {
        int[] widths = new int[labelWidths.length];
        int total = 0;
        int needed = 0;
        for (int index = 0; index < labelWidths.length; index++) {
            widths[index] = Math.max(TAB_WIDTH, labelWidths[index] + (GlassButton.LABEL_MARGIN + TAB_PADDING) * 2);
            total += widths[index];
            needed += twoLineWidths[index] + GlassButton.LABEL_MARGIN * 2;
        }
        if (total <= room) {
            return widths;
        }
        // 只按整行字宽的比例分时，「Tier 3 automatic」这种前半行长的会分不够，字被截断。
        int spare = Math.max(0, room - needed) / widths.length;
        for (int index = 0; index < widths.length; index++) {
            int need = twoLineWidths[index] + GlassButton.LABEL_MARGIN * 2;
            widths[index] = needed > room ? need * room / needed : need + spare;
        }
        return widths;
    }

    /** 一句字在空格处折成两行，较长那行最少要多宽；没有空格的不折，就是整句的宽。 */
    static int twoLineWidth(String label, ToIntFunction<String> width) {
        int best = width.applyAsInt(label);
        for (int space = label.indexOf(' '); space >= 0; space = label.indexOf(' ', space + 1)) {
            int longer = Math.max(width.applyAsInt(label.substring(0, space)),
                    width.applyAsInt(label.substring(space + 1)));
            best = Math.min(best, longer);
        }
        return best;
    }

    private static boolean fitsOneLine(Font font, List<Integer> pages, int[] widths) {
        for (int index = 0; index < pages.size(); index++) {
            if (font.width(label(pages.get(index))) > widths[index] - GlassButton.LABEL_MARGIN * 2) {
                return false;
            }
        }
        return true;
    }

    private static int pillTier(int page) {
        return page - PILL_FURNACE + PILL_FIRST_TIER;
    }

    private static Component label(int page) {
        String name = page == FAULTS ? "faults" : page >= PILL_FURNACE ? "pill_tier" + pillTier(page) : "tier" + page;
        return Component.translatable(KEY + name);
    }

    @Override
    public void draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        // 示范面板占按钮那一排以上的全部地方。
        int height = box.height() - rowHeight - GAP;
        scene.ifPresent(pane -> pane.extract(graphics, box.x(), box.y(), box.width(), height, mouseX, mouseY));
    }

    @Override
    public boolean clicked(double mouseX, double mouseY, int button) {
        return scene.isPresent() && scene.get().mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean dragged(double dx, double dy) {
        return scene.isPresent() && scene.get().mouseDragged(dx, dy);
    }

    @Override
    public boolean released() {
        return scene.isPresent() && scene.get().mouseReleased();
    }

    @Override
    public boolean scrolled(double mouseX, double mouseY, double amount) {
        return scene.isPresent() && scene.get().mouseScrolled(mouseX, mouseY, amount);
    }

    @Override
    public boolean keyPressed(int key) {
        return scene.isPresent() && scene.get().keyPressed(key);
    }

    @Override
    public void close() {
        scene.ifPresent(ScenePane::close);
        scene = Optional.empty();
    }

    /** 现在看的是哪一面：{@link #FAULTS}、药炉的阶数，{@link #PILL_FURNACE} 或 {@link #GREAT_PILL_FURNACE}。 */
    public int shown() {
        return shown;
    }

    /** 换到某一面，和点底下那排按钮一样。 */
    public void select(int page) {
        show(page);
    }

    /** 这一面的示范面板；示范没读到时为空。客户端场景拿它核对画面。 */
    public Optional<ScenePane> scene() {
        return scene;
    }
}
