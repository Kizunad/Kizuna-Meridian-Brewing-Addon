package dev.kizuna.meridian.brewing.server.alchemy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import dev.kizuna.meridian.brewing.server.BrewQiRule;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.FireKind;
import dev.kizuna.meridian.brewing.server.HeatBand;
import dev.kizuna.meridian.brewing.server.IngredientBatch;
import dev.kizuna.meridian.brewing.server.TimingWindow;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.Test;

/** 守炉规则：人投主药起火以后，按规则走的守炉者能炼出极品；时窗外不投，每味只投一次。 */
public final class PillKeeperPlanTest {
    private static final long DAY = 5;
    private static final String PRIMARY_A = "minecraft:nether_wart";
    private static final String PRIMARY_B = "minecraft:ghast_tear";
    private static final String ACCESSORY = "minecraft:sugar_cane";
    private static final String CATALYST = "minecraft:blaze_powder";

    @Test
    public void keeperFinishesABatchAtTopQuality() {
        PillFurnace furnace = lit();
        List<String> done = new ArrayList<>();
        PillFurnace.Outcome outcome = null;
        for (int second = 0; second < 400 && outcome == null; second++) {
            PillKeeperPlan.Step step = PillKeeperPlan.next(furnace);
            switch (step) {
                case FEED_ACCESSORY -> assertTrue(furnace.feed(IngredientBatch.prepared(ACCESSORY, DAY)).accepted());
                case FEED_CATALYST -> assertTrue(furnace.feed(IngredientBatch.prepared(CATALYST, DAY)).accepted());
                case SEAL -> assertTrue(furnace.seal().accepted());
                case OPEN -> outcome = furnace.open(DAY);
                case WAIT -> { }
            }
            if (step != PillKeeperPlan.Step.WAIT) {
                done.add(step.name());
            }
            if (outcome == null) {
                furnace.tick(1.0, target(furnace.state()), 1.0);
            }
        }
        assertEquals(List.of("FEED_ACCESSORY", "FEED_CATALYST", "SEAL", "OPEN"), done);
        assertEquals(Optional.of(BrewQuality.SUPERIOR), outcome.quality());
    }

    @Test
    public void feedsOnlyInsideTheWindowAndNotBeforeIgnition() {
        PillFurnace open = new PillFurnace(recipe());
        assertEquals(PillKeeperPlan.Step.WAIT, PillKeeperPlan.next(open));
        TimingWindow window = new TimingWindow(10, 20);
        assertFalse(PillKeeperPlan.due(window, 9.9));
        assertFalse(PillKeeperPlan.due(window, 12.0));
        assertTrue(PillKeeperPlan.due(window, 13.5));
        assertTrue(PillKeeperPlan.due(window, 20.0));
        assertFalse(PillKeeperPlan.due(window, 20.1));
    }

    private static double target(PillFurnace.State state) {
        return switch (state) {
            case GENTLE_FIRE -> 68;
            case STRONG_FIRE, AWAITING_SEAL -> 90;
            default -> 75;
        };
    }

    private static PillFurnace lit() {
        PillFurnace furnace = new PillFurnace(recipe());
        furnace.feed(IngredientBatch.prepared(PRIMARY_A, DAY));
        furnace.feed(IngredientBatch.prepared(PRIMARY_B, DAY));
        assertTrue(furnace.ignite().accepted());
        return furnace;
    }

    private static PillRecipe recipe() {
        var stages = new EnumMap<PillStage, PillStageRule>(PillStage.class);
        stages.put(PillStage.GENTLE_FIRE, new PillStageRule(new HeatBand(60, 75), 40));
        stages.put(PillStage.STRONG_FIRE, new PillStageRule(new HeatBand(85, 95), 60));
        stages.put(PillStage.TEMPERING, new PillStageRule(new HeatBand(70, 80), 120));
        var yields = new EnumMap<BrewQuality, Integer>(BrewQuality.class);
        yields.put(BrewQuality.POOR, 1);
        yields.put(BrewQuality.COMMON, 2);
        yields.put(BrewQuality.FINE, 3);
        yields.put(BrewQuality.SUPERIOR, 4);
        return new PillRecipe("yangxin", "yangxin", FireKind.SUN_FIRE, stages, List.of(PRIMARY_A, PRIMARY_B), ACCESSORY,
                new TimingWindow(10, 20), CATALYST, new TimingWindow(35, 45), BrewQiRule.NONE, 0.5,
                List.of(new PillGrowth(new PillGrowth.Organ("heart", PillGrowth.OrganStat.RECOVERY), 0.02, 0.2)),
                List.of(), "meridian:fire", 1, yields, Set.of());
    }
}
