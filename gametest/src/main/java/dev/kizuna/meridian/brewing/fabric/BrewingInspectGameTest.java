package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BitterHealing;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.HealthHostProtobuf;
import dev.kizuna.meridian.protocol.MeridianProtocol;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import dev.kizuna.meridian.protocol.pb.BodyMessages.HealthTarget;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostRequest;
import dev.kizuna.meridian.protocol.pb.HealthHostMessages.HealthHostResponse;
import dev.kizuna.meridian.protocol.pb.HealthMessages.DamageBody;
import dev.kizuna.meridian.protocol.pb.HealthMessages.DamageKind;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.BodyCommand;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.FailureCode;
import dev.kizuna.meridian.protocol.pb.MeridianMessages.RequestEnvelope;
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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 药效读身体改走进程内 inspect：玩家和羊同一刻和原来走字节读到的结果一样；顺带量每次多少毫秒。 */
public final class BrewingInspectGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("meridian_brewing_test");
    private static final int BENCH_READS = 40;
    /** 等类人宿主给刚入世的村民建好身体。 */
    private static final int SETTLE_TICKS = 20;
    private static final String ARM = "right_upper_arm";
    private static final double HURT = 8;
    private static final double DOSE = 0.1;
    private static final double TOLERANCE = 1e-6;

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

    @GameTest(maxTicks = 200)
    public void healMatchesTheByteEntry(GameTestHelper context) {
        // 药效治疗走对象入口：和只给字节入口的宿主比，改的字段、版本步进相同，治回的 HP 也相同。
        LivingEntity direct = context.spawn(EntityTypes.VILLAGER, new BlockPos(1, 2, 1));
        LivingEntity bytes = context.spawn(EntityTypes.VILLAGER, new BlockPos(4, 2, 4));
        context.runAfterDelay(SETTLE_TICKS, () -> {
            hurt(direct);
            hurt(bytes);
            int[] handled = new int[1];
            var byObject = heal(direct, host -> counting(host, handled));
            var byBytes = heal(bytes, host -> host::exchange);
            context.assertTrue(handled[0] == 1, "治疗该走对象入口一次，实际 " + handled[0]);
            var fields = changed(byObject.before(), byObject.after());
            context.assertTrue(!fields.isEmpty() && fields.equals(changed(byBytes.before(), byBytes.after())),
                    "改的字段不同：" + fields + " / " + changed(byBytes.before(), byBytes.after()));
            context.assertTrue(byObject.after().getRevision() - byObject.before().getRevision()
                    == byBytes.after().getRevision() - byBytes.before().getRevision(), "版本步进不同");
            context.assertTrue(Math.abs(gained(byObject) - DOSE) < TOLERANCE
                    && Math.abs(gained(byBytes) - DOSE) < TOLERANCE,
                    "治回的 HP 不对：" + gained(byObject) + " / " + gained(byBytes));
            double[] objectMs = new double[BENCH_READS];
            double[] byteMs = new double[BENCH_READS];
            for (int index = 0; index < BENCH_READS; index++) {
                objectMs[index] = heal(direct, host -> host).ms();
                byteMs[index] = heal(bytes, host -> host::exchange).ms();
            }
            LOGGER.info("BRHEAL-BENCH brewing heal object[ms] median={} p90={} bytes[ms] median={} p90={}",
                    percentile(objectMs, 50), percentile(objectMs, 90), percentile(byteMs, 50), percentile(byteMs, 90));
            direct.discard();
            bytes.discard();
            context.succeed();
        });
    }

    private record Healed(BodySnapshot before, BodySnapshot after, double ms) {
    }

    private static Healed heal(LivingEntity entity, java.util.function.UnaryOperator<BodyHealthHost> entry) {
        // 读身体不计时，只量一次治疗提交。
        var read = BrewBodyHost.inspect(entity).orElseThrow();
        var through = new BrewBodyHost.Binding(read.subjectId(), entry.apply(read.host()), read.body());
        var command = BitterHealing.command(read.body(), Map.of(ARM, DOSE));
        long start = System.nanoTime();
        BodySnapshot after = BrewBodyHost.heal(through, command).body();
        return new Healed(read.body(), after, (System.nanoTime() - start) / 1e6);
    }

    private static double gained(Healed healed) {
        return armHp(healed.after()) - armHp(healed.before());
    }

    private static double armHp(BodySnapshot body) {
        return body.getPartStatesList().stream().filter(part -> part.getId().equals(ARM)).findFirst().orElseThrow().getHp();
    }

    private static void hurt(LivingEntity entity) {
        // 先打出一处够治很多次的伤。
        var read = BrewBodyHost.inspect(entity).orElseThrow();
        String requestId = UUID.randomUUID().toString();
        var damage = DamageBody.newBuilder().setSourceId("meridian_brewing_test:hurt")
                .setDamageType("meridian_brewing_test:hurt").setKind(DamageKind.BLUNT).setDamageHp(HURT)
                .setHit(HealthTarget.newBuilder().setPartId(ARM));
        var command = BodyCommand.newBuilder().setBodyId(read.body().getId())
                .setExpectedRevision(read.body().getRevision()).setDamageBody(damage);
        var response = read.host().handle(HealthHostRequest.newBuilder().setProtocolVersion(MeridianProtocol.VERSION)
                .setRequestId(requestId).setSubjectId(entity.getStringUUID())
                .setEffect(RequestEnvelope.newBuilder().setProtocolVersion(MeridianProtocol.VERSION)
                        .setRequestId(requestId).setBodyCommand(command)).build());
        if (!response.hasBody()) {
            throw new IllegalStateException("没打出伤：" + response);
        }
    }

    private static BodyHealthHost counting(BodyHealthHost inner, int[] handled) {
        return new BodyHealthHost() {
            @Override
            public byte[] exchange(byte[] request) {
                throw new IllegalStateException("治疗走了字节入口");
            }

            @Override
            public HealthHostResponse handle(HealthHostRequest request) {
                handled[0]++;
                return inner.handle(request);
            }
        };
    }

    /** 两份身体之间变了哪些字段；两个人体质可以不同，比变了什么、不比绝对值。 */
    private static java.util.Set<String> changed(BodySnapshot before, BodySnapshot after) {
        var names = new java.util.TreeSet<String>();
        for (var field : BodySnapshot.getDescriptor().getFields()) {
            if (!before.getField(field).equals(after.getField(field))) {
                names.add(field.getName());
            }
        }
        return names;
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
