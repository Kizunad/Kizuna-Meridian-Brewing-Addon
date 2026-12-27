package dev.kizuna.meridian.brewing.server.alchemy;

import java.util.Locale;

/**
 * 服丹以后有一段时间的药性，一种挂一个状态效果，状态效果的 ID 就是 {@link #path()}。
 * 同一种药性身上只有一份：再服重新计时，不叠倍数。
 */
public enum PillBoon {
    /** 水下氧气掉得慢。 */
    BREATH(0x5FB7C9, false),
    /** 解掉的那几种状态效果这段时间里加不上来。 */
    WARD(0x8FAE5A, false),
    /** 走跑跳打的饥饿消耗变少。 */
    FASTING(0xD9A441, false),
    /** 自然回血变快。 */
    STAUNCH(0xB23A3A, false),
    /** 皮肉慢慢修好。 */
    MENDING(0x8A5BA6, true),
    /** 肌肉的疲劳额外往下掉。 */
    VIGOR(0xE07B39, true),
    /** 大脑和精力中枢的疲劳额外往下掉。 */
    LUCIDITY(0x9AD0E6, true),
    /** 真元慢慢补进打通的经脉。 */
    QI_RETURN(0x6C7BD9, true),
    /** 清浊丹的药性：没散时不能再服。 */
    CLARITY(0xC9D6DF, false);

    private final int color;
    private final boolean everySecond;

    PillBoon(int color, boolean everySecond) {
        this.color = color;
        this.everySecond = everySecond;
    }

    public String path() {
        return "pill_" + name().toLowerCase(Locale.ROOT);
    }

    public int color() {
        return color;
    }

    /** 每秒要结算一次的；其余的只在别处来问时起作用。 */
    public boolean everySecond() {
        return everySecond;
    }
}
