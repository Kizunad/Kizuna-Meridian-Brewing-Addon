package dev.kizuna.meridian.brewing.server.alchemy;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;

/**
 * 服一颗丹得的一项药效，不是永久成长：当场见效的，或者管一段时间的。种类和数值全部来自丹方数据的 {@code effects}。
 *
 * <p>丹毒在身再服时打折：管一段时间的折时长，当场的折量；{@link CureAndWard} 的「解」和 {@link ClearPillToxin} 不折。</p>
 */
public sealed interface PillEffect {
    /** 要挂一段时间的药性；当场见效就完的没有。 */
    Optional<PillBoon> boon();

    /** 药性管多少秒；当场见效就完的是 0。 */
    double seconds();

    /** 水下氧气加成：平均每 {@code bonus + 1} 次才掉一次氧气。 */
    record OxygenBonus(double bonus, double seconds) implements PillEffect {
        public OxygenBonus {
            positive(bonus, "bonus");
            positive(seconds, "seconds");
        }

        @Override
        public Optional<PillBoon> boon() {
            return Optional.of(PillBoon.BREATH);
        }
    }

    /** 移除这几种状态效果，之后一段时间里也加不上来。 */
    record CureAndWard(List<String> effects, double seconds) implements PillEffect {
        public CureAndWard {
            effects = distinct(effects, "effects");
            positive(seconds, "seconds");
        }

        @Override
        public Optional<PillBoon> boon() {
            return Optional.of(PillBoon.WARD);
        }
    }

    /** 当场加饱食度和饱和度。 */
    record Food(int food, double saturation) implements PillEffect {
        public Food {
            if (food < 1 || !Double.isFinite(saturation) || saturation < 0) {
                throw new IllegalArgumentException("丹方药效的饱食度至少一点、饱和度不能为负");
            }
        }

        @Override
        public Optional<PillBoon> boon() {
            return Optional.empty();
        }

        @Override
        public double seconds() {
            return 0;
        }
    }

    /** 走跑跳打的饥饿消耗乘这个数；自然回血要付的饥饿不减。 */
    record HungerRate(double multiplier, double seconds) implements PillEffect {
        public HungerRate {
            if (!(multiplier >= 0 && multiplier < 1)) {
                throw new IllegalArgumentException("丹方药效的饥饿倍数要在 0 到 1 之间：" + multiplier);
            }
            positive(seconds, "seconds");
        }

        @Override
        public Optional<PillBoon> boon() {
            return Optional.of(PillBoon.FASTING);
        }
    }

    /** 每个部位的自然回血乘这个数；归零和接骨中的部位照样不回。 */
    record NaturalHealing(double multiplier, double seconds) implements PillEffect {
        public NaturalHealing {
            if (!Double.isFinite(multiplier) || multiplier <= 1) {
                throw new IllegalArgumentException("丹方药效的回血倍数要大于 1：" + multiplier);
            }
            positive(seconds, "seconds");
        }

        @Override
        public Optional<PillBoon> boon() {
            return Optional.of(PillBoon.STAUNCH);
        }
    }

    /** 疲劳额外按这个半衰期往下掉，被动作占用时也掉。 */
    record FatigueRecovery(FatigueTarget target, double halfLifeSeconds, double seconds) implements PillEffect {
        public FatigueRecovery {
            if (target == null) {
                throw new IllegalArgumentException("丹方药效缺疲劳对象");
            }
            positive(halfLifeSeconds, "half_life_seconds");
            positive(seconds, "seconds");
        }

        @Override
        public Optional<PillBoon> boon() {
            return Optional.of(target == FatigueTarget.MUSCLES ? PillBoon.VIGOR : PillBoon.LUCIDITY);
        }

        /** 身上还有 {@code fatigue} 时，{@code elapsed} 秒里额外退掉多少。 */
        public double relief(double fatigue, double elapsed) {
            return fatigue * (1 - Math.pow(0.5, elapsed / halfLifeSeconds));
        }
    }

    enum FatigueTarget { MUSCLES, BRAIN_AND_ATTENTION }

    /** 这几类组织在这段时间里匀着各回自身上限的一份；归零的、所在部位归零的不回。 */
    record TissueHealing(List<String> tissueKinds, double maxHpRatio, double seconds) implements PillEffect {
        public TissueHealing {
            tissueKinds = distinct(tissueKinds, "tissue_kinds");
            if (!(maxHpRatio > 0 && maxHpRatio <= 1)) {
                throw new IllegalArgumentException("丹方药效的组织回复比例要在 0 到 1 之间：" + maxHpRatio);
            }
            positive(seconds, "seconds");
        }

        @Override
        public Optional<PillBoon> boon() {
            return Optional.of(PillBoon.MENDING);
        }
    }

    /** 这段时间里匀着往打通的经脉里补真元；{@code meridian:none} 是无属性，哪条脉都收。 */
    record QiRestore(String attribute, double amount, double seconds) implements PillEffect {
        public QiRestore {
            if (attribute == null || attribute.isBlank()) {
                throw new IllegalArgumentException("丹方药效缺真元属性");
            }
            positive(amount, "amount");
            positive(seconds, "seconds");
        }

        @Override
        public Optional<PillBoon> boon() {
            return Optional.of(PillBoon.QI_RETURN);
        }
    }

    /** 五行丹毒各降几级，剩余时间不变；之后一段时间里不能再服。 */
    record ClearPillToxin(int levels, double cooldownSeconds) implements PillEffect {
        public ClearPillToxin {
            if (levels < 1) {
                throw new IllegalArgumentException("丹方药效至少降一级丹毒：" + levels);
            }
            positive(cooldownSeconds, "cooldown_seconds");
        }

        @Override
        public Optional<PillBoon> boon() {
            return Optional.of(PillBoon.CLARITY);
        }

        @Override
        public double seconds() {
            return cooldownSeconds;
        }
    }

    private static void positive(double value, String label) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException("丹方药效的 " + label + " 必须是正数：" + value);
        }
    }

    private static List<String> distinct(List<String> values, String label) {
        List<String> copied = List.copyOf(values);
        if (copied.isEmpty() || new HashSet<>(copied).size() != copied.size()) {
            throw new IllegalArgumentException("丹方药效的 " + label + " 要至少一个、不重复");
        }
        return copied;
    }
}
