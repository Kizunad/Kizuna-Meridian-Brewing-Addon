package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.client.FurnaceBuildScreen;
import dev.kizuna.meridian.brewing.protocol.pb.FurnaceBlueprint;
import dev.kizuna.meridian.brewing.protocol.pb.FurnaceCell;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

/**
 * 「药炉怎么搭」底下那排按钮在英文下放不放得下（orch 12-14 打包预演：Tier 1 furna… / Tier 3 autom… 被截断）。
 * 英文界面，原版默认窗口 854×480 按界面比例 2（能缩到的最小界面）和 1 各开一次，再按 1280×720、比例 3 开一次；
 * 只看三阶的一排，和点到没成形的药炉时多出「不对的格子」的一排，各核对：每个按钮的字整句画得下（按钮高得下两行时可折两行）、
 * 按钮不出屏幕、彼此不叠。最后换回中文，不影响后面的场景。
 */
public final class BuildTabsClientTest implements FabricClientGameTest {
    private static final String ENGLISH = "en_us";
    private static final String CHINESE = "zh_cn";
    private static final int RELOAD_TICKS = 1200;
    private static final int SETTLE_TICKS = 10;
    /** 和 GlassButton 的 LABEL_MARGIN 一样：字离按钮左右边各 3。 */
    private static final int LABEL_MARGIN = 3;
    private static final List<Size> SIZES = List.of(new Size(854, 480, 2), new Size(854, 480, 1), new Size(1280, 720, 3));

    private record Size(int width, int height, int scale) {
        String name() {
            return width + "x" + height + "_s" + scale;
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected("build_tabs")) {
            return;
        }
        context.getInput().resizeWindow(SIZES.getFirst().width(), SIZES.getFirst().height());
        try (var world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            int before = stage.guiScale(SIZES.getFirst().scale());
            language(context, ENGLISH);
            List<String> failures = new ArrayList<>();
            try {
                for (Size size : SIZES) {
                    context.getInput().resizeWindow(size.width(), size.height());
                    stage.guiScale(size.scale());
                    for (boolean faults : new boolean[] {false, true}) {
                        String name = "build_tabs_" + size.name() + (faults ? "_faults" : "");
                        context.runOnClient(client -> client.gui.setScreen(screen(faults)));
                        context.waitTicks(SETTLE_TICKS);
                        stage.shoot(name);
                        context.computeOnClient(BuildTabsClientTest::problems)
                                .forEach(problem -> failures.add(name + "：" + problem));
                        context.runOnClient(client -> client.gui.setScreen(null));
                        context.waitTicks(SETTLE_TICKS);
                    }
                }
            } finally {
                language(context, CHINESE);
                stage.guiScale(before);
            }
            if (!failures.isEmpty()) {
                throw new AssertionError("搭法按钮放不下：\n" + String.join("\n", failures));
            }
        }
    }

    /** 和炉窗、药方书里点「搭法」一样先看一阶；faults 时和点到没成形的药炉一样多一面「不对的格子」。 */
    private static Screen screen(boolean faults) {
        Optional<FurnaceBlueprint> blueprint = Optional.empty();
        if (faults) {
            blueprint = Optional.of(FurnaceBlueprint.newBuilder()
                    .setStructure("meridian_brewing:furnace_tier1")
                    .setTier(1)
                    .addFaults(FurnaceCell.newBuilder().setX(0).setY(6).setZ(4))
                    .setFaultCount(1)
                    .build());
        }
        try {
            var constructor = FurnaceBuildScreen.class.getDeclaredConstructor(int.class, Optional.class, Screen.class);
            constructor.setAccessible(true);
            return constructor.newInstance(1, blueprint, null);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("开不了搭法画面", failure);
        }
    }

    private static List<String> problems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        Screen screen = client.gui.screen();
        if (!(screen instanceof FurnaceBuildScreen)) {
            problems.add("搭法画面没开：" + screen);
            return problems;
        }
        var font = client.font;
        List<AbstractWidget> buttons = new ArrayList<>();
        screen.children().forEach(child -> {
            if (child instanceof AbstractWidget widget && widget.visible) {
                buttons.add(widget);
            }
        });
        if (buttons.size() < 4) {
            problems.add("按钮只有 " + buttons.size() + " 个");
        }
        for (AbstractWidget button : buttons) {
            String label = button.getMessage().getString();
            int inner = button.getWidth() - LABEL_MARGIN * 2;
            int rows = Math.max(1, (button.getHeight() - 2) / font.lineHeight);
            int lines = font.width(button.getMessage()) <= inner ? 1 : font.split(button.getMessage(), inner).size();
            if (lines > rows) {
                problems.add("「" + label + "」宽 " + font.width(button.getMessage()) + "，按钮里只放得下 " + rows
                        + " 行、每行 " + inner);
            }
            if (button.getX() < 0 || button.getY() < 0 || button.getRight() > screen.width
                    || button.getBottom() > screen.height) {
                problems.add("「" + label + "」出了屏幕");
            }
            for (AbstractWidget other : buttons) {
                if (other != button && button.getX() < other.getRight() && other.getX() < button.getRight()
                        && button.getY() < other.getBottom() && other.getY() < button.getBottom()) {
                    problems.add("「" + label + "」和「" + other.getMessage().getString() + "」叠在一起");
                }
            }
        }
        return problems;
    }

    /** 和在语言设置里换语言一样：记下选择、重载资源，等加载遮罩也收掉。 */
    private static void language(ClientGameTestContext context, String code) {
        CompletableFuture<Void> reload = context.computeOnClient(client -> {
            client.options.languageCode = code;
            client.getLanguageManager().setSelected(code);
            return client.reloadResourcePacks();
        });
        context.waitFor(client -> reload.isDone() && client.gui.overlay() == null, RELOAD_TICKS);
    }
}
