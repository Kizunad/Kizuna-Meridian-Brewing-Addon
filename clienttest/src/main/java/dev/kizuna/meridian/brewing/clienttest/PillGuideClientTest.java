package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.inventoryui.workspace.UiVersion;
import java.lang.reflect.Field;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.gui.screens.dialog.DialogScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.Slot;

/**
 * 图鉴「丹药」一节和丹丸、丹方的悬浮说明，新旧两套界面各拍一遍：
 * 从炼药图鉴页点「丹药」翻到那一页，拍开头和往下滚的几屏；再打开背包指着一颗丹、一张丹方。
 */
public final class PillGuideClientTest implements FabricClientGameTest {
    private static final String SCENE = "pill_guide";
    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;
    private static final int PAGES = 26;
    private static final int SCROLL = -12;
    private static final int SLOT_CENTER = 8;
    /** 快捷栏头几格在原版背包菜单里的格号。 */
    private static final int FIRST_HOTBAR_SLOT = 36;
    private static final List<String> ITEMS = List.of(
            "meridian_brewing:pill[meridian_brewing:pill_recipe=\"houji\"]",
            "meridian_brewing:pill_scroll[meridian_brewing:pill_recipe=\"jingang\"]",
            "meridian_brewing:pill[meridian_brewing:pill_recipe=\"bigu\"]");
    private static final List<String> SHOTS = List.of("pill", "scroll", "timed");

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            stage.clear();
            stage.play();
            stage.command("gamemode survival @a");
            for (int slot = 0; slot < ITEMS.size(); slot++) {
                stage.command("item replace entity @a hotbar." + slot + " with " + ITEMS.get(slot));
            }
            for (UiVersion version : List.of(UiVersion.MODERN, UiVersion.CLASSIC)) {
                context.runOnClient(client -> InventoryUiClient.runtime().uiVersion(version));
                stage.settle();
                guide(context, stage, version.id());
                tooltips(context, stage, version.id());
            }
        }
    }

    private static void guide(ClientGameTestContext context, Stage stage, String version) {
        stage.command("dialog show @a meridian_brewing:herbs_guide");
        context.waitForScreen(DialogScreen.class);
        stage.settle();
        stage.shoot("pill_guide_" + version + "_0_entry");
        stage.clickButton("guide.meridian_brewing.pills.open");
        context.waitFor(client -> client.gui.screen() instanceof DialogScreen<?> screen
                && screen.getTitle().getString().equals(
                        net.minecraft.network.chat.Component.translatable("guide.meridian_brewing.pills.title").getString()));
        context.getInput().setCursorPos(WIDTH / 2.0, HEIGHT / 2.0);
        for (int page = 1; page <= PAGES; page++) {
            stage.settle();
            stage.shoot("pill_guide_" + version + "_" + page);
            context.getInput().scroll(SCROLL);
        }
        context.setScreen(() -> null);
    }

    private static void tooltips(ClientGameTestContext context, Stage stage, String version) {
        context.getInput().pressKey(options -> options.keyInventory);
        context.waitForScreen(InventoryScreen.class);
        stage.settle();
        for (int index = 0; index < ITEMS.size(); index++) {
            int slot = FIRST_HOTBAR_SLOT + index;
            stage.hover(context.computeOnClient(client -> {
                var screen = (InventoryScreen) client.gui.screen();
                Slot target = screen.getMenu().getSlot(slot);
                return new ScreenPosition((int) screenField(screen, "leftPos") + target.x + SLOT_CENTER,
                        (int) screenField(screen, "topPos") + target.y + SLOT_CENTER);
            }));
            stage.settle();
            // 没指着那一格就拍不到悬浮说明，不能让空图算过。
            boolean pointed = context.computeOnClient(client -> {
                var screen = (InventoryScreen) client.gui.screen();
                return screenField(screen, "hoveredSlot") == screen.getMenu().getSlot(slot)
                        && screen.getMenu().getSlot(slot).hasItem();
            });
            if (!pointed) {
                throw new AssertionError(version + " 界面里鼠标没指着第 " + slot + " 格的东西");
            }
            stage.shoot("pill_tooltip_" + version + "_" + SHOTS.get(index));
        }
        context.setScreen(() -> null);
    }

    private static Object screenField(InventoryScreen screen, String name) {
        // 背包界面会挪格子的位置，原版没有公开左上角和指着的格子，只在截图夹具里读受保护字段。
        try {
            Field field = AbstractContainerScreen.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(screen);
        } catch (ReflectiveOperationException missing) {
            throw new IllegalStateException("原版 AbstractContainerScreen 没有 " + name + " 字段", missing);
        }
    }
}
