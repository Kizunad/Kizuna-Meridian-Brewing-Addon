package dev.kizuna.meridian.brewing.fabric.alchemy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import dev.kizuna.meridian.brewing.server.alchemy.PillDose;
import dev.kizuna.meridian.brewing.server.alchemy.PillGrowth;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.GrowthSource;
import dev.kizuna.meridian.human.server.HumanGrowth;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodyStructure;
import dev.kizuna.meridian.protocol.pb.BodyMessages.OrganDefinition;
import dev.kizuna.meridian.protocol.pb.BodyMessages.PartDefinition;
import dev.kizuna.meridian.protocol.pb.BodyMessages.TimeCursor;
import dev.kizuna.meridian.protocol.pb.BodyMessages.TissueDefinition;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import com.google.gson.JsonParser;
import org.junit.Test;

/** 服丹的成长真的记进 Human 的账：来源记丹，同一颗里几项不互相覆盖，丹方上限按账判。 */
public final class HumanPillGrowthTest {
    private static BodySnapshot body() {
        var structure = BodyStructure.newBuilder()
                .addParts(PartDefinition.newBuilder().setId("chest").setMaxHp(20))
                .addParts(PartDefinition.newBuilder().setId("abdomen").setMaxHp(20))
                .addParts(PartDefinition.newBuilder().setId("pelvis").setMaxHp(20))
                .addTissues(TissueDefinition.newBuilder().setId("left_biceps_brachii").setPartId("chest"))
                .addOrgans(OrganDefinition.newBuilder().setId("heart").setPartId("chest"));
        return BodySnapshot.newBuilder().setSchemaVersion(3).setStructure(structure)
                .setSettledAt(TimeCursor.newBuilder().setDomain("meridian:test").setElapsedMillis(1000)).build();
    }

    private static dev.kizuna.meridian.brewing.server.alchemy.PillRecipe recipe(String id) throws Exception {
        try (var reader = new InputStreamReader(HumanPillGrowthTest.class.getResourceAsStream(
                "/data/meridian_brewing/pill_recipe/" + id + ".json"), StandardCharsets.UTF_8)) {
            return PillRecipeJson.parse(id, JsonParser.parseReader(reader).getAsJsonObject());
        }
    }

    @Test
    public void grantLandsInHumanLedgerAsPill() {
        var target = new PillGrowth.Organ("heart", PillGrowth.OrganStat.RECOVERY);
        var activity = BodyActivity.newBuilder();
        var grant = HumanPillGrowth.INSTANCE.grant(body(), activity, target, "meridian_brewing:yangxin", 0.02);
        assertEquals(0.02, grant.granted(), 1e-9);
        assertTrue(activity.getProgressMap().containsKey(HumanGrowth.KEY));
        var ledger = HumanGrowth.read(grant.body());
        assertEquals(GrowthSource.GROWTH_SOURCE_PILL, ledger.getEntries(0).getSource());
        assertEquals(0.02, HumanPillGrowth.INSTANCE.granted(grant.body(), target, "meridian_brewing:yangxin"), 1e-9);
        assertEquals(0, HumanPillGrowth.INSTANCE.granted(grant.body(), target, "meridian_brewing:other"), 1e-9);
    }

    @Test
    public void oneDoseOfSeveralTargetsKeepsEveryEntry() throws Exception {
        var activity = BodyActivity.newBuilder();
        var given = PillDose.take(recipe("peiyuan"), body(), activity, HumanPillGrowth.INSTANCE, 1);
        assertEquals(3, given.size());
        var body = body().toBuilder().putAllAddonProgress(activity.getProgressMap()).build();
        var ledger = HumanGrowth.read(body);
        assertEquals(3, ledger.getEntriesCount());
        for (var item : given) {
            assertEquals(item.requested(), item.granted(), 1e-9);
        }
    }

    @Test
    public void recipeCapStopsFurtherDoses() throws Exception {
        var recipe = recipe("yangxin");
        BodySnapshot body = body();
        double total = 0;
        for (int dose = 0; dose < 12; dose++) {
            var activity = BodyActivity.newBuilder();
            for (var item : PillDose.take(recipe, body, activity, HumanPillGrowth.INSTANCE, 1)) {
                total += item.granted();
            }
            body = body.toBuilder().putAllAddonProgress(activity.getProgressMap()).build();
        }
        assertEquals(recipe.growth().get(0).recipeCap(), total, 1e-9);
    }
}
