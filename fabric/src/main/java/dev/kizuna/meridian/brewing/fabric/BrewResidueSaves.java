package dev.kizuna.meridian.brewing.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.ResidueKey;
import dev.kizuna.meridian.brewing.server.ResidueSnapshot;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * 玩家身上的残药跟玩家存档走：下线时从账本取出、写进玩家附件，上线时原样放回账本。
 *
 * <p>离线期间不衰减，上线接着算；下线躲药因此躲不掉。非玩家实体不走这里，区块卸载照旧清除。</p>
 */
final class BrewResidueSaves {
    private static final Codec<BrewKind> KIND = Codec.STRING.comapFlatMap(BrewResidueSaves::kind, BrewKind::path);
    private static final Codec<BrewQuality> QUALITY = Codec.INT.comapFlatMap(BrewResidueSaves::quality,
            BrewQuality::componentValue);
    private static final Codec<Saved> SAVED = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("source").forGetter(Saved::source),
            KIND.fieldOf("kind").forGetter(Saved::kind),
            QUALITY.fieldOf("quality").forGetter(Saved::quality),
            Codec.STRING.fieldOf("part").forGetter(Saved::part),
            Codec.DOUBLE.fieldOf("dose").forGetter(Saved::dose),
            Codec.DOUBLE.fieldOf("elapsed_seconds").forGetter(Saved::elapsedSeconds)
    ).apply(instance, Saved::new));

    /** 下线时身上还没散的残药；在线期间为空，上线放回后即移除。 */
    static final AttachmentType<List<Saved>> SAVED_RESIDUES = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, "saved_residues"),
            builder -> builder.persistent(SAVED.listOf()));

    private BrewResidueSaves() {
        // 只有静态的下线、上线两个入口。
    }

    static void initialize() {
        // 断线事件在原版保存玩家之前触发，写进附件的残药随这次保存落盘；登录事件时玩家存档已读回。
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> stash(handler.player));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> restore(handler.player));
    }

    static void stash(ServerPlayer player) {
        // 取出账本里以这名玩家为目标的全部残药；一份都没有就不留附件。
        List<Saved> saved = BrewResidues.takeTarget(player.getUUID()).stream().map(Saved::of).toList();
        if (saved.isEmpty()) {
            player.removeAttached(SAVED_RESIDUES);
        } else {
            player.setAttached(SAVED_RESIDUES, saved);
        }
    }

    static void restore(ServerPlayer player) {
        // 按下线时的剂量和已过时间放回，然后清掉附件，避免下次保存再写一份旧的。
        List<Saved> saved = player.removeAttached(SAVED_RESIDUES);
        if (saved == null || saved.isEmpty()) {
            return;
        }
        BrewResidues.restore(player, saved.stream().filter(value -> Double.isFinite(value.dose()) && value.dose() > 0
                && Double.isFinite(value.elapsedSeconds()) && value.elapsedSeconds() >= 0)
                .map(value -> value.snapshot(player.getUUID())).toList());
    }

    private static DataResult<BrewKind> kind(String path) {
        // 存档里的药种按稳定路径名读回，未知药种整条作废而不是猜一个。
        return Arrays.stream(BrewKind.values()).filter(kind -> kind.path().equals(path)).findFirst()
                .map(DataResult::success).orElseGet(() -> DataResult.error(() -> "未知残药药种：" + path));
    }

    private static DataResult<BrewQuality> quality(int value) {
        // 品质按组件档位读回，越界的档位作废。
        if (!BrewQuality.isComponentValue(value)) {
            return DataResult.error(() -> "未知残药品质：" + value);
        }
        return DataResult.success(BrewQuality.fromComponentValue(value));
    }

    /** 存档里的一份残药；目标就是附件所在的玩家，所以不另存。 */
    record Saved(UUID source, BrewKind kind, BrewQuality quality, String part, double dose, double elapsedSeconds) {
        static Saved of(ResidueSnapshot snapshot) {
            // 快照的目标就是正在下线的玩家，存档里只留其余字段。
            var key = snapshot.key();
            return new Saved(key.source(), key.kind(), snapshot.quality(), key.partId(), snapshot.dose(),
                    snapshot.elapsedSeconds());
        }

        ResidueSnapshot snapshot(UUID target) {
            // 读回时补上目标，交给账本按原值放回。
            return new ResidueSnapshot(new ResidueKey(source, target, kind, part), quality, dose, elapsedSeconds);
        }
    }
}
