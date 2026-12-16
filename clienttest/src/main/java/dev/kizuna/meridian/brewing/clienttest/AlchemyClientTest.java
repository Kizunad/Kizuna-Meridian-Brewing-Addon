package dev.kizuna.meridian.brewing.clienttest;

import com.mojang.blaze3d.platform.Window;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.creativetab.v1.FabricCreativeModeInventoryScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * 炼丹的图标和炉面：一阶丹炉（炉心坐在点着的营火上）正面、斜看、俯看，炉心单放从下往上看底板；
 * 再打开创造栏炼药页滚到底，拍丹炉炉心、六种丹、丹渣那一排，光标指一颗养心丹看名字。
 */
public final class AlchemyClientTest implements FabricClientGameTest {
    private static final String SCENE = "alchemy";
    private static final int WINDOW_WIDTH = 1280;
    private static final int WINDOW_HEIGHT = 960;
    private static final String FURNACE = "meridian_brewing:pill_furnace";
    private static final String CAMPFIRE = "minecraft:campfire[lit=true]";
    private static final BlockPos CORE = new BlockPos(0, 1, 0);
    /** 单放的炉心离地三格，从它正下方斜着往上看底板。 */
    private static final BlockPos FLOATING = new BlockPos(0, 3, 0);
    private static final Vec3 FRONT = new Vec3(0, 0.4, 2.4);
    private static final Vec3 OBLIQUE = new Vec3(1.7, 1.2, 1.7);
    private static final Vec3 ABOVE = new Vec3(0, 2.2, 0.5);
    private static final Vec3 BELOW = new Vec3(0.6, -2.2, 0.9);
    private static final Identifier CREATIVE_TAB = Identifier.fromNamespaceAndPath("meridian_brewing", "brewing");
    private static final Identifier PILL_RECIPE = Identifier.fromNamespaceAndPath("meridian_brewing", "pill_recipe");
    private static final String HOVERED_PILL = "yangxin";
    private static final double SCROLL_TO_END = -20.0;
    private static final int CREATIVE_WIDTH = 195;
    private static final int CREATIVE_HEIGHT = 136;
    private static final int SLOT_CENTER = 8;

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            furnaceOnFire(stage);
            furnaceBottom(stage);
            creativeRow(context, stage);
        }
    }

    private static void furnaceOnFire(Stage stage) {
        // 一阶：炉心直接坐在一座点着的营火上。
        stage.clear();
        stage.place(BlockPos.ZERO, CAMPFIRE);
        stage.place(CORE, FURNACE);
        Vec3 center = stage.center(CORE);
        stage.look(center.add(FRONT), center);
        stage.shoot("alchemy_furnace_front");
        stage.look(center.add(OBLIQUE), center);
        stage.shoot("alchemy_furnace_oblique");
        stage.look(center.add(ABOVE), center);
        stage.shoot("alchemy_furnace_above");
    }

    private static void furnaceBottom(Stage stage) {
        stage.clear();
        stage.place(FLOATING, FURNACE);
        Vec3 center = stage.center(FLOATING);
        stage.look(center.add(BELOW), center);
        stage.shoot("alchemy_furnace_below");
    }

    private static void creativeRow(ClientGameTestContext context, Stage stage) {
        // 炼丹排在炼药页最后，滚到底才看得到。
        stage.clear();
        stage.play();
        context.getInput().pressKey(options -> options.keyInventory);
        context.waitForScreen(CreativeModeInventoryScreen.class);
        CreativeModeTab tab = BuiltInRegistries.CREATIVE_MODE_TAB.getOptional(CREATIVE_TAB).orElseThrow();
        boolean selected = context.computeOnClient(
                client -> ((FabricCreativeModeInventoryScreen) client.gui.screen()).setSelectedTab(tab));
        if (!selected) {
            throw new AssertionError("创造页没有切到炼药页");
        }
        context.getInput().setCursorPos(0, 0);
        context.getInput().scroll(SCROLL_TO_END);
        stage.settle();
        stage.shoot("alchemy_creative_tab");
        DataComponentType<?> recipe = BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(PILL_RECIPE).orElseThrow();
        hover(context, stack -> HOVERED_PILL.equals(stack.get(recipe)));
        stage.settle();
        stage.shoot("alchemy_creative_tooltip_" + HOVERED_PILL);
        context.setScreen(() -> null);
    }

    private static void hover(ClientGameTestContext context, Predicate<ItemStack> wanted) {
        // 光标移到界面里第一格符合条件的物品中间；格子坐标相对居中的界面左上角，换算成窗口坐标。
        Vec2 cursor = context.computeOnClient(client -> {
            Window window = client.getWindow();
            var screen = (AbstractContainerScreen<?>) client.gui.screen();
            Slot slot = screen.getMenu().slots.stream()
                    .filter(candidate -> wanted.test(candidate.getItem()))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("创造页上看不到要指的丹"));
            float scale = (float) window.getScreenWidth() / window.getGuiScaledWidth();
            int left = (window.getGuiScaledWidth() - CREATIVE_WIDTH) / 2;
            int top = (window.getGuiScaledHeight() - CREATIVE_HEIGHT) / 2;
            return new Vec2((left + slot.x + SLOT_CENTER) * scale, (top + slot.y + SLOT_CENTER) * scale);
        });
        context.getInput().setCursorPos(cursor.x, cursor.y);
    }
}
