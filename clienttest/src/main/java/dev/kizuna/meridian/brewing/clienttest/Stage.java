package dev.kizuna.meridian.brewing.clienttest;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.CameraType;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.ScreenPosition;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 截图场地：世界原点地表上的一片空地。摆方块、召唤实体和移动镜头都走服务端命令，与玩家在游戏里输入的相同；
 * 镜头视角、界面隐藏和快捷栏选择走客户端选项与按键。
 */
final class Stage {
    private static final double EYE_HEIGHT = 1.62;
    private static final int SETTLE_TICKS = 10;
    private static final int CLEAR_RADIUS = 16;
    private static final int CLEAR_HEIGHT = 16;
    private static final boolean CLEAR_SENT_HISTORY = false;
    private static final String ONLY_PROPERTY = "meridian.brewing.clienttest.only";
    private static final String ALL_SCENES = "all";
    /** 重载资源包最多等这么多 tick。 */
    private static final int RELOAD_TICKS = 1200;
    private static final int LEFT_BUTTON = 0;
    private static final int CLICK_TICKS = 3;
    private final ClientGameTestContext context;
    private final TestSingleplayerContext world;
    private final BlockPos origin;

    private Stage(ClientGameTestContext context, TestSingleplayerContext world, BlockPos origin) {
        this.context = context;
        this.world = world;
        this.origin = origin;
    }

    /** 这一场要不要跑：构建参数 {@code -PclienttestOnly=<场景>} 只跑那一场，缺省全部都跑。 */
    static boolean selected(String scene) {
        // 每一场各自建世界；只看几场时用逗号隔开，不用等别的场景拍完，几场也只开一次客户端。
        String only = System.getProperty(ONLY_PROPERTY, ALL_SCENES);
        return only.equals(ALL_SCENES) || java.util.List.of(only.split(",")).contains(scene);
    }

    static Stage prepare(ClientGameTestContext context, TestSingleplayerContext world) {
        // 场地原点取 (0, 0) 处的地表；正午、晴天，旁观模式不画手和方块描边。
        world.getConnection().waitForChunksRender();
        int surface = world.getServer().computeOnServer(
                server -> server.overworld().getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0));
        var stage = new Stage(context, world, new BlockPos(0, surface, 0));
        stage.command("time set noon");
        stage.command("weather clear");
        stage.spectate();
        stage.closeScreen();
        return stage;
    }

    void closeScreen() {
        // 新玩家进世界会弹出身三选一，把整个画面盖住；这里不选，关掉。等几 tick 是等那个包到。
        context.waitTicks(SETTLE_TICKS);
        context.runOnClient(client -> client.gui.setScreen(null));
    }

    void spectate() {
        command("gamemode spectator @a");
        hideHud();
    }

    void play() {
        // 手持截图要画手和快捷栏，切回创造模式并显示界面。
        command("gamemode creative @a");
        showHud();
    }

    void hideHud() {
        context.runOnClient(client -> {
            if (!client.gui.hud.isHidden()) {
                client.gui.hud.toggle();
            }
        });
    }

    void showHud() {
        context.runOnClient(client -> {
            if (client.gui.hud.isHidden()) {
                client.gui.hud.toggle();
            }
        });
    }

    void clear() {
        // 场景都摆在原点附近，换场前清掉上一场的方块和玩家以外的实体；被整格方块压过的草会变成泥土，地面一并铺回草。
        BlockPos from = origin.offset(-CLEAR_RADIUS, 0, -CLEAR_RADIUS);
        BlockPos to = origin.offset(CLEAR_RADIUS, CLEAR_HEIGHT, CLEAR_RADIUS);
        command("fill " + coordinates(from) + " " + coordinates(to) + " air");
        command("fill " + coordinates(from.below()) + " " + coordinates(to.atY(origin.getY() - 1)) + " grass_block");
        command("kill @e[type=!player]");
    }

    void place(BlockPos offset, String state) {
        command("setblock " + coordinates(origin.offset(offset)) + " " + state);
    }

    void fill(BlockPos from, BlockPos to, String state) {
        command("fill " + coordinates(origin.offset(from)) + " " + coordinates(origin.offset(to)) + " " + state);
    }

    void drop(Vec3 offset, String item) {
        summon("item", at(offset), "{Item:{id:\"" + item + "\",count:1},PickupDelay:32767}");
    }

    void summon(String entity, Vec3 position, String data) {
        command(String.format(Locale.ROOT, "summon %s %.3f %.3f %.3f %s",
                entity, position.x, position.y, position.z, data));
    }

    Vec3 at(Vec3 offset) {
        return Vec3.atLowerCornerOf(origin).add(offset);
    }

    Vec3 center(BlockPos offset) {
        return Vec3.atCenterOf(origin.offset(offset));
    }

    Vec3 eye(BlockPos offset) {
        return Vec3.atBottomCenterOf(origin.offset(offset)).add(0, EYE_HEIGHT, 0);
    }

    void look(Vec3 eye, Vec3 target) {
        aim(eye, target);
        settle();
    }

    void aim(Vec3 eye, Vec3 target) {
        // 原版朝向：偏航 0 朝 +Z，俯仰为正时低头；tp 给的是脚底坐标，眼睛在其上方 1.62 格。
        Vec3 direction = target.subtract(eye);
        double yaw = Math.toDegrees(Math.atan2(-direction.x, direction.z));
        double pitch = Math.toDegrees(Math.atan2(-direction.y, direction.horizontalDistance()));
        command(String.format(Locale.ROOT, "tp @a %.3f %.3f %.3f %.2f %.2f",
                eye.x, eye.y - EYE_HEIGHT, eye.z, yaw, pitch));
    }

    /**
     * 转过去，再等客户端的准星真落在 {@code offset} 那格上（{@code null} 表示对着天，什么都没点中）。
     * tp 包到客户端要几刻，转完立刻右键会点在旧准星上，服务端按旧方块处理。
     */
    void aimAt(Vec3 eye, Vec3 target, BlockPos offset, int timeoutTicks) {
        aim(eye, target);
        BlockPos expected = offset == null ? null : block(offset);
        context.waitFor(client -> expected == null
                ? client.hitResult == null || client.hitResult.getType() == HitResult.Type.MISS
                : client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                        && hit.getBlockPos().equals(expected), timeoutTicks);
        // tp 以后服务端要等客户端回执才收点击；回执前的右键原版直接丢掉，只提示「建筑高度上限」。
        for (int tick = 0; tick < timeoutTicks && awaitingTeleport(); tick++) {
            pause(1);
        }
        if (awaitingTeleport()) {
            throw new AssertionError("tp 之后 " + timeoutTicks + " 刻服务端还在等客户端回执");
        }
    }

    private boolean awaitingTeleport() {
        return computeOnServer(server -> server.getPlayerList().getPlayers().stream()
                .anyMatch(player -> awaitingPosition(player.connection) != null));
    }

    private static Object awaitingPosition(ServerGamePacketListenerImpl connection) {
        // 原版没有公开入口，只在截图夹具里读私有字段。
        try {
            Field field = ServerGamePacketListenerImpl.class.getDeclaredField("awaitingPositionFromClient");
            field.setAccessible(true);
            return field.get(connection);
        } catch (ReflectiveOperationException missing) {
            throw new IllegalStateException("原版 ServerGamePacketListenerImpl 没有 awaitingPositionFromClient 字段", missing);
        }
    }

    void selectHotbar(int slot) {
        pressHotbar(slot);
        settle();
    }

    void pressHotbar(int slot) {
        // 只按键不等，动作场景自己按 tick 拍。
        context.getInput().pressKey(options -> options.keyHotbarSlots[slot]);
    }

    void selectHotbarUnsent(int slot) {
        // 模拟换槽包晚到：只改本机槽位，并把原版记的「已发槽位」一起改掉，原版就不发换槽包，服务端不知道。
        context.runOnClient(client -> {
            client.player.getInventory().setSelectedSlot(slot);
            sentHotbarSlot(client.gameMode, slot);
        });
    }

    void resendHotbar(int previous) {
        // 把「已发槽位」改回换之前的，原版下一 tick 比对不一致，自己补发换槽包。
        context.runOnClient(client -> sentHotbarSlot(client.gameMode, previous));
    }

    private static void sentHotbarSlot(MultiPlayerGameMode gameMode, int slot) {
        // 原版没有公开入口，只在截图夹具里改私有字段。
        try {
            Field field = MultiPlayerGameMode.class.getDeclaredField("carriedIndex");
            field.setAccessible(true);
            field.setInt(gameMode, slot);
        } catch (ReflectiveOperationException missing) {
            throw new IllegalStateException("原版 MultiPlayerGameMode 没有 carriedIndex 字段", missing);
        }
    }

    void hand(String slot, String item) {
        // slot 用原版槽位名，例如 weapon.mainhand、weapon.offhand；清空写 air。
        command("item replace entity @a " + slot + " with " + item);
    }

    void use() {
        // 右键点一下：按下一 tick 就松开，与玩家点一下鼠标右键相同。
        context.getInput().pressKey(options -> options.keyUse);
    }

    void container(BlockPos offset, int slot, String item) {
        command("item replace block " + coordinates(origin.offset(offset)) + " container." + slot + " with " + item);
    }

    BlockPos block(BlockPos offset) {
        return origin.offset(offset);
    }

    <T> T computeOnServer(Function<MinecraftServer, T> action) {
        return world.getServer().computeOnServer(action::apply);
    }

    int guiScale(int scale) {
        // 返回原界面缩放，拍完换回。
        int previous = context.computeOnClient(client -> client.options.guiScale().get());
        context.runOnClient(client -> {
            client.options.guiScale().set(scale);
            client.resizeGui();
        });
        settle();
        return previous;
    }

    void holdUse() {
        context.getInput().holdKey(options -> options.keyUse);
    }

    void releaseUse() {
        context.getInput().releaseKey(options -> options.keyUse);
    }

    void turn(float yaw, float pitch) {
        // 服务端命令的 ~ 相对命令源，要先 at 到玩家自己，才是原地转头。
        command(String.format(Locale.ROOT, "execute as @a at @s run tp @s ~ ~ ~ %.2f %.2f", yaw, pitch));
        settle();
    }

    void face(float bodyYaw, float headYaw) {
        // 拍前直接定身体和头的朝向，连同插值用的上一帧值；不推进 tick，镜头和身体都不会再被原版改动。
        // 第三人称正面镜头跟着头转，头比身体多转一点就能拍到身体斜前方。
        context.runOnClient(client -> {
            LocalPlayer player = client.player;
            player.setYRot(headYaw);
            player.yRotO = headYaw;
            player.setYHeadRot(headYaw);
            player.yHeadRotO = headYaw;
            player.setYBodyRot(bodyYaw);
            player.yBodyRotO = bodyYaw;
        });
    }

    void onServer(Consumer<MinecraftServer> action) {
        world.getServer().runOnServer(action::accept);
    }

    void camera(CameraType type) {
        context.runOnClient(client -> client.options.setCameraType(type));
        settle();
    }

    void cameraNow(CameraType type) {
        // 只换镜头不等 tick：同一 tick 里从两个角度各拍一张，动作和粒子都停在同一时刻。
        context.runOnClient(client -> client.options.setCameraType(type));
    }

    int fov(int degrees) {
        // 返回原视野，拍完换回。
        int previous = context.computeOnClient(client -> client.options.fov().get());
        context.runOnClient(client -> client.options.fov().set(degrees));
        settle();
        return previous;
    }

    void command(String command) {
        world.getServer().runCommand(command);
    }

    void language(String code) {
        // 和在语言设置里换语言一样：记下选择、重载资源，等重载和加载遮罩都结束再往下。
        CompletableFuture<Void> reload = context.computeOnClient(client -> {
            client.options.languageCode = code;
            client.getLanguageManager().setSelected(code);
            return client.reloadResourcePacks();
        });
        context.waitFor(client -> reload.isDone() && client.gui.overlay() == null, RELOAD_TICKS);
    }

    void click(ScreenPosition point) {
        // 按界面坐标点一下鼠标左键：先把光标挪过去，下一刻按下再松开，走真实的鼠标事件。
        hover(point);
        context.getInput().pressMouse(LEFT_BUTTON);
        context.waitTicks(CLICK_TICKS);
    }

    void hover(ScreenPosition point) {
        double scale = context.computeOnClient(client -> {
            Window window = client.getWindow();
            return (double) window.getScreenWidth() / window.getGuiScaledWidth();
        });
        context.getInput().setCursorPos(point.x() * scale, point.y() * scale);
        context.waitTick();
    }

    void clickButton(String key) {
        // 按文字找当前画面上那颗看得见、按得动的按钮，点它的正中；找不到就是画面不对。
        String label = Component.translatable(key).getString();
        ScreenPosition center = context.computeOnClient(client -> {
            for (var child : client.gui.screen().children()) {
                if (child instanceof AbstractWidget widget && widget.visible && widget.active
                        && widget.getMessage().getString().equals(label)) {
                    return new ScreenPosition(widget.getX() + widget.getWidth() / 2,
                            widget.getY() + widget.getHeight() / 2);
                }
            }
            throw new AssertionError("画面上没有能按的「" + label + "」");
        });
        click(center);
    }

    void runFunction(String id) {
        command("execute positioned " + coordinates(origin) + " run function " + id);
    }

    void settle() {
        // 等服务端结果同步到客户端、手持切换动画走完，再等区块网格重建。
        context.waitTicks(SETTLE_TICKS);
        world.getConnection().waitForChunksRender();
    }

    void pause(int ticks) {
        context.waitTicks(ticks);
    }

    /** 拍一张，返回存下来的文件。 */
    Path shoot(String name) {
        context.runOnClient(Stage::clearScreenshotMessages);
        return context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix());
    }

    static void clearScreenshotMessages(Minecraft client) {
        // 清除画面上的命令回显和进度弹窗，保留动作栏和玩家消息历史。
        client.gui.hud.getChat().clearMessages(CLEAR_SENT_HISTORY);
        client.gui.toastManager().clear();
    }

    private static String coordinates(BlockPos pos) {
        return pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }
}
