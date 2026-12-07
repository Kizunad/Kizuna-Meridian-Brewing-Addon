package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.BrewUse;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.human.fabric.HumanControl;
import dev.kizuna.meridian.human.protocol.pb.ControlMessages.ControlIntent;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 性能基准：四名被魅惑的玩家跟随施药者，施药者站在够不着的石柱顶上或平地上，量服务端每 tick 耗时。
 * 墙钟时间受整机负载影响很大，另记服务端线程自己的 CPU 时间，改前改后主要比这一项。
 * 夹具玩家没有客户端、不会自己走，每 tick 由夹具标成站在地上；路径和意图照真实会话产生。
 * 结果写到运行目录的 perf-charm-player.txt，用 -PgametestFilter=*:*charmed_players* 单独跑。
 * 整仓回归不带筛选，两条基准直接通过：量的是整个服务端 tick，和别的测试同场跑数字没有意义。
 */
public final class BrewingCharmPerfGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("meridian_brewing_perf");
    private static final String STRUCTURE = "meridian_brewing_test:witch_hut_site";
    private static final String OUTPUT = "perf-charm-player.txt";
    private static final int EDGE = 23;
    private static final int CLEAR_HEIGHT = 11;
    private static final int PILLAR_HEIGHT = 4;
    private static final BlockPos CASTER = new BlockPos(14, 1, 14);
    private static final List<BlockPos> SUBJECTS = List.of(new BlockPos(4, 1, 4), new BlockPos(4, 1, 9),
            new BlockPos(9, 1, 4), new BlockPos(6, 1, 12));
    private static final int ROUNDS = 4;
    private static final int SETTLE_TICKS = 10;
    private static final int ROUND_TICKS = 100;
    private static final int TIMEOUT = ROUNDS * (SETTLE_TICKS + ROUND_TICKS + 2) + 40;
    private static final double NANOS_PER_MILLI = 1_000_000.0;
    private static final String FILTER_PROPERTY = "fabric-api.gametest.filter";

    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private static boolean listening;
    private static long tickStartedNanos;
    private static long tickStartedCpu;
    private static long lastTickNanos;
    private static long lastTickCpu;

    @GameTest(maxTicks = TIMEOUT, structure = STRUCTURE)
    public void charmedPlayersFollowUnreachableCaster(GameTestHelper context) {
        // 施药者在四格高的石柱顶上，玩家只会走地面和一格跳，路径永远规划不出来。
        if (skipped(context)) {
            return;
        }
        listen();
        arena(context, PILLAR_HEIGHT);
        new Run(context, "unreachable", PILLAR_HEIGHT).next();
    }

    @GameTest(maxTicks = TIMEOUT, structure = STRUCTURE)
    public void charmedPlayersFollowReachableCaster(GameTestHelper context) {
        // 施药者站在同一片平地上，路径每次都能规划出来。
        if (skipped(context)) {
            return;
        }
        listen();
        arena(context, 0);
        new Run(context, "reachable", 0).next();
    }

    private static boolean skipped(GameTestHelper context) {
        // 没带 GameTest 筛选就是整仓回归，不量，直接通过。
        if (System.getProperty(FILTER_PROPERTY) != null) {
            return false;
        }
        LOGGER.info("charm-perf skipped: 整仓回归不跑性能基准");
        context.succeed();
        return true;
    }

    private static void listen() {
        // 整个服务端 tick 的墙钟时间和服务端线程 CPU 时间；受控玩家的请求在 tick 末尾，排在本监听之前登记。
        if (listening) {
            return;
        }
        listening = true;
        ServerTickEvents.START_SERVER_TICK.register(server -> {
            tickStartedNanos = System.nanoTime();
            tickStartedCpu = THREADS.getCurrentThreadCpuTime();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            lastTickNanos = System.nanoTime() - tickStartedNanos;
            lastTickCpu = THREADS.getCurrentThreadCpuTime() - tickStartedCpu;
        });
    }

    private static void arena(GameTestHelper context, int pillar) {
        // 清空整块场地，铺石头地面；需要时在施药者脚下立石柱。
        for (int x = 0; x <= EDGE; x++) {
            for (int z = 0; z <= EDGE; z++) {
                context.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
                for (int y = 1; y <= CLEAR_HEIGHT; y++) {
                    context.setBlock(new BlockPos(x, y, z), Blocks.AIR);
                }
            }
        }
        for (int y = 0; y < pillar; y++) {
            context.setBlock(CASTER.above(y), Blocks.STONE);
        }
    }

    private static void place(GameTestHelper context, ServerPlayer player, BlockPos relative) {
        // 夹具玩家没有客户端，服务端不替它算物理；摆到格子中央并当作站在地上。
        Vec3 position = Vec3.atBottomCenterOf(context.absolutePos(relative));
        player.setPos(position);
        player.setOnGround(true /* onGround */);
    }

    private static void charm(ServerPlayer subject, ServerPlayer caster) {
        // 正式药效入口，优质喷溅保证开启受控会话。
        var application = new BrewBodyEffects.Application(BrewKind.CHARM, BrewQuality.SUPERIOR,
                BrewUse.SPLASH, subject.position(), caster);
        BrewBodyEffects.apply(subject, application);
    }

    private static final class Run {
        private final GameTestHelper context;
        private final String label;
        private final int pillar;
        private final long[] nanos = new long[ROUNDS * ROUND_TICKS];
        private final long[] cpu = new long[ROUNDS * ROUND_TICKS];
        private final List<ServerPlayer> subjects = new ArrayList<>();
        private ServerPlayer caster;
        private int samples;
        private int round;
        private int moving;
        private int still;

        private Run(GameTestHelper context, String label, int pillar) {
            this.context = context;
            this.label = label;
            this.pillar = pillar;
        }

        private void next() {
            // 魅惑会话只有几秒，每轮换一批新玩家：上线、魅惑、等稳定，再量一段。
            if (round == ROUNDS) {
                finish();
                return;
            }
            round++;
            caster = BrewingTestPlayers.create(context);
            place(context, caster, CASTER.above(pillar));
            for (BlockPos relative : SUBJECTS) {
                ServerPlayer subject = BrewingTestPlayers.create(context);
                place(context, subject, relative);
                charm(subject, caster);
                context.assertTrue(HumanControl.controlled(subject.getUUID()), "玩家没有进入受控会话");
                subjects.add(subject);
            }
            tick(0);
        }

        private void tick(int elapsed) {
            // 每次回调记上一个完整服务端 tick；稳定期不记。
            for (ServerPlayer subject : subjects) {
                context.assertTrue(HumanControl.controlled(subject.getUUID()), "测量期间会话提前结束");
                subject.setOnGround(true /* onGround */);
            }
            if (elapsed > SETTLE_TICKS) {
                nanos[samples] = lastTickNanos;
                cpu[samples++] = lastTickCpu;
            }
            if (elapsed == SETTLE_TICKS + ROUND_TICKS) {
                endRound();
                return;
            }
            context.runAfterDelay(1, () -> tick(elapsed + 1));
        }

        private void endRound() {
            // 记下最后一条意图有没有在走，确认两种场景确实一个走不了、一个在走。
            for (ServerPlayer subject : subjects) {
                List<ControlIntent> intents = BrewingTestPlayers.controlIntents(subject);
                ControlIntent last = intents.getLast();
                if (last.getForward() != 0 || last.getSideways() != 0) {
                    moving++;
                } else {
                    still++;
                }
                BrewingTestPlayers.close(subject);
            }
            subjects.clear();
            BrewingTestPlayers.close(caster);
            context.runAfterDelay(1, this::next);
        }

        private String stats(String prefix, long[] values) {
            // 均值、中位数、95 分位和最大值，单位毫秒。
            long[] sorted = Arrays.copyOf(values, samples);
            Arrays.sort(sorted);
            double mean = Arrays.stream(sorted).average().orElse(0) / NANOS_PER_MILLI;
            double median = sorted[samples / 2] / NANOS_PER_MILLI;
            double high = sorted[Math.min(samples - 1, samples * 95 / 100)] / NANOS_PER_MILLI;
            double worst = sorted[samples - 1] / NANOS_PER_MILLI;
            return String.format(Locale.ROOT,
                    "%1$smean_ms=%2$.3f %1$smedian_ms=%3$.3f %1$sp95_ms=%4$.3f %1$smax_ms=%5$.3f",
                    prefix, mean, median, high, worst);
        }

        private void finish() {
            String line = String.format(Locale.ROOT, "%s ticks=%d %s %s moving=%d still=%d",
                    label, samples, stats("", nanos), stats("cpu_", cpu), moving, still);
            LOGGER.info("charm-perf {}", line);
            try {
                Files.write(Path.of(OUTPUT), List.of(line), StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
            if (pillar > 0) {
                context.assertTrue(moving == 0, "够不着的施药者却有玩家在走：" + line);
            } else {
                context.assertTrue(still == 0, "够得着的施药者却有玩家站着：" + line);
            }
            context.succeed();
        }
    }
}
