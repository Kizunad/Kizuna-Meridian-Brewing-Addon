package dev.kizuna.meridian.brewing.client;

import dev.kizuna.meridian.brewing.protocol.pb.BrewTimeline;
import dev.kizuna.meridian.brewing.protocol.pb.FurnaceRequest;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.BookViewScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * 药方卷轴和《熬药总纲》翻开的书：原版书本界面，只在最后一页多出按钮。药方有「炼法」和「用法」两颗；
 * 总纲不是哪一张方，只有「用法」一颗，摆在头一格。
 *
 * <p>按钮摆在翻页箭头那一排、正文最后一行的下方：末页没有「下一页」箭头，那块地方空着，不压正文；
 * 只有一页的药方翻开就在末页，直接看得到。原版不公开当前页码，这里跟着翻页、跳页各记一份，只用来决定按钮显不显示。</p>
 *
 * <p>点了以后向服务端要这张方的一套手熬步骤（服务端核对手里确实拿着这张卷轴），收到再打开演示；
 * 从演示返回时还是这一个画面，页码不变。读没读过由服务端在右键卷轴时记，这里不发任何「看完了」。
 * 「用法」是几座炉怎么放、怎么用的立体示范，只在本机看，不问服务端（见 {@link FurnaceBuildScreen}）。</p>
 */
public final class RecipeBookScreen extends BookViewScreen {
    private static final Component LABEL = Component.translatable(BrewNames.SCREEN + "furnace.steps");
    private static final Component BUILD_LABEL = Component.translatable(BrewNames.SCREEN + "demo.build.open");
    /** 和原版书本界面一致：书页贴图宽 192，贴图顶边在屏幕上方 2 像素。 */
    private static final int BOOK_TOP = 2;
    /** 「上一页」箭头右边到正文右边线之间的那一段，高度和箭头一样。 */
    private static final int BUTTON_X = 70;
    private static final int BUTTON_Y = 157;
    private static final int BUTTON_WIDTH = 38;
    private static final int BUTTON_GAP = 2;
    private static final int BUTTON_HEIGHT = 13;
    /** 翻开的是哪一张药方；总纲没有。 */
    private final Optional<String> recipe;
    private final int lastPage;
    private int page;
    private Optional<Button> stepsButton = Optional.empty();
    private Button buildButton;

    private RecipeBookScreen(BookAccess pages, Optional<String> recipe) {
        super(pages);
        this.recipe = recipe;
        lastPage = pages.getPageCount() - 1;
    }

    /** 一张药方的书：末页有「炼法」和「用法」。 */
    static RecipeBookScreen recipe(BookAccess pages, String document) {
        return new RecipeBookScreen(pages, Optional.of(document));
    }

    /** 《熬药总纲》：末页只有「用法」。 */
    static RecipeBookScreen manual(BookAccess pages) {
        return new RecipeBookScreen(pages, Optional.empty());
    }

    static void register() {
        // 药方书要来的步骤菜单号是 0；只在书还开着、要的又正是这一篇时打开演示。
        FurnaceClientData.STEPS.register(steps -> {
            if (steps.getMenu() == 0 && Minecraft.getInstance().gui.screen() instanceof RecipeBookScreen book) {
                book.show(steps);
            }
        });
    }

    @Override
    protected void init() {
        // 从演示返回、窗口尺寸变化都会重进这里：按钮重摆，显不显示照记着的页码。
        super.init();
        int next = (width - IMAGE_WIDTH) / 2 + BUTTON_X;
        stepsButton = Optional.empty();
        if (recipe.isPresent()) {
            String document = recipe.orElseThrow();
            Button steps = addRenderableWidget(Button.builder(LABEL, pressed -> requestSteps(document))
                    .bounds(next, BOOK_TOP + BUTTON_Y, BUTTON_WIDTH, BUTTON_HEIGHT)
                    .build());
            stepsButton = Optional.of(steps);
            next += BUTTON_WIDTH + BUTTON_GAP;
        }
        buildButton = addRenderableWidget(Button.builder(BUILD_LABEL,
                        pressed -> minecraft.gui.setScreen(new FurnaceBuildScreen(this)))
                .bounds(next, BOOK_TOP + BUTTON_Y, BUTTON_WIDTH, BUTTON_HEIGHT)
                .build());
        showButtons();
    }

    private void showButtons() {
        // 按钮只在末页露面，几颗同显同隐。
        boolean last = page == lastPage;
        stepsButton.ifPresent(button -> button.visible = last);
        buildButton.visible = last;
    }

    private static void requestSteps(String document) {
        // 篇名就是服务端让翻开的那一篇，和卷轴上的药方路径相同。
        FurnaceRequest request = FurnaceRequest.newBuilder()
                .setBook(document)
                .build();
        FurnaceClientData.request(request);
    }

    private void show(BrewTimeline steps) {
        // 回来的步骤不是这本书的药方就不打开：总纲没有药方，换过书的旧回包也对不上。
        if (recipe.filter(steps.getChoice().getRecipe()::equals).isPresent()) {
            minecraft.gui.setScreen(new BrewStepsScreen(steps, this));
        }
    }

    @Override
    protected void pageBack() {
        super.pageBack();
        turned(page - 1);
    }

    @Override
    protected void pageForward() {
        super.pageForward();
        turned(page + 1);
    }

    @Override
    public boolean setPage(int wanted) {
        boolean changed = super.setPage(wanted);
        turned(wanted);
        return changed;
    }

    private void turned(int wanted) {
        // 原版把页码夹在首页和末页之间，这里照样夹；界面还没建好时只记页码。
        page = Mth.clamp(wanted, 0, lastPage);
        if (buildButton != null) {
            showButtons();
        }
    }

    /** 现在翻到第几页，从 0 数。 */
    public int page() {
        return page;
    }

    /** 这一页有没有「炼法」；总纲哪一页都没有。 */
    public boolean offersSteps() {
        return stepsButton.filter(button -> button.visible).isPresent();
    }

    /** 这一页有没有「用法」。 */
    public boolean offersBuild() {
        return buildButton.visible;
    }
}
