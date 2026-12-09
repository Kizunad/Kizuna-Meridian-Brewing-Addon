package dev.kizuna.meridian.brewing.client;

import dev.kizuna.meridian.brewing.fabric.GolemWorkPose;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.animation.AnimationChannel;
import net.minecraft.client.animation.AnimationDefinition;
import net.minecraft.client.animation.Keyframe;
import net.minecraft.client.animation.KeyframeAnimation;
import net.minecraft.client.animation.KeyframeAnimations;
import net.minecraft.client.model.geom.ModelPart;

/**
 * 药炉铜傀儡的四段专用动作，骨骼沿用原版铜傀儡模型（body、head、两臂、两腿）。
 * 每段各自起止、各有重心和手脚路线，不借原版或别的生物的剪辑；开箱、放下仍用铜傀儡原版动作。
 * 时长与服务端结算刻对齐：抛出在 0.45 秒、舀起在 0.55 秒、递柴在 0.7 秒。
 */
final class GolemWorkAnimations {
    private GolemWorkAnimations() {}

    /** 贴墙爬：面朝墙，身子前压，两臂交替举过头顶扒住上沿，两腿交替蹬墙，一步一顿。 */
    static final AnimationDefinition CLIMB = AnimationDefinition.Builder.withLength(1.0F).looping()
            .addAnimation("body", rot(
                    k(0.0F, 24, 0, -6), k(0.25F, 30, 4, 0), k(0.5F, 24, 0, 6), k(0.75F, 30, -4, 0),
                    k(1.0F, 24, 0, -6)))
            .addAnimation("body", pos(
                    k(0.0F, 0, 0, 0), k(0.25F, 0, 0.8F, -0.4F), k(0.5F, 0, 0, 0), k(0.75F, 0, 0.8F, -0.4F),
                    k(1.0F, 0, 0, 0)))
            .addAnimation("head", rot(
                    k(0.0F, -42, 6, 0), k(0.5F, -42, -6, 0), k(1.0F, -42, 6, 0)))
            .addAnimation("right_arm", rot(
                    k(0.0F, -168, 0, 14), k(0.25F, -150, 0, 8), k(0.5F, -112, 0, 4), k(0.75F, -138, 0, 10),
                    k(1.0F, -168, 0, 14)))
            .addAnimation("left_arm", rot(
                    k(0.0F, -112, 0, -4), k(0.25F, -138, 0, -10), k(0.5F, -168, 0, -14), k(0.75F, -150, 0, -8),
                    k(1.0F, -112, 0, -4)))
            .addAnimation("right_leg", rot(
                    k(0.0F, 18, 0, 0), k(0.25F, -10, 0, 0), k(0.5F, -38, 0, 4), k(0.75F, -10, 0, 0),
                    k(1.0F, 18, 0, 0)))
            .addAnimation("left_leg", rot(
                    k(0.0F, -38, 0, -4), k(0.25F, -10, 0, 0), k(0.5F, 18, 0, 0), k(0.75F, -10, 0, 0),
                    k(1.0F, -38, 0, -4)))
            .build();

    /** 向锅里抛：右手拎料往后下方收、扭腰蓄势，转身由下往上甩出去，左脚上前半步，跟随后收回。 */
    static final AnimationDefinition TOSS = AnimationDefinition.Builder.withLength(0.8F)
            .addAnimation("body", rot(
                    k(0.0F, 0, 0, 0), k(0.25F, -8, 22, 4), k(0.45F, 12, -18, -3), k(0.6F, 8, -10, 0),
                    k(0.8F, 0, 0, 0)))
            .addAnimation("body", pos(
                    k(0.0F, 0, 0, 0), k(0.25F, 0, -0.6F, 0.4F), k(0.45F, 0, 0.2F, -0.6F), k(0.8F, 0, 0, 0)))
            .addAnimation("head", rot(
                    k(0.0F, 0, 0, 0), k(0.25F, 6, -16, 0), k(0.45F, -14, 12, 0), k(0.8F, 0, 0, 0)))
            .addAnimation("right_arm", rot(
                    k(0.0F, 0, 0, 0), k(0.25F, 52, 12, 18), k(0.45F, -152, -8, 6), k(0.6F, -112, 0, 4),
                    k(0.8F, 0, 0, 0)))
            .addAnimation("left_arm", rot(
                    k(0.0F, 0, 0, 0), k(0.25F, -34, 0, -12), k(0.45F, 28, 0, -6), k(0.8F, 0, 0, 0)))
            .addAnimation("right_leg", rot(
                    k(0.0F, 0, 0, 0), k(0.25F, 10, 0, 0), k(0.45F, 14, 0, 0), k(0.8F, 0, 0, 0)))
            .addAnimation("left_leg", rot(
                    k(0.0F, 0, 0, 0), k(0.25F, 6, 0, 0), k(0.45F, -24, 0, 0), k(0.6F, -18, 0, 0),
                    k(0.8F, 0, 0, 0)))
            .build();

    /** 舀药：屈膝探身，双手捧瓶伸进锅口压下去，停一下灌满，再端起到胸前看一眼。 */
    static final AnimationDefinition SCOOP = AnimationDefinition.Builder.withLength(0.9F)
            .addAnimation("body", rot(
                    k(0.0F, 0, 0, 0), k(0.3F, 34, 0, 0), k(0.55F, 46, 0, 0), k(0.75F, 6, 0, 0),
                    k(0.9F, 0, 0, 0)))
            .addAnimation("body", pos(
                    k(0.0F, 0, 0, 0), k(0.3F, 0, -1.0F, -0.8F), k(0.55F, 0, -1.6F, -1.2F), k(0.75F, 0, -0.2F, 0),
                    k(0.9F, 0, 0, 0)))
            .addAnimation("head", rot(
                    k(0.0F, 0, 0, 0), k(0.3F, 18, 0, 0), k(0.55F, 10, 0, 0), k(0.75F, 22, 0, 0),
                    k(0.9F, 0, 0, 0)))
            .addAnimation("right_arm", rot(
                    k(0.0F, 0, 0, 0), k(0.3F, -64, 0, 16), k(0.55F, -22, 0, 10), k(0.75F, -104, -18, 22),
                    k(0.9F, 0, 0, 0)))
            .addAnimation("left_arm", rot(
                    k(0.0F, 0, 0, 0), k(0.3F, -64, 0, -16), k(0.55F, -22, 0, -10), k(0.75F, -96, 16, -20),
                    k(0.9F, 0, 0, 0)))
            .addAnimation("right_leg", rot(
                    k(0.0F, 0, 0, 0), k(0.3F, -16, 0, 6), k(0.55F, -26, 0, 8), k(0.75F, -6, 0, 0),
                    k(0.9F, 0, 0, 0)))
            .addAnimation("left_leg", rot(
                    k(0.0F, 0, 0, 0), k(0.3F, -16, 0, -6), k(0.55F, -26, 0, -8), k(0.75F, -6, 0, 0),
                    k(0.9F, 0, 0, 0)))
            .build();

    /** 往炉底添柴：两腿岔开蹲下，左手撑膝，右手把柴从腰侧往前下方推进炉口，顿住，抽手起身。 */
    static final AnimationDefinition FEED = AnimationDefinition.Builder.withLength(1.2F)
            .addAnimation("body", rot(
                    k(0.0F, 0, 0, 0), k(0.35F, 30, -10, 0), k(0.7F, 40, 8, 0), k(0.9F, 34, 0, 0),
                    k(1.2F, 0, 0, 0)))
            .addAnimation("body", pos(
                    k(0.0F, 0, 0, 0), k(0.35F, 0, -2.2F, 0), k(0.7F, 0, -2.4F, -1.0F), k(0.9F, 0, -2.2F, 0),
                    k(1.2F, 0, 0, 0)))
            .addAnimation("head", rot(
                    k(0.0F, 0, 0, 0), k(0.35F, 24, 8, 0), k(0.7F, 8, -6, 0), k(0.9F, -12, 0, 0),
                    k(1.2F, 0, 0, 0)))
            .addAnimation("right_arm", rot(
                    k(0.0F, 0, 0, 0), k(0.35F, 20, 0, 24), k(0.7F, -88, -10, 8), k(0.9F, -70, 0, 12),
                    k(1.2F, 0, 0, 0)))
            .addAnimation("left_arm", rot(
                    k(0.0F, 0, 0, 0), k(0.35F, -32, 0, -18), k(0.7F, -36, 0, -16), k(0.9F, -32, 0, -18),
                    k(1.2F, 0, 0, 0)))
            .addAnimation("right_leg", rot(
                    k(0.0F, 0, 0, 0), k(0.35F, -34, 0, 22), k(0.9F, -34, 0, 22), k(1.2F, 0, 0, 0)))
            .addAnimation("left_leg", rot(
                    k(0.0F, 0, 0, 0), k(0.35F, -34, 0, -22), k(0.9F, -34, 0, -22), k(1.2F, 0, 0, 0)))
            .build();

    private static final Map<GolemWorkPose, AnimationDefinition> DEFINITIONS = new EnumMap<>(Map.of(
            GolemWorkPose.CLIMB, CLIMB, GolemWorkPose.TOSS, TOSS, GolemWorkPose.SCOOP, SCOOP,
            GolemWorkPose.FEED, FEED));

    /** 按模型根烘好四段；NONE 不在表里。 */
    static Map<GolemWorkPose, KeyframeAnimation> bake(ModelPart root) {
        Map<GolemWorkPose, KeyframeAnimation> baked = new EnumMap<>(GolemWorkPose.class);
        DEFINITIONS.forEach((pose, definition) -> baked.put(pose, definition.bake(root)));
        return baked;
    }

    private record Key(float time, float x, float y, float z) {}

    private static Key k(float time, float x, float y, float z) {
        return new Key(time, x, y, z);
    }

    private static AnimationChannel rot(Key... keys) {
        Keyframe[] frames = new Keyframe[keys.length];
        for (int i = 0; i < keys.length; i++) {
            frames[i] = new Keyframe(keys[i].time(), KeyframeAnimations.degreeVec(keys[i].x(), keys[i].y(), keys[i].z()),
                    AnimationChannel.Interpolations.CATMULLROM);
        }
        return new AnimationChannel(AnimationChannel.Targets.ROTATION, frames);
    }

    private static AnimationChannel pos(Key... keys) {
        Keyframe[] frames = new Keyframe[keys.length];
        for (int i = 0; i < keys.length; i++) {
            frames[i] = new Keyframe(keys[i].time(), KeyframeAnimations.posVec(keys[i].x(), keys[i].y(), keys[i].z()),
                    AnimationChannel.Interpolations.CATMULLROM);
        }
        return new AnimationChannel(AnimationChannel.Targets.POSITION, frames);
    }
}
