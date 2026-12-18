package dev.kizuna.meridian.brewing.clienttest;

import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;

/**
 * 几个机位同一刻各拍一帧：每个客户端刻的最后，切到第三人称（玩家才画得出来），镜头依次钉到各机位渲染、读回，
 * 拍完松开、换回原来的视角。
 * 帧文件名「前缀_机位_五位序号.png」，各机位序号对齐，播放 20 帧每秒。拍的时候刻率放慢（客户端跟着慢），
 * 每刻渲几遍也跟得上，不漏刻。
 */
final class TwoViewFilm implements AutoCloseable {
    /** 机位：眼睛在 {@code eye}，看向 {@code target}（世界坐标）。 */
    record View(String name, Vec3 eye, Vec3 target) {
    }

    private static TwoViewFilm active;
    private final ClientGameTestContext context;
    private final Path directory;
    private final List<View> views;
    private volatile String prefix;
    private int frame;

    static {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (active != null) {
                active.capture(client);
            }
        });
    }

    TwoViewFilm(ClientGameTestContext context, List<View> views) {
        this.context = context;
        this.views = List.copyOf(views);
        directory = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("screenshots"));
        try {
            Files.createDirectories(directory);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        context.runOnClient(client -> active = this);
    }

    /** 开拍一段：之后每刻每机位一张，序号从 1 起。 */
    void roll(String segment) {
        context.runOnClient(client -> {
            prefix = segment;
            frame = 0;
        });
    }

    /** 停拍（等火的时候不拍）。 */
    void cut() {
        context.runOnClient(client -> prefix = null);
    }

    int frame() {
        return context.computeOnClient(client -> frame);
    }

    private void capture(Minecraft client) {
        if (prefix == null || client.level == null) {
            return;
        }
        frame++;
        CameraType before = client.options.getCameraType();
        client.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        for (View view : views) {
            CameraPin.set(CameraPin.Pose.looking(view.eye(), view.target()));
            Stage.clearScreenshotMessages(client);
            var renderer = client.gameRenderer;
            renderer.update(DeltaTracker.ONE);
            renderer.extract(DeltaTracker.ONE, true /* renderLevel */);
            renderer.render(DeltaTracker.ONE, true /* renderLevel */);
            RenderSystem.getDevice().createCommandEncoder().submit();
            Path file = directory.resolve(String.format(Locale.ROOT, "%s_%s_%05d.png", prefix, view.name(), frame));
            Screenshot.takeScreenshot(renderer.mainRenderTarget(), image -> {
                try (image) {
                    image.writeToFile(file);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });
        }
        CameraPin.set(null);
        client.options.setCameraType(before);
    }

    @Override
    public void close() {
        context.runOnClient(client -> {
            active = null;
            CameraPin.set(null);
        });
    }
}
