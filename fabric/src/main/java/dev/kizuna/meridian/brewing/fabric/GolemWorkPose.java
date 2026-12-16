package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.world.entity.animal.golem.CopperGolem;

/**
 * 药炉、丹炉铜傀儡的专用动作，经实体同步数据发到客户端。每种动作有自己的剪辑（客户端 GolemWorkAnimations）；
 * 开关箱、放下沿用铜傀儡原版的开箱/放物动作（日常通用动作）。
 * 同步值低 3 位存动作，加上 ALCHEMY_* 三个以后 8 个位置已用满；再加动作要先把 {@link #of} 和 {@link #set} 扩到 4 位
 * （翻转位挪到第 5 位）。
 */
public enum GolemWorkPose {
    NONE, CLIMB, TOSS, SCOOP, FEED,
    /** 丹炉：贴壁往炉心口投辅药、引药；第 12 刻药落进炉。 */
    ALCHEMY_FEED,
    /** 丹炉：双臂推盖封炉；第 14 刻盖合上，第 18、22 刻两次拍盖。 */
    ALCHEMY_SEAL,
    /** 丹炉：左手掀盖、右手探进炉心口捞丹放进背篮；第 10 刻掀盖，第 22 刻丹离手进篮。 */
    ALCHEMY_TAKE;

    /** 同步值：低 3 位是动作，第 4 位每起一次动作翻转，让同一动作连做两次也能重新起播。 */
    public static GolemWorkPose of(byte packed) {
        int index = packed & 0x7;
        return index < values().length ? values()[index] : NONE;
    }

    public static boolean restart(byte previous, byte current) {
        return previous != current;
    }

    /** 实体侧的同步入口，由 CopperGolem 的混入实现。 */
    public interface Holder {
        byte meridianBrewing$workPose();

        void meridianBrewing$setWorkPose(byte packed);
    }

    /** 客户端每种动作的播放状态，由 CopperGolem 的混入持有。 */
    public interface Animated {
        net.minecraft.world.entity.AnimationState meridianBrewing$animation(GolemWorkPose pose);
    }

    static GolemWorkPose current(CopperGolem golem) {
        return of(((Holder) golem).meridianBrewing$workPose());
    }

    static void set(CopperGolem golem, GolemWorkPose pose, boolean restart) {
        Holder holder = (Holder) golem;
        byte packed = holder.meridianBrewing$workPose();
        int flip = packed & 0x8;
        if (restart) {
            flip ^= 0x8;
        }
        byte next = (byte) (pose.ordinal() | flip);
        if (next != packed) {
            holder.meridianBrewing$setWorkPose(next);
        }
    }
}
