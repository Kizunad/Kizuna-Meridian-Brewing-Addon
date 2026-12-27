package dev.kizuna.meridian.brewing.server.alchemy;

import static org.junit.Assert.assertEquals;

import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import dev.kizuna.meridian.protocol.pb.BodyMessages.PartState;
import dev.kizuna.meridian.protocol.pb.BodyMessages.TissueDefinition;
import dev.kizuna.meridian.protocol.pb.BodyMessages.TissueState;
import java.util.List;
import org.junit.Test;

/** 药性每一步的量：只动该动的组织，归零的不救。 */
public final class PillBoonDosesTest {
    @Test
    public void tissueHealingSkipsDeadFullAndOtherKinds() {
        var body = BodySnapshot.newBuilder()
                .addPartStates(PartState.newBuilder().setId("arm").setHp(5))
                .addPartStates(PartState.newBuilder().setId("leg").setHp(0));
        tissue(body, "hurt", "human:muscle", "arm", 4);
        tissue(body, "dead", "human:muscle", "arm", 0);
        tissue(body, "full", "human:skin", "arm", 10);
        tissue(body, "bone", "human:bone", "arm", 4);
        tissue(body, "lost_limb", "human:muscle", "leg", 4);
        var effect = new PillEffect.TissueHealing(List.of("human:muscle", "human:skin"), 0.1, 60);
        var healing = PillBoonDoses.tissues(body.build(), effect, 1);
        assertEquals(1, healing.getDosesCount());
        assertEquals("hurt", healing.getDoses(0).getTarget().getTissueId());
        assertEquals(10 * 0.1 / 60, healing.getDoses(0).getHp(), 1e-12);
    }

    @Test
    public void muscleReliefLeavesAttentionAlone() {
        var body = BodySnapshot.newBuilder();
        tissue(body, "biceps", "human:muscle", "arm", 10);
        tissue(body, "attention_network", "human:attention", "head", 10);
        var muscles = new PillEffect.FatigueRecovery(PillEffect.FatigueTarget.MUSCLES, 60, 90);
        var mind = new PillEffect.FatigueRecovery(PillEffect.FatigueTarget.BRAIN_AND_ATTENTION, 60, 90);
        assertEquals(List.of("biceps"), PillBoonDoses.fatigue(body.build(), muscles, 1).stream()
                .map(dose -> dose.getTissueId()).toList());
        assertEquals(List.of("attention_network"), PillBoonDoses.fatigue(body.build(), mind, 1).stream()
                .map(dose -> dose.getTissueId()).toList());
    }

    private static void tissue(BodySnapshot.Builder body, String id, String kind, String part, double hp) {
        body.getStructureBuilder().addTissues(TissueDefinition.newBuilder().setId(id).setKind(kind).setPartId(part)
                .setMaxHp(10));
        body.addTissueStates(TissueState.newBuilder().setId(id).setHp(hp).setFatigue(6));
    }
}
