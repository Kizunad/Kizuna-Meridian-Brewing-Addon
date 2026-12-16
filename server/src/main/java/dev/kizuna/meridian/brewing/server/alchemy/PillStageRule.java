package dev.kizuna.meridian.brewing.server.alchemy;

import dev.kizuna.meridian.brewing.server.HeatBand;

/** 一段火要守的温度带和这一段走多少秒。 */
public record PillStageRule(HeatBand heat, double seconds) {
    public PillStageRule {
        if (heat == null) {
            throw new IllegalArgumentException("丹方缺火候带");
        }
        if (!Double.isFinite(seconds) || seconds <= 0) {
            throw new IllegalArgumentException("丹方一段火的时长必须是正数：" + seconds);
        }
    }
}
