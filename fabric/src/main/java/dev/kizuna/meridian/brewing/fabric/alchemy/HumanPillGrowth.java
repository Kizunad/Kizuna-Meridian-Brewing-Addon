package dev.kizuna.meridian.brewing.fabric.alchemy;

import dev.kizuna.meridian.brewing.server.alchemy.PillGrowth;
import dev.kizuna.meridian.brewing.server.alchemy.PillGrowthPort;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.GrowthSource;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.GrowthTarget;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.MuscleGrowth;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.MuscleStat;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.OrganGrowth;
import dev.kizuna.meridian.human.protocol.pb.HumanGrowthMessages.OrganStat;
import dev.kizuna.meridian.human.server.HumanGrowth;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;

/**
 * 服丹的永久成长记进 Human 的成长账（来源记丹，来源 ID 记丹方），本仓不另存。
 * 成长账整份写进活动的 progress；部位血量的上限同步（{@link HumanGrowth#partLimits}）要等活动提交以后由服丹流程另交。
 */
public final class HumanPillGrowth implements PillGrowthPort {
    public static final HumanPillGrowth INSTANCE = new HumanPillGrowth();

    private HumanPillGrowth() {
    }

    @Override
    public double granted(BodySnapshot body, PillGrowth.Target target, String sourceId) {
        return HumanGrowth.fromSource(HumanGrowth.read(body), toHuman(target), sourceId);
    }

    @Override
    public Grant grant(BodySnapshot body, BodyActivity.Builder activity, PillGrowth.Target target, String sourceId,
                       double amount) {
        HumanGrowth.Grant grant = HumanGrowth.grant(body, toHuman(target), GrowthSource.GROWTH_SOURCE_PILL,
                sourceId, amount);
        var command = grant.command();
        activity.putProgress(command.getId(), command.getProgress());
        BodySnapshot after = body.toBuilder().putAddonProgress(command.getId(), command.getProgress()).build();
        return new Grant(grant.granted(), after);
    }

    static GrowthTarget toHuman(PillGrowth.Target target) {
        var builder = GrowthTarget.newBuilder();
        switch (target) {
            case PillGrowth.Muscle muscle -> builder.setMuscle(MuscleGrowth.newBuilder()
                    .setTissueId(muscle.tissueId()).setStat(switch (muscle.stat()) {
                        case STRENGTH -> MuscleStat.MUSCLE_STRENGTH;
                        case BURST -> MuscleStat.MUSCLE_BURST;
                        case ENDURANCE -> MuscleStat.MUSCLE_ENDURANCE;
                    }));
            case PillGrowth.Organ organ -> builder.setOrgan(OrganGrowth.newBuilder()
                    .setOrganId(organ.organId()).setStat(switch (organ.stat()) {
                        case INTAKE -> OrganStat.ORGAN_INTAKE;
                        case RECOVERY -> OrganStat.ORGAN_RECOVERY;
                        case THROUGHPUT -> OrganStat.ORGAN_THROUGHPUT;
                        case DETOX -> OrganStat.ORGAN_DETOX;
                        case DIGESTION -> OrganStat.ORGAN_DIGESTION;
                        case CAPACITY -> OrganStat.ORGAN_CAPACITY;
                    }));
            case PillGrowth.PartHp part -> builder.setPartHp(part.partId());
            case PillGrowth.PartHardness part -> builder.setPartHardness(part.partId());
        }
        return builder.build();
    }
}
