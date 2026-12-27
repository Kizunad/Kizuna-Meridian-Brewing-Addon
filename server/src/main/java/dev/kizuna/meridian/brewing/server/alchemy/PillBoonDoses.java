package dev.kizuna.meridian.brewing.server.alchemy;

import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import dev.kizuna.meridian.protocol.pb.BodyMessages.HealthTarget;
import dev.kizuna.meridian.protocol.pb.HealthMessages.FatigueRelief;
import dev.kizuna.meridian.protocol.pb.HealthMessages.HealBody;
import dev.kizuna.meridian.protocol.pb.HealthMessages.Healing;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 丹药的药性每一步给身体多少：都按身体自己的上限和疲劳算，练得壮的退得多、回得多。只做计算，提交归宿主。 */
public final class PillBoonDoses {
    /** 一条恢复疲劳的命令最多带几个目标。 */
    public static final int MAX_FATIGUE_DOSES = 32;
    private static final int MAX_HEAL_DOSES = 256;
    private static final double NEGLIGIBLE = 1e-9;
    private static final String SOURCE = "meridian_brewing:effects";
    private static final String MUSCLE_KIND = "human:muscle";
    private static final String BRAIN = "brain";
    private static final String ATTENTION = "attention_network";

    private PillBoonDoses() {
        // 只有静态计算。
    }

    /** {@code elapsed} 秒里额外退的疲劳，按此刻的疲劳成比例；不看动作占不占用。 */
    public static List<FatigueRelief> fatigue(BodySnapshot body, PillEffect.FatigueRecovery effect, double elapsed) {
        Set<String> tissues = new HashSet<>();
        Set<String> organs = new HashSet<>();
        if (effect.target() == PillEffect.FatigueTarget.MUSCLES) {
            body.getStructure().getTissuesList().stream().filter(tissue -> tissue.getKind().equals(MUSCLE_KIND))
                    .forEach(tissue -> tissues.add(tissue.getId()));
        } else {
            tissues.add(ATTENTION);
            body.getStructure().getOrgansList().stream()
                    .filter(organ -> organ.getId().equals(BRAIN) && organ.hasEndurance())
                    .forEach(organ -> organs.add(organ.getId()));
        }
        var doses = new ArrayList<FatigueRelief>();
        body.getTissueStatesList().stream()
                .filter(state -> tissues.contains(state.getId()) && state.getFatigue() > NEGLIGIBLE)
                .forEach(state -> doses.add(FatigueRelief.newBuilder().setTissueId(state.getId())
                        .setAmount(effect.relief(state.getFatigue(), elapsed)).build()));
        body.getOrganStatesList().stream()
                .filter(state -> organs.contains(state.getId()) && state.getFatigueJoules() > NEGLIGIBLE)
                .forEach(state -> doses.add(FatigueRelief.newBuilder().setOrganId(state.getId())
                        .setAmount(effect.relief(state.getFatigueJoules(), elapsed)).build()));
        return List.copyOf(doses);
    }

    /** {@code elapsed} 秒里各组织回多少；归零的、所在部位归零的、已经满的不在里面。 */
    public static HealBody tissues(BodySnapshot body, PillEffect.TissueHealing effect, double elapsed) {
        Set<String> alive = new HashSet<>();
        body.getPartStatesList().stream().filter(part -> part.getHp() > 0).forEach(part -> alive.add(part.getId()));
        var healing = HealBody.newBuilder().setSourceId(SOURCE);
        for (var state : body.getTissueStatesList()) {
            if (healing.getDosesCount() == MAX_HEAL_DOSES) {
                break;
            }
            var definition = body.getStructure().getTissuesList().stream()
                    .filter(tissue -> tissue.getId().equals(state.getId())).findFirst().orElseThrow();
            if (!effect.tissueKinds().contains(definition.getKind()) || !alive.contains(definition.getPartId())
                    || state.getHp() <= 0 || state.getHp() >= definition.getMaxHp()) {
                continue;
            }
            healing.addDoses(Healing.newBuilder()
                    .setTarget(HealthTarget.newBuilder().setTissueId(state.getId()))
                    .setHp(definition.getMaxHp() * effect.maxHpRatio() * elapsed / effect.seconds()));
        }
        return healing.build();
    }
}
