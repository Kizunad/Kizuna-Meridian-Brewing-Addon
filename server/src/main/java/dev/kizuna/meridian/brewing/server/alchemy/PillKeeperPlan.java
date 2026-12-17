package dev.kizuna.meridian.brewing.server.alchemy;

import dev.kizuna.meridian.brewing.server.TimingWindow;

/**
 * 守炉的下一步（铜傀儡守三阶丹炉用的规则层，不管谁来做、怎么走过去）：
 * 武火里按时窗投辅药、引药（落在时窗中段，留出走位的余量），武火走完封炉，温养走完开炉。
 * 起火前投主药、起火由炼丹的人自己来：选哪张丹方是人的事。
 */
public final class PillKeeperPlan {
    /** 在时窗里多靠后才投：0 是窗口一开就投，0.5 是正中。取中段偏前，给走位和动作留余量。 */
    public static final double WINDOW_POINT = 0.35;

    public enum Step { WAIT, FEED_ACCESSORY, FEED_CATALYST, SEAL, OPEN }

    private PillKeeperPlan() {
    }

    public static Step next(PillFurnace furnace) {
        PillFurnace.Snapshot now = furnace.snapshot();
        PillRecipe recipe = furnace.recipe();
        return switch (now.state()) {
            case STRONG_FIRE -> {
                if (now.accessory() == null && due(recipe.accessoryWindow(), now.stageSeconds())) {
                    yield Step.FEED_ACCESSORY;
                }
                if (now.catalyst() == null && due(recipe.catalystWindow(), now.stageSeconds())) {
                    yield Step.FEED_CATALYST;
                }
                yield Step.WAIT;
            }
            case AWAITING_SEAL -> Step.SEAL;
            case READY -> Step.OPEN;
            default -> Step.WAIT;
        };
    }

    /** 该投了：已过时窗里的投药点、还没出窗。 */
    static boolean due(TimingWindow window, double elapsed) {
        double point = window.startSeconds() + (window.endSeconds() - window.startSeconds()) * WINDOW_POINT;
        return elapsed >= point && window.contains(elapsed);
    }
}
