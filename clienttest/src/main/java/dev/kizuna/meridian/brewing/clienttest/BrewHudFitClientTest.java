package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.client.FurnaceClientData;
import dev.kizuna.meridian.brewing.clienttest.FurnaceWindowClientTest.Play;
import dev.kizuna.meridian.brewing.server.BrewKind;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Hud;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * 手熬时动作栏的进度行（orch 12-14 回归看图：长句比屏幕宽、两头被切，还压在铜釜窗里的字后面）。
 * 先开着铜釜窗起熬：窗开着时动作栏不出进度行。再关窗，在原版默认窗口 854×480 按界面比例 2（能缩到的最小界面，427×240）
 * 和 1 各看一次，再按回归截图那一档 1280×720、比例 3 看一次：进度行整行放得下、不出屏幕、不压快捷栏。
 */
public final class BrewHudFitClientTest implements FabricClientGameTest {
    private static final BlockPos FIRE = BlockPos.ZERO;
    private static final BlockPos POT = FIRE.above();
    private static final BlockPos STAND = new BlockPos(0, 0, 2);
    private static final String PREFIX = "meridian_brewing:";
    private static final String RECIPE = BrewKind.METAL_ELIXIR.path();
    private static final String PROGRESS = "message.meridian_brewing.progress.temperature";
    private static final int TIMEOUT = 800;
    /** 窗开着熬这么久，动作栏都不该出进度行（进度一秒一行）。 */
    private static final int OPEN_WINDOW_TICKS = 70;
    /** 换尺寸以后等一行新的进度。 */
    private static final int LINE_TIMEOUT = 60;
    /** 原版把动作栏画在离底边 68 处，字的上沿再往上 4。 */
    private static final int OVERLAY_FROM_BOTTOM = 72;
    /** 原版快捷栏高 22，宽 182。 */
    private static final int HOTBAR_HEIGHT = 22;
    private static final int HOTBAR_WIDTH = 182;
    /** 左右各留这么多，不贴屏幕边。 */
    private static final int EDGE = 4;
    private static final Field MESSAGE = hudField("overlayMessageString");
    private static final Field REMAINING = hudField("overlayMessageTime");
    private static final List<Size> SIZES = List.of(new Size(854, 480, 2), new Size(854, 480, 1), new Size(1280, 720, 3));

    private record Size(int width, int height, int scale) {
        String name() {
            return width + "x" + height + "_s" + scale;
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected("hud_fit")) {
            return;
        }
        context.getInput().resizeWindow(SIZES.getFirst().width(), SIZES.getFirst().height());
        try (var world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            int before = stage.guiScale(SIZES.getFirst().scale());
            Play play = new Play(context, stage);
            List<String> failures = new ArrayList<>();
            stage.clear();
            stage.play();
            stage.command("gamemode survival @a");
            stage.command("meridian opening complete @a all");
            stage.command("execute as @a run meridian qi fill");
            stage.command("meridian progression recipes learn @a " + RECIPE);
            stage.command("meridian technique learn @a meridian_brewing:brewing_basics");
            stage.place(FIRE, "minecraft:campfire");
            stage.place(POT, PREFIX + "copper_cauldron");
            stage.look(stage.eye(STAND), stage.center(POT));
            use(stage, "minecraft:water_bucket");
            use(stage, "minecraft:iron_nugget");
            use(stage, "minecraft:glowstone_dust");

            // 窗开着起熬：进度都在窗里，动作栏不出那一行。
            stage.hand("weapon.mainhand", "minecraft:air");
            stage.pause(4);
            FurnaceWindowClientTest.open(play, stage.block(POT));
            BrewPlayScenes.cast(stage);
            context.waitFor(client -> FurnaceClientData.view(client.player.containerMenu.containerId)
                    .map(view -> view.getClock().getManual() && view.getClock().getPhase().equals("BREWING"))
                    .orElse(false), TIMEOUT);
            boolean seen = false;
            for (int tick = 0; tick < OPEN_WINDOW_TICKS; tick++) {
                context.waitTick();
                seen |= context.computeOnClient(client -> progressShown(client.gui.hud));
            }
            stage.shoot("hud_fit_window_open");
            if (seen) {
                failures.add("铜釜窗开着时动作栏还在出进度行："
                        + context.computeOnClient(client -> text(client.gui.hud)));
            }
            FurnaceWindowClientTest.close(play);

            for (Size size : SIZES) {
                context.getInput().resizeWindow(size.width(), size.height());
                stage.guiScale(size.scale());
                context.runOnClient(client -> clear(client.gui.hud));
                context.waitFor(client -> progressShown(client.gui.hud), LINE_TIMEOUT);
                stage.shoot("hud_fit_" + size.name());
                context.computeOnClient(BrewHudFitClientTest::problems)
                        .forEach(problem -> failures.add(size.name() + "：" + problem));
            }
            stage.guiScale(before);
            if (!failures.isEmpty()) {
                throw new AssertionError("熬药动作栏放不下：\n" + String.join("\n", failures));
            }
        }
    }

    private static List<String> problems(Minecraft client) {
        List<String> problems = new ArrayList<>();
        int width = client.getWindow().getGuiScaledWidth();
        int height = client.getWindow().getGuiScaledHeight();
        Component line = message(client.gui.hud);
        int lineWidth = client.font.width(line);
        int left = (width - lineWidth) / 2;
        int top = height - OVERLAY_FROM_BOTTOM;
        if (lineWidth > width - EDGE * 2 || left < EDGE) {
            problems.add("进度行宽 " + lineWidth + "，屏幕只有 " + width + "：「" + line.getString() + "」");
        }
        if (top < 0 || top + client.font.lineHeight > height) {
            problems.add("进度行出了屏幕：上沿 " + top + "，屏幕高 " + height);
        }
        int hotbarLeft = (width - HOTBAR_WIDTH) / 2;
        boolean overHotbar = top + client.font.lineHeight > height - HOTBAR_HEIGHT
                && left < hotbarLeft + HOTBAR_WIDTH && hotbarLeft < left + lineWidth;
        if (overHotbar) {
            problems.add("进度行压在快捷栏上");
        }
        return problems;
    }

    private static void use(Stage stage, String item) {
        stage.hand("weapon.mainhand", item);
        stage.pause(4);
        stage.use();
        stage.settle();
    }

    /** 动作栏这会儿亮着，而且是熬药进度那一行。 */
    private static boolean progressShown(Hud hud) {
        Component line = message(hud);
        return line != null && remaining(hud) > 0 && keys(line).contains(PROGRESS);
    }

    private static String text(Hud hud) {
        Component line = message(hud);
        return line == null ? "" : line.getString();
    }

    private static Set<String> keys(Component component) {
        Set<String> keys = new HashSet<>();
        collect(component, keys);
        return keys;
    }

    private static void collect(Component component, Set<String> keys) {
        if (component.getContents() instanceof TranslatableContents translatable) {
            keys.add(translatable.getKey());
            for (Object arg : translatable.getArgs()) {
                if (arg instanceof Component nested) {
                    collect(nested, keys);
                }
            }
        }
        component.getSiblings().forEach(sibling -> collect(sibling, keys));
    }

    private static Component message(Hud hud) {
        try {
            return (Component) MESSAGE.get(hud);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("读取动作栏失败", failure);
        }
    }

    private static int remaining(Hud hud) {
        try {
            return REMAINING.getInt(hud);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("读取动作栏失败", failure);
        }
    }

    /** 换了尺寸以后只认下一行新来的进度，不拿换之前那一行量。 */
    private static void clear(Hud hud) {
        try {
            REMAINING.setInt(hud, 0);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("清动作栏失败", failure);
        }
    }

    private static Field hudField(String name) {
        // 原版 HUD 没有公开动作栏的读接口，只在客户端场景中读取实际文字和倒计时。
        try {
            Field field = Hud.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(name, failure);
        }
    }
}
