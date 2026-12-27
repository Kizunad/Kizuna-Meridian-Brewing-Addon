package dev.kizuna.meridian.brewing.fabric;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** 包里自带的丹按什么次序排：肌肉、器官、部位血量、部位硬度，每类先寻常后难炼，最后是疗伤解毒的。创造栏和图鉴共用。 */
public final class PillOrder {
    public static final List<String> IDS = List.of(
            "tiebi", "zhuangjin", "tongbi", "benlei", "longxiang",
            "yangxin", "gushen", "runfei", "jianpi", "yanggan",
            "peiyuan", "houji", "wenzu", "huding", "dapeiyuan",
            "tiegu", "tieshou", "tongpi", "tongtou", "jingang",
            "zhixue", "huayu", "jiedu", "qingzhuo", "huiyuan", "xiaofa", "xingshen", "bigu", "biqi");

    private PillOrder() {
    }

    /** 把丹方 ID 排好：自带的按上面的次序，数据包另加的接在后面按字母排。 */
    static List<String> sort(Collection<String> ids) {
        var sorted = new ArrayList<>(ids);
        sorted.sort(Comparator.comparingInt(PillOrder::rank).thenComparing(Comparator.naturalOrder()));
        return List.copyOf(sorted);
    }

    private static int rank(String id) {
        int index = IDS.indexOf(id);
        return index < 0 ? IDS.size() : index;
    }
}
