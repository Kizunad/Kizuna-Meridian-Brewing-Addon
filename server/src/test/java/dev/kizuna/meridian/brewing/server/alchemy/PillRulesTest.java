package dev.kizuna.meridian.brewing.server.alchemy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.protobuf.Any;
import dev.kizuna.meridian.brewing.protocol.pb.PillRecipeMessages.PillRecipeBook;
import dev.kizuna.meridian.brewing.server.BrewQiRule;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.FireKind;
import dev.kizuna.meridian.brewing.server.HeatBand;
import dev.kizuna.meridian.brewing.server.TimingWindow;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.Test;

/** 丹方校验、丹方账本存取、服一颗丹按丹方上限和丹毒折数给成长。 */
public final class PillRulesTest {
    private static final PillGrowth.Target LEFT = new PillGrowth.Muscle("left_rectus_femoris",
            PillGrowth.MuscleStat.ENDURANCE);
    private static final PillGrowth.Target RIGHT = new PillGrowth.Muscle("right_rectus_femoris",
            PillGrowth.MuscleStat.ENDURANCE);

    @Test
    public void validRecipeKeepsItsStagesAndSourceId() {
        PillRecipe recipe = recipe(List.of(new PillGrowth(LEFT, 0.01, 0.1)), new TimingWindow(10, 20));
        assertEquals(220, recipe.totalSeconds(), 1e-9);
        assertEquals("meridian_brewing:zhuangjin", recipe.growthSourceId());
    }

    @Test
    public void windowsOutsideStrongFireAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> recipe(List.of(new PillGrowth(LEFT, 0.01, 0.1)), new TimingWindow(50, 61)));
    }

    @Test
    public void duplicateGrowthTargetsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> recipe(
                List.of(new PillGrowth(LEFT, 0.01, 0.1), new PillGrowth(LEFT, 0.02, 0.1)), new TimingWindow(10, 20)));
    }

    @Test
    public void capBelowOnePillIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new PillGrowth(LEFT, 0.02, 0.01));
    }

    @Test
    public void unknownToxinElementIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new PillRecipe("x", "x", FireKind.SUN_FIRE, stages(),
                List.of("minecraft:nether_wart"), "minecraft:sugar", new TimingWindow(10, 20), "minecraft:ghast_tear",
                new TimingWindow(30, 40), BrewQiRule.NONE, 0.5, List.of(new PillGrowth(LEFT, 0.01, 0.1)),
                List.of(), "meridian:void", 1, yields(), Set.of()));
    }

    @Test
    public void effectsAloneMakeAPillAndOnlyToxinClearingMayLeaveNoToxin() {
        var food = new PillEffect.Food(4, 2);
        assertEquals(List.of(food), withEffects("bigu", List.of(food), 1).effects());
        assertThrows(IllegalArgumentException.class, () -> withEffects("bigu", List.of(), 1));
        assertThrows(IllegalArgumentException.class, () -> withEffects("bigu", List.of(food), 0));
        assertThrows(IllegalArgumentException.class, () -> withEffects("bigu", List.of(food, food), 1));
        assertEquals(0, withEffects("qingzhuo", List.of(new PillEffect.ClearPillToxin(1, 600)), 0).toxinLevels());
    }

    @Test
    public void alternativeFormulaCountsTowardTheOriginalPill() {
        PillRecipe other = new PillRecipe("tiebi_tiger", "tiebi", FireKind.SUN_FIRE, stages(),
                List.of("minecraft:nether_wart"), "minecraft:sugar", new TimingWindow(10, 20), "minecraft:ghast_tear",
                new TimingWindow(30, 40), BrewQiRule.NONE, 0.5, List.of(new PillGrowth(LEFT, 0.01, 0.1)), List.of(),
                "meridian:wood", 1, yields(), Set.of());
        assertTrue(other.alternative());
        assertEquals("meridian_brewing:tiebi", other.growthSourceId());
    }

    @Test
    public void fatigueReliefHalvesOverOneHalfLife() {
        var effect = new PillEffect.FatigueRecovery(PillEffect.FatigueTarget.MUSCLES, 60, 90);
        double left = 8;
        for (int second = 0; second < 60; second++) {
            left -= effect.relief(left, 1);
        }
        assertEquals(4, left, 1e-9);
    }

    private static PillRecipe withEffects(String id, List<PillEffect> effects, int toxinLevels) {
        return new PillRecipe(id, id, FireKind.SUN_FIRE, stages(), List.of("minecraft:nether_wart"),
                "minecraft:sugar", new TimingWindow(10, 20), "minecraft:ghast_tear", new TimingWindow(30, 40),
                BrewQiRule.NONE, 0.5, List.of(), effects, "meridian:water", toxinLevels, yields(), Set.of());
    }

    @Test
    public void oldSaveWithoutPillBookKnowsNothing() {
        assertTrue(PillKnowledge.read(BodySnapshot.getDefaultInstance()).isEmpty());
    }

    @Test
    public void pillBookRoundTripsSortedAndKeepsRemovedRecipes() {
        var activity = BodyActivity.newBuilder();
        PillKnowledge.write(activity, Set.of("zhuangjin", "gushen", "removed_by_datapack"));
        Any stored = activity.getProgressMap().get(PillKnowledge.PROGRESS_KEY);
        BodySnapshot body = BodySnapshot.newBuilder().putAddonProgress(PillKnowledge.PROGRESS_KEY, stored).build();
        assertEquals(List.of("gushen", "removed_by_datapack", "zhuangjin"),
                List.copyOf(PillKnowledge.read(body)));
    }

    @Test
    public void corruptPillBookIsAnError() {
        var duplicate = PillRecipeBook.newBuilder().setSchemaVersion(1).addRecipeIds("a").addRecipeIds("a").build();
        var wrongVersion = PillRecipeBook.newBuilder().setSchemaVersion(2).build();
        for (var book : List.of(duplicate, wrongVersion)) {
            BodySnapshot body = BodySnapshot.newBuilder()
                    .putAddonProgress(PillKnowledge.PROGRESS_KEY, Any.pack(book)).build();
            assertThrows(IllegalArgumentException.class, () -> PillKnowledge.read(body));
        }
    }

    @Test
    public void doseStopsAtRecipeCapAndScalesByToxin() {
        PillRecipe recipe = recipe(List.of(new PillGrowth(LEFT, 0.04, 0.1)), new TimingWindow(10, 20));
        var port = new FakePort();
        BodySnapshot body = BodySnapshot.getDefaultInstance();
        var activity = BodyActivity.newBuilder();
        assertEquals(0.04, PillDose.take(recipe, body, activity, port, 1).get(0).granted(), 1e-9);
        assertEquals(0.04, PillDose.take(recipe, body, activity, port, 1).get(0).granted(), 1e-9);
        assertEquals(0.02, PillDose.take(recipe, body, activity, port, 1).get(0).granted(), 1e-9);
        assertEquals(0, PillDose.take(recipe, body, activity, port, 1).get(0).granted(), 1e-9);
        var halved = new FakePort();
        assertEquals(0.02, PillDose.take(recipe, body, activity, halved, 0.5).get(0).granted(), 1e-9);
    }

    @Test
    public void secondGrantSeesTheBodyReturnedByTheFirst() {
        PillRecipe recipe = recipe(List.of(new PillGrowth(LEFT, 0.01, 0.1), new PillGrowth(RIGHT, 0.01, 0.1)),
                new TimingWindow(10, 20));
        var port = new FakePort();
        PillDose.take(recipe, BodySnapshot.getDefaultInstance(), BodyActivity.newBuilder(), port, 1);
        assertEquals(2, port.seenBodies.size());
        assertSame(port.returnedBodies.get(0), port.seenBodies.get(1));
    }

    private static PillRecipe recipe(List<PillGrowth> growth, TimingWindow accessory) {
        return new PillRecipe("zhuangjin", "zhuangjin", FireKind.SUN_FIRE, stages(), List.of("minecraft:nether_wart"),
                "minecraft:sugar_cane", accessory, "minecraft:ghast_tear", new TimingWindow(35, 45),
                BrewQiRule.NONE, 0.5, growth, List.of(), "meridian:wood", 1, yields(), Set.of());
    }

    private static Map<PillStage, PillStageRule> stages() {
        var stages = new EnumMap<PillStage, PillStageRule>(PillStage.class);
        stages.put(PillStage.GENTLE_FIRE, new PillStageRule(new HeatBand(60, 75), 40));
        stages.put(PillStage.STRONG_FIRE, new PillStageRule(new HeatBand(85, 95), 60));
        stages.put(PillStage.TEMPERING, new PillStageRule(new HeatBand(70, 80), 120));
        return stages;
    }

    private static Map<BrewQuality, Integer> yields() {
        var yields = new EnumMap<BrewQuality, Integer>(BrewQuality.class);
        yields.put(BrewQuality.POOR, 1);
        yields.put(BrewQuality.COMMON, 2);
        yields.put(BrewQuality.FINE, 3);
        yields.put(BrewQuality.SUPERIOR, 4);
        return yields;
    }

    /** 假成长账：按对象 × 来源记累计量，每次给完返回一具新身体，好查下一项是不是基于它算的。 */
    private static final class FakePort implements PillGrowthPort {
        private final Map<String, Double> ledger = new HashMap<>();
        private final List<BodySnapshot> seenBodies = new ArrayList<>();
        private final List<BodySnapshot> returnedBodies = new ArrayList<>();

        @Override
        public double granted(BodySnapshot body, PillGrowth.Target target, String sourceId) {
            return ledger.getOrDefault(target + "|" + sourceId, 0.0);
        }

        @Override
        public Grant grant(BodySnapshot body, BodyActivity.Builder activity, PillGrowth.Target target,
                           String sourceId, double amount) {
            seenBodies.add(body);
            ledger.merge(target + "|" + sourceId, amount, Double::sum);
            BodySnapshot next = body.toBuilder().setSchemaVersion(body.getSchemaVersion() + 1).build();
            returnedBodies.add(next);
            return new Grant(amount, next);
        }
    }
}
