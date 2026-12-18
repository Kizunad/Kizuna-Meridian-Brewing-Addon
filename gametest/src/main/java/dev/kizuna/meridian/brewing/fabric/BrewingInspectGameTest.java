package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.HealthHostProtobuf;
import dev.kizuna.meridian.protocol.MeridianProtocol;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostRequest;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostResponse;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.FailureCode;
import dev.kizuna.meridian.server.BodyHealthHost;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

/** 药效读身体改走进程内 inspect：玩家和羊同一刻和原来走字节读到的结果一样；顺带量每次多少毫秒。 */
public final class BrewingInspectGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("meridian_brewing_test");
    private static final int BENCH_READS = 40;

    @GameTest(maxTicks = 200)
    public void observeMatchesTheOldByteRead(GameTestHelper context) {
        ServerPlayer player = BrewingTestPlayers.create(context);
        LivingEntity sheep = context.spawn(EntityTypes.SHEEP, new BlockPos(1, 2, 1));
        context.startSequence()
                .thenWaitUntil(() -> context.assertTrue(byteObserve(player).presence() == BrewBodyHost.Presence.BOUND,
                        "玩家身体还没建好"))
                .thenExecute(() -> {
                    // 同一刻先旧后新、再新后旧：在场情形、身体逐字段、认领宿主都得相同。
                    for (LivingEntity entity : new LivingEntity[] {player, sheep}) {
                        var old = byteObserve(entity);
                        context.assertTrue(old.equals(BrewBodyHost.observe(entity)),
                                "新旧读法同一刻结果不同：" + entity.getType());
                        context.assertTrue(BrewBodyHost.observe(entity).equals(byteObserve(entity)),
                                "反过来读也应相同：" + entity.getType());
                    }
                    double[] byteMs = new double[BENCH_READS];
                    double[] inspectMs = new double[BENCH_READS];
                    for (int index = 0; index < BENCH_READS; index++) {
                        long start = System.nanoTime();
                        byteObserve(player);
                        byteMs[index] = (System.nanoTime() - start) / 1e6;
                        start = System.nanoTime();
                        BrewBodyHost.observe(player);
                        inspectMs[index] = (System.nanoTime() - start) / 1e6;
                    }
                    LOGGER.info("BRREAD-BENCH brewing player inspect[ms] median={} p90={} bytes[ms] median={} p90={}",
                            percentile(inspectMs, 50), percentile(inspectMs, 90),
                            percentile(byteMs, 50), percentile(byteMs, 90));
                    BrewingTestPlayers.close(player);
                })
                .thenSucceed();
    }

    /** 改之前 BrewBodyHost.observe 的写法，原样留作对照。 */
    private static BrewBodyHost.Observation byteObserve(LivingEntity entity) {
        String requestId = UUID.randomUUID().toString();
        byte[] payload = HealthHostProtobuf.encodeRequest(HealthHostRequest.newBuilder()
                .setProtocolVersion(MeridianProtocol.VERSION).setRequestId(requestId)
                .setSubjectId(entity.getStringUUID()).setInspect(true /* inspect */).build());
        BrewBodyHost.Binding result = null;
        for (BodyHealthHost host : FabricLoader.getInstance().getEntrypoints("meridian_health_host",
                BodyHealthHost.class)) {
            HealthHostResponse response = HealthHostProtobuf.decodeResponse(host.exchange(payload));
            if (response.getRequestId().equals(requestId) && response.hasFailure()
                    && response.getFailure().getCode() == FailureCode.BODY_PAUSED) {
                return new BrewBodyHost.Observation(BrewBodyHost.Presence.PAUSED, Optional.empty());
            }
            if (!response.getRequestId().equals(requestId) || response.hasFailure()) {
                throw new IllegalStateException("身体宿主拒绝：" + response);
            }
            if (response.hasBody()) {
                result = new BrewBodyHost.Binding(entity.getStringUUID(), host, response.getBody());
            }
        }
        return result == null
                ? new BrewBodyHost.Observation(BrewBodyHost.Presence.UNBOUND, Optional.empty())
                : new BrewBodyHost.Observation(BrewBodyHost.Presence.BOUND, Optional.of(result));
    }

    private static String percentile(double[] values, int percent) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int index = Math.min(sorted.length - 1, (int) Math.ceil(percent / 100.0 * sorted.length) - 1);
        return String.format("%.3f", sorted[Math.max(0, index)]);
    }
}
