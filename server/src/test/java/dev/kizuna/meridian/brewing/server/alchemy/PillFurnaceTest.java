package dev.kizuna.meridian.brewing.server.alchemy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import dev.kizuna.meridian.brewing.server.BrewQiRule;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.BrewScoring;
import dev.kizuna.meridian.brewing.server.FireKind;
import dev.kizuna.meridian.brewing.server.HeatBand;
import dev.kizuna.meridian.brewing.server.IngredientBatch;
import dev.kizuna.meridian.brewing.server.TimingWindow;
import java.util.EnumMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.Test;

/** 丹炉四段工序：投药、文火、武火、封炉温养、开炉；评分多出控元和温养两项。 */
public final class PillFurnaceTest {
    private static final long DAY = 5;
    private static final String PRIMARY_A = "minecraft:nether_wart";
    private static final String PRIMARY_B = "minecraft:ghast_tear";
    private static final String ACCESSORY = "minecraft:sugar_cane";
    private static final String CATALYST = "minecraft:blaze_powder";
    private static final double GENTLE = 68;
    private static final double STRONG = 90;
    private static final double TEMPER = 75;

    @Test
    public void carefulRunYieldsTopQualityPills() {
        PillFurnace furnace = loadedAndLit();
        runStrongFire(furnace, STRONG, true);
        assertTrue(furnace.seal().accepted());
        temper(furnace, TEMPER, 1.0);
        assertEquals(PillFurnace.State.READY, furnace.state());
        PillFurnace.Outcome outcome = furnace.open(DAY);
        assertEquals(Optional.of(BrewQuality.SUPERIOR), outcome.quality());
        assertEquals(4, outcome.count());
        assertEquals(PillScoring.QI_MAX, outcome.score().qi());
        assertEquals(PillScoring.TIMING_MAX, outcome.score().timing());
    }

    @Test
    public void unpaidQiAndColdTemperingCostTheirOwnScores() {
        PillFurnace paid = loadedAndLit();
        runStrongFire(paid, STRONG, true);
        paid.seal();
        temper(paid, TEMPER, 1.0);

        PillFurnace starved = loadedAndLit();
        runStrongFire(starved, STRONG, true);
        starved.seal();
        temper(starved, 40, 0.0);

        var good = paid.score(DAY);
        var bad = starved.score(DAY);
        assertEquals(0, bad.qi());
        assertEquals(0, bad.tempering());
        assertEquals(good.heat(), bad.heat());
        assertEquals(good.total() - PillScoring.QI_MAX - good.tempering(), bad.total());
    }

    @Test
    public void primariesMustMatchAndBeCompleteBeforeIgnition() {
        PillFurnace furnace = new PillFurnace(recipe());
        assertTrue(furnace.feed(IngredientBatch.raw("minecraft:dirt")).returned());
        assertTrue(furnace.feed(IngredientBatch.prepared(PRIMARY_A, DAY)).accepted());
        assertTrue(furnace.feed(IngredientBatch.prepared(PRIMARY_A, DAY)).returned());
        assertTrue(furnace.ignite().returned());
        assertTrue(furnace.feed(IngredientBatch.prepared(PRIMARY_B, DAY)).accepted());
        assertTrue(furnace.feed(IngredientBatch.prepared(ACCESSORY, DAY)).returned());
        assertTrue(furnace.ignite().accepted());
        assertEquals(PillFurnace.State.GENTLE_FIRE, furnace.state());
    }

    @Test
    public void accessoryAndCatalystOnlyGoInDuringStrongFire() {
        PillFurnace furnace = loadedAndLit();
        assertTrue(furnace.feed(IngredientBatch.prepared(ACCESSORY, DAY)).returned());
        runFor(furnace, 40, GENTLE, 0);
        assertEquals(PillFurnace.State.STRONG_FIRE, furnace.state());
        runFor(furnace, 12, STRONG, 0);
        assertTrue(furnace.feed(IngredientBatch.prepared(ACCESSORY, DAY)).accepted());
        assertTrue(furnace.feed(IngredientBatch.prepared(ACCESSORY, DAY)).returned());
        assertTrue(furnace.seal().returned());
    }

    @Test
    public void openingBeforeTemperingEndsGivesDross() {
        PillFurnace furnace = loadedAndLit();
        runStrongFire(furnace, STRONG, true);
        furnace.seal();
        runFor(furnace, 60, TEMPER, 1.0);
        PillFurnace.Outcome outcome = furnace.open(DAY);
        assertTrue(outcome.dross());
        assertEquals(0, outcome.count());
        assertEquals("message.meridian_brewing.alchemy.open.early", outcome.message().key());
    }

    @Test
    public void lowScoreGivesDrossNotExplosion() {
        PillFurnace furnace = new PillFurnace(recipe());
        furnace.feed(IngredientBatch.raw(PRIMARY_A));
        furnace.feed(IngredientBatch.raw(PRIMARY_B));
        furnace.ignite();
        runFor(furnace, 40, 20, 0);
        runFor(furnace, 60, 20, 0);
        furnace.seal();
        temper(furnace, 20, 0);
        PillFurnace.Outcome outcome = furnace.open(DAY);
        assertTrue(outcome.score().total() < BrewScoring.SCRAP_THRESHOLD);
        assertTrue(outcome.dross());
        assertEquals("message.meridian_brewing.alchemy.open.dross", outcome.message().key());
    }

    @Test
    public void overheatingStrongFireScorches() {
        PillFurnace furnace = loadedAndLit();
        runFor(furnace, 40, GENTLE, 0);
        runFor(furnace, 60, 130, 0);
        assertTrue(furnace.scorchCount() > 0);
        assertTrue(furnace.score(DAY).scorchPenalty() > 0);
    }

    @Test
    public void snapshotResumesTheSameBatch() {
        PillFurnace furnace = loadedAndLit();
        runStrongFire(furnace, STRONG, true);
        furnace.seal();
        runFor(furnace, 30, TEMPER, 0.5);
        PillFurnace resumed = PillFurnace.restore(recipe(), furnace.snapshot());
        runFor(furnace, 90, TEMPER, 1.0);
        runFor(resumed, 90, TEMPER, 1.0);
        assertEquals(furnace.state(), resumed.state());
        assertEquals(furnace.score(DAY), resumed.score(DAY));
    }

    @Test
    public void temperingQiIsOnlyOwedWhileTempering() {
        PillFurnace furnace = loadedAndLit();
        assertEquals(0, furnace.temperingQiFor(1), 1e-9);
        runStrongFire(furnace, STRONG, true);
        furnace.seal();
        assertEquals(0.5, furnace.temperingQiFor(1), 1e-9);
    }

    @Test
    public void openingAnUnlitFurnaceIsNotABatch() {
        PillFurnace furnace = new PillFurnace(recipe());
        assertThrows(IllegalStateException.class, () -> furnace.open(DAY));
        assertFalse(furnace.currentStage().isPresent());
    }

    private static PillFurnace loadedAndLit() {
        PillFurnace furnace = new PillFurnace(recipe());
        furnace.feed(IngredientBatch.prepared(PRIMARY_A, DAY));
        furnace.feed(IngredientBatch.prepared(PRIMARY_B, DAY));
        assertTrue(furnace.ignite().accepted());
        return furnace;
    }

    /** 文火走满，再按时窗投辅药、引药把武火走满。 */
    private static void runStrongFire(PillFurnace furnace, double strong, boolean withCatalyst) {
        runFor(furnace, 40, GENTLE, 0);
        runFor(furnace, 15, strong, 0);
        assertTrue(furnace.feed(IngredientBatch.prepared(ACCESSORY, DAY)).accepted());
        runFor(furnace, 25, strong, 0);
        if (withCatalyst) {
            assertTrue(furnace.feed(IngredientBatch.prepared(CATALYST, DAY)).accepted());
        }
        runFor(furnace, 20, strong, 0);
        assertEquals(PillFurnace.State.AWAITING_SEAL, furnace.state());
    }

    private static void temper(PillFurnace furnace, double target, double qi) {
        runFor(furnace, 120, target, qi);
    }

    private static void runFor(PillFurnace furnace, int seconds, double target, double qi) {
        for (int i = 0; i < seconds; i++) {
            furnace.tick(1.0, target, qi);
        }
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
