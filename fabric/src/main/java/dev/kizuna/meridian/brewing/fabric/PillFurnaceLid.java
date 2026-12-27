package dev.kizuna.meridian.brewing.fabric;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.Mth;

/**
 * 整座放下的丹炉，炉盖怎么动：读 {@code pill_model/} 里各阶的 {@code -lid.json}，每刻一个姿势，刻数和 PA 的炼丹剪辑一致。
 * 二、三阶的盖在人头顶上，由真炁催着自己升起移开，不用手提；一阶小泥炉的盖跟着人的手走，搁在炉边的泥托上。
 */
final class PillFurnaceLid {
    /** 上方压着方块时小泥炉的盖只能离开炉口这么高（像素），再高就进那个方块了。 */
    private static final float LOW_LIFT = 0.8F;
    static final PillFurnaceLid FIRST_TIER = load("pill-v3-lv1-lid", 0);
    static final PillFurnaceLid SECOND_TIER = load("pill-v2-lv2-lid", 0.6F);
    static final PillFurnaceLid THIRD_TIER = load("pill-v2-lv3-lid", 0.8F);
    /** 移开的盖悬在半空，这么多刻上下浮一个来回。 */
    private static final double FLOAT_TICKS = 40;
    /** 一段放完以后多停几刻末姿，等方块状态送到，盖才不会闪一下。 */
    static final int HOLD = 5;

    /** 一段盖的动作，名字对着资源里的键。 */
    enum Clip {
        OPEN("lid_open"), CLOSE("lid_close"), TAKE("lid_take"), FAIL("lid_fail");

        private final String key;

        Clip(String key) {
            this.key = key;
        }
    }

    /**
     * 盖的一个姿势：先绕支点转（度，次序 X、Y、Z），再移（像素），正面朝北。
     */
    record Pose(float x, float y, float z, float turnX, float turnY, float turnZ) {
        static final Pose SHUT = new Pose(0, 0, 0, 0, 0, 0);

        Pose towards(Pose next, float part) {
            return new Pose(Mth.lerp(part, x, next.x), Mth.lerp(part, y, next.y), Mth.lerp(part, z, next.z),
                    Mth.lerp(part, turnX, next.turnX), Mth.lerp(part, turnY, next.turnY),
                    Mth.lerp(part, turnZ, next.turnZ));
        }

        Pose lifted(float pixels) {
            return new Pose(x, y + pixels, z, turnX, turnY, turnZ);
        }

        /** 盖原地往上跳 {@code pixels} 像素。 */
        static Pose hop(float pixels) {
            return new Pose(0, pixels, 0, 0, 0, 0);
        }
    }

    private final float pivot;
    private final float drift;
    private final Map<Clip, List<Pose>> clips;
    private final Pose raised;
    private final Pose low;
    private final Pose aside;

    private PillFurnaceLid(float pivot, float drift, Map<Clip, List<Pose>> clips) {
        this.pivot = pivot;
        this.drift = drift;
        // 移开的姿势是掀盖的末姿，提起的姿势是封炉放下前的那一刻，和剪辑接得上。
        this.clips = clips;
        aside = clips.get(Clip.OPEN).getLast();
        Pose lifted = clips.get(Clip.OPEN).stream().filter(pose -> pose.z() == 0).reduce((first, second) -> second)
                .orElseThrow();
        // 小泥炉的盖一离炉口就往手边走，没有先直着提起的一步：提着的姿势取开炉取丹时提到最高的那一刻。
        boolean straight = lifted.equals(Pose.SHUT);
        raised = straight ? clips.get(Clip.TAKE).stream().max(Comparator.comparingDouble(Pose::y)).orElseThrow()
                : lifted;
        low = straight ? Pose.hop(LOW_LIFT) : raised;
    }

    static PillFurnaceLid of(int tier) {
        return switch (tier) {
            case PillFurnaceForm.FIRST_TIER -> FIRST_TIER;
            case PillFurnaceForm.THIRD_TIER -> THIRD_TIER;
            default -> SECOND_TIER;
        };
    }

    /** 盖绕这么高的一点转（像素，在炉子正中）。 */
    float pivot() {
        return pivot;
    }

    private static PillFurnaceLid load(String name, float drift) {
        String path = "/meridian_brewing/pill_model/" + name + ".json";
        try (InputStream input = PillFurnaceLid.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IllegalStateException("缺炉盖动作表 " + path);
            }
            JsonObject json = JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            JsonObject rows = json.getAsJsonObject("clips");
            Map<Clip, List<Pose>> clips = new EnumMap<>(Clip.class);
            for (Clip clip : Clip.values()) {
                clips.put(clip, poses(rows.getAsJsonArray(clip.key)));
            }
            return new PillFurnaceLid(json.getAsJsonArray("pivot").get(1).getAsFloat(), drift, clips);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static List<Pose> poses(JsonArray rows) {
        List<Pose> poses = new ArrayList<>();
        rows.forEach(element -> {
            JsonArray row = element.getAsJsonArray();
            poses.add(new Pose(row.get(0).getAsFloat(), row.get(1).getAsFloat(), row.get(2).getAsFloat(),
                    row.get(3).getAsFloat(), row.get(4).getAsFloat(), row.get(5).getAsFloat()));
        });
        return List.copyOf(poses);
    }

    /** 没有动作在放时，盖照方块状态停在哪；移开的盖从 {@code since} 刻前开始轻轻上下浮。 */
    Pose resting(PillFurnaceBlock.Lid lid, double since) {
        return switch (lid) {
            case CLOSED -> Pose.SHUT;
            case AJAR -> raised;
            case RAISED -> low;
            default -> aside.lifted((float) (drift * Math.sin(since / FLOAT_TICKS * 2 * Math.PI)));
        };
    }

    /** 这一段放到原速第 {@code elapsed} 刻时的姿势；放过头就停在末姿。 */
    Pose at(Clip clip, double elapsed) {
        List<Pose> poses = clips.get(clip);
        int frame = Mth.clamp(Mth.floor(elapsed), 0, poses.size() - 1);
        int next = Math.min(frame + 1, poses.size() - 1);
        return poses.get(frame).towards(poses.get(next), Mth.clamp((float) (elapsed - frame), 0, 1));
    }

    /** 这一段连同末姿多停的几刻，到原速第几刻算完。 */
    int until(Clip clip) {
        return clips.get(clip).size() - 1 + HOLD;
    }
}
