package dev.kizuna.meridian.brewing.clienttest;

import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * 每个客户端刻的最后拍一帧。GPU 读回与写盘按采样时的序号落盘，播放速度为每秒 20 帧。
 * 长录像可以设稀疏步长（不密拍时每几刻拍一帧）和帧数硬闸，到闸后不再拍，免得一趟录满把磁盘顶爆。
 */
final class FurnaceFilm implements AutoCloseable {
    private static FurnaceFilm active;
    private final ClientGameTestContext context;
    private final Path directory;
    private final String prefix;
    private final int sparseStride;
    private final int maxFrames;
    private volatile boolean dense = true;
    private long ticks;
    private int captured;
    private int saved;

    static {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (active != null) {
                active.capture(client);
            }
        });
    }

    FurnaceFilm(ClientGameTestContext context) {
        this(context, "furnaces");
    }

    /** 帧文件名是「前缀_五位序号.png」，几段录像各用各的前缀。 */
    FurnaceFilm(ClientGameTestContext context, String prefix) {
        this(context, prefix, 1, Integer.MAX_VALUE);
    }

    /** 不密拍时每 sparseStride 刻拍一帧；拍满 maxFrames 帧以后不再拍。 */
    FurnaceFilm(ClientGameTestContext context, String prefix, int sparseStride, int maxFrames) {
        this.context = context;
        this.prefix = prefix;
        this.sparseStride = sparseStride;
        this.maxFrames = maxFrames;
        directory = context.computeOnClient(client -> client.gameDirectory.toPath().resolve("screenshots"));
        try {
            Files.createDirectories(directory);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        context.runOnClient(client -> active = this);
    }

    /** 密拍时每刻一帧，否则按稀疏步长。 */
    void dense(boolean value) {
        dense = value;
    }

    private void capture(Minecraft client) {
        long tick = ticks++;
        if (captured >= maxFrames || (!dense && tick % sparseStride != 0)) {
            return;
        }
        // 与 Fabric 客户端截图相同，先渲染完整世界和 HUD，再读颜色缓冲。等待磁盘会漏掉下一刻。
        Stage.clearScreenshotMessages(client);
        var renderer = client.gameRenderer;
        renderer.update(DeltaTracker.ONE);
        renderer.extract(DeltaTracker.ONE, true /* renderLevel */);
        renderer.render(DeltaTracker.ONE, true /* renderLevel */);
        RenderSystem.getDevice().createCommandEncoder().submit();
        Path file = directory.resolve(String.format(Locale.ROOT, "%s_%05d.png", prefix, ++captured));
        Screenshot.takeScreenshot(renderer.mainRenderTarget(), image -> {
            try (image) {
                image.writeToFile(file);
                saved++;
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        });
    }

    int frame() {
        return context.computeOnClient(client -> captured);
    }

    @Override
    public void close() {
        context.runOnClient(client -> active = null);
        context.waitFor(client -> saved == captured);
    }
}
