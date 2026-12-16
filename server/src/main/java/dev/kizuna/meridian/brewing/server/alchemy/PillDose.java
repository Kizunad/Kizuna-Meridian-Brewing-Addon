package dev.kizuna.meridian.brewing.server.alchemy;

import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import java.util.ArrayList;
import java.util.List;

/**
 * 服一颗丹：每项成长先按这张丹方的上限截，再交给成长账（它还会按全身总上限截）。
 * 丹毒没消时再服，这一颗的成长按丹毒打折，折数由调用方从丹毒设置里算好传进来。
 */
public final class PillDose {
    private PillDose() {
    }

    /** 一项成长这一颗实际给了多少。 */
    public record Granted(PillGrowth growth, double requested, double granted) {
    }

    public static List<Granted> take(PillRecipe recipe, BodySnapshot body, BodyActivity.Builder activity,
                                     PillGrowthPort growth, double toxinFactor) {
        if (!Double.isFinite(toxinFactor) || toxinFactor < 0 || toxinFactor > 1) {
            throw new IllegalArgumentException("丹毒折数要在 0 到 1 之间：" + toxinFactor);
        }
        var result = new ArrayList<Granted>();
        String source = recipe.growthSourceId();
        BodySnapshot current = body;
        for (PillGrowth item : recipe.growth()) {
            double room = Math.max(0, item.recipeCap() - growth.granted(current, item.target(), source));
            double requested = Math.min(item.amount() * toxinFactor, room);
            double given = 0;
            if (requested > 0) {
                PillGrowthPort.Grant grant = growth.grant(current, activity, item.target(), source, requested);
                given = grant.granted();
                current = grant.body();
            }
            result.add(new Granted(item, requested, given));
        }
        return List.copyOf(result);
    }
}
