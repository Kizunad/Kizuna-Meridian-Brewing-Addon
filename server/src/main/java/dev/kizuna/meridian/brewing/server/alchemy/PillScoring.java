package dev.kizuna.meridian.brewing.server.alchemy;

import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.BrewScoring;
import dev.kizuna.meridian.brewing.server.IngredientBatch;
import dev.kizuna.meridian.brewing.server.TimingWindow;
import java.util.List;
import java.util.Optional;

/**
 * 一炉丹的评分：料、火候、投料时机沿用熬药的规则，另加「控元」「温养」两项。满分 100，药渣线和四档品质都和熬药一样。
 *
 * <p>控元看温养段真元付足了几成；温养看温养段火候守住了几成。焦炉照熬药的焦锅扣分。</p>
 */
public final class PillScoring {
    public static final int INGREDIENT_MAX = 20;
    public static final int HEAT_MAX = 25;
    public static final int TIMING_MAX = (int) (BrewScoring.ACCESSORY_IN_WINDOW_SCORE
            + BrewScoring.CATALYST_IN_WINDOW_SCORE);
    public static final int QI_MAX = 15;
    public static final int TEMPERING_MAX = 20;

    private PillScoring() {}

    public record Score(int ingredient, int heat, int timing, int qi, int tempering, int scorchPenalty, int total,
                        Optional<BrewQuality> quality) {
        public boolean dross() {
            return quality.isEmpty();
        }
    }

    /**
     * @param fireInBand 文火、武火两段合起来守在火候带里的比例，0–1
     * @param qiPaid 温养段真元付足的比例，0–1
     * @param temperingInBand 温养段守在火候带里的比例，0–1
     */
    public static Score score(List<IngredientBatch> primaries, IngredientBatch accessory, IngredientBatch catalyst,
                              long currentGameDay, double fireInBand, TimingWindow accessoryWindow,
                              Double accessorySeconds, TimingWindow catalystWindow, Double catalystSeconds,
                              double qiPaid, double temperingInBand, int scorchCount) {
        if (primaries == null || primaries.isEmpty() || currentGameDay < 0 || scorchCount < 0) {
            throw new IllegalArgumentException("丹的评分输入不完整");
        }
        int ingredient = ingredientScore(primaries, accessory, catalyst, currentGameDay);
        int heat = fraction(HEAT_MAX, fireInBand);
        int timing = BrewScoring.timingScore(accessoryWindow, accessorySeconds, catalystWindow, catalystSeconds);
        int qi = fraction(QI_MAX, qiPaid);
        int tempering = fraction(TEMPERING_MAX, temperingInBand);
        int penalty = scorchCount * BrewScoring.SCORCH_PENALTY;
        int total = Math.max(0, Math.min(100, ingredient + heat + timing + qi + tempering - penalty));
        Optional<BrewQuality> quality = BrewScoring.qualityOf(total, catalyst != null);
        return new Score(ingredient, heat, timing, qi, tempering, penalty, total, quality);
    }

    /** 主药各味、辅药、引药的炮制倍率取平均；辅药没下按 0 计，引药没下就不进分母。 */
    static int ingredientScore(List<IngredientBatch> primaries, IngredientBatch accessory, IngredientBatch catalyst,
                               long currentGameDay) {
        double sum = 0;
        int count = primaries.size() + 1;
        for (IngredientBatch primary : primaries) {
            sum += primary.scoreMultiplier(currentGameDay);
        }
        if (accessory != null) {
            sum += accessory.scoreMultiplier(currentGameDay);
        }
        if (catalyst != null) {
            sum += catalyst.scoreMultiplier(currentGameDay);
            count++;
        }
        return (int) Math.round(INGREDIENT_MAX * Math.min(1.0, sum / count));
    }

    private static int fraction(int max, double share) {
        if (!Double.isFinite(share) || share < 0 || share > 1.0 + 1e-9) {
            throw new IllegalArgumentException("比例要在 0 到 1 之间：" + share);
        }
        return (int) Math.round(max * Math.min(1.0, share));
    }
}
