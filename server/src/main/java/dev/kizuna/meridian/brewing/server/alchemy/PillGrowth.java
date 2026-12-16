package dev.kizuna.meridian.brewing.server.alchemy;

import java.util.regex.Pattern;

/**
 * 服一颗丹给的一项永久成长：对象、每颗给多少、这张丹方最多累计给多少。
 * 对象和量纲照 Human 的成长账：肌肉、器官按比例（0.01 = +1%），部位血量和硬度按点数。
 * 成长本身记在 Human 的账里，本仓不另存；「这张丹方最多给多少」靠按丹方查账来判。
 */
public record PillGrowth(Target target, double amount, double recipeCap) {
    private static final Pattern BODY_ID = Pattern.compile("[a-z][a-z0-9_]*");

    public PillGrowth {
        if (target == null) {
            throw new IllegalArgumentException("丹方成长缺对象");
        }
        if (!Double.isFinite(amount) || amount <= 0) {
            throw new IllegalArgumentException("丹方成长每颗的量必须是正数：" + amount);
        }
        if (!Double.isFinite(recipeCap) || recipeCap < amount) {
            throw new IllegalArgumentException("丹方成长上限不能小于每颗的量：" + recipeCap);
        }
    }

    /** 肌肉的哪一项。 */
    public enum MuscleStat { STRENGTH, BURST, ENDURANCE }

    /** 器官的哪一项。 */
    public enum OrganStat { INTAKE, RECOVERY, THROUGHPUT, DETOX, DIGESTION, CAPACITY }

    /** 成长对象，和 Human 成长账的 GrowthTarget 一一对应。 */
    public sealed interface Target permits Muscle, Organ, PartHp, PartHardness {
    }

    public record Muscle(String tissueId, MuscleStat stat) implements Target {
        public Muscle {
            requireId(tissueId, "肌肉");
            if (stat == null) {
                throw new IllegalArgumentException("肌肉成长缺项目");
            }
        }
    }

    public record Organ(String organId, OrganStat stat) implements Target {
        public Organ {
            requireId(organId, "器官");
            if (stat == null) {
                throw new IllegalArgumentException("器官成长缺项目");
            }
        }
    }

    public record PartHp(String partId) implements Target {
        public PartHp {
            requireId(partId, "部位");
        }
    }

    public record PartHardness(String partId) implements Target {
        public PartHardness {
            requireId(partId, "部位");
        }
    }

    private static void requireId(String id, String label) {
        if (id == null || !BODY_ID.matcher(id).matches()) {
            throw new IllegalArgumentException(label + " ID 不合法：" + id);
        }
    }
}
