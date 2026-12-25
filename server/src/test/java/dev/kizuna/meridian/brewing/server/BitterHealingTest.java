package dev.kizuna.meridian.brewing.server;

import static org.junit.Assert.assertEquals;

import dev.kizuna.meridian.protocol.pb.BodyMessages.BodySnapshot;
import dev.kizuna.meridian.protocol.pb.BodyMessages.BodyStructure;
import dev.kizuna.meridian.protocol.pb.BodyMessages.HealthTarget;
import dev.kizuna.meridian.protocol.pb.BodyMessages.PartDefinition;
import dev.kizuna.meridian.protocol.pb.BodyMessages.PartState;
import dev.kizuna.meridian.protocol.pb.BodyMessages.TissueDefinition;
import dev.kizuna.meridian.protocol.pb.BodyMessages.TissueState;
import dev.kizuna.meridian.protocol.pb.HealthMessages.Healing;
import java.util.List;
import java.util.Map;
import org.junit.Test;

/** 苦黄膏治疗命令里不许出现加不动血量的剂量：框架会按精度丢失拒绝整笔治疗。 */
public final class BitterHealingTest {
    private static final String ARM = "left_upper_arm";
    private static final double PART_MAX = 15;
    private static final double BONE_MAX = 0.3;
    private static final double MUSCLE_MAX = 5;

    @Test
    public void budgetResidueAfterBoneDoesNotReachMuscle() {
        // 预算 0.1 + 0.2 补满缺 0.3 的骨以后只剩一个浮点零头，不能再发给缺血的肌肉。
        var healing = BitterHealing.command(body(PART_MAX - 1, 0, MUSCLE_MAX - 1), Map.of(ARM, 0.1 + 0.2));
        assertEquals(List.of(HealthTarget.newBuilder().setPartId(ARM).build(), tissue("bone")),
                healing.getDosesList().stream().map(Healing::getTarget).toList());
    }

    @Test
    public void partShareTooSmallToMoveHpIsDropped() {
        // 分到的份额连部位血量的最低位都碰不到：部位和内部都不发剂量，命令为空，调用方就不提交。
        var healing = BitterHealing.command(body(PART_MAX - 1, 0.1, MUSCLE_MAX - 1), Map.of(ARM, 1e-18));
        assertEquals(0, healing.getDosesCount());
    }

    private static BodySnapshot body(double partHp, double boneHp, double muscleHp) {
        // 只摆一处上臂、一块骨、一块肌肉，治疗分配不读别的字段。
        return BodySnapshot.newBuilder()
                .setStructure(BodyStructure.newBuilder()
                        .addParts(PartDefinition.newBuilder().setId(ARM).setMaxHp(PART_MAX))
                        .addTissues(TissueDefinition.newBuilder().setId("bone").setPartId(ARM)
                                .setKind("human:bone").setMaxHp(BONE_MAX))
                        .addTissues(TissueDefinition.newBuilder().setId("muscle").setPartId(ARM)
                                .setKind("human:muscle").setMaxHp(MUSCLE_MAX)))
                .addPartStates(PartState.newBuilder().setId(ARM).setHp(partHp))
                .addTissueStates(TissueState.newBuilder().setId("bone").setHp(boneHp))
                .addTissueStates(TissueState.newBuilder().setId("muscle").setHp(muscleHp))
                .build();
    }

    private static HealthTarget tissue(String id) {
        return HealthTarget.newBuilder().setTissueId(id).build();
    }
}
