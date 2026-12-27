package dev.kizuna.meridian.brewing.server.alchemy;

import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewQiRule;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.FireKind;
import dev.kizuna.meridian.brewing.server.TimingWindow;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 一张丹方：火种、三段火、投料、真元、服后成长和药效、丹毒和各品质出几颗。全部来自数据文件，默认数值按用户 12-18 定的表。
 *
 * <p>辅药和引药的时窗按武火开始后的秒数算，都要落在武火那一段里。丹毒和五行丹露共用一条，
 * 写的是哪一行、服一颗加几级；只有清丹毒的丹可以写 0 级，就是不留丹毒。来路可以空着，空着就是游戏里拿不到这张丹方。</p>
 *
 * <p>{@code pill} 是炼出来的是哪种丹，寻常丹方就是自己。同一种丹的另一张丹方写原丹的编号，
 * 成长、药效和丹毒都照原丹，成长账也记在原丹名下，两张方子合起来仍是一份上限。</p>
 */
public record PillRecipe(String id, String pill, FireKind fire, Map<PillStage, PillStageRule> stages, List<String> primaries,
                         String accessory, TimingWindow accessoryWindow, String catalyst,
                         TimingWindow catalystWindow, BrewQiRule qi, double temperingQiPerSecond,
                         List<PillGrowth> growth, List<PillEffect> effects, String toxinElement, int toxinLevels,
                         Map<BrewQuality, Integer> yield, Set<PillSource> sources) {
    public static final int MAX_PRIMARIES = 3;
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_]*");

    public PillRecipe {
        if (id == null || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("丹方 ID 不合法：" + id);
        }
        if (pill == null || !ID.matcher(pill).matches()) {
            throw new IllegalArgumentException("丹方出的丹编号不合法：" + pill);
        }
        if (fire == null || stages == null || primaries == null || qi == null || growth == null || effects == null || yield == null || sources == null
                || accessoryWindow == null || catalystWindow == null) {
            throw new IllegalArgumentException("丹方字段不完整：" + id);
        }
        var copiedStages = new EnumMap<PillStage, PillStageRule>(PillStage.class);
        for (PillStage stage : PillStage.values()) {
            PillStageRule rule = stages.get(stage);
            if (rule == null) {
                throw new IllegalArgumentException("丹方缺一段火 " + stage.path() + "：" + id);
            }
            copiedStages.put(stage, rule);
        }
        stages = Map.copyOf(copiedStages);
        primaries = List.copyOf(primaries);
        if (primaries.isEmpty() || primaries.size() > MAX_PRIMARIES
                || new HashSet<>(primaries).size() != primaries.size()) {
            throw new IllegalArgumentException("丹方主药要一到三味、不重复：" + id);
        }
        primaries.forEach(item -> requireText(item, "主药", id));
        requireText(accessory, "辅药", id);
        requireText(catalyst, "引药", id);
        double strong = stages.get(PillStage.STRONG_FIRE).seconds();
        if (accessoryWindow.endSeconds() > strong || catalystWindow.endSeconds() > strong) {
            throw new IllegalArgumentException("辅药、引药的时窗要落在武火那一段里：" + id);
        }
        if (!Double.isFinite(temperingQiPerSecond) || temperingQiPerSecond < 0) {
            throw new IllegalArgumentException("温养耗元不能为负：" + id);
        }
        growth = List.copyOf(growth);
        effects = List.copyOf(effects);
        if (growth.isEmpty() && effects.isEmpty()) {
            throw new IllegalArgumentException("丹方至少给一项成长或药效：" + id);
        }
        // 同一种药性身上只能有一份，当场见效的同一类也只写一次。
        if (effects.stream().map(effect -> effect.boon().<Object>map(boon -> boon).orElse(effect.getClass()))
                .distinct().count() != effects.size()) {
            throw new IllegalArgumentException("丹方同一种药效只能写一次：" + id);
        }
        if (growth.stream().map(PillGrowth::target).distinct().count() != growth.size()) {
            throw new IllegalArgumentException("丹方同一个成长对象只能写一次：" + id);
        }
        boolean knownElement = Arrays.stream(BrewKind.elixirKinds())
                .anyMatch(kind -> kind.elixirElement().orElseThrow().equals(toxinElement));
        if (!knownElement) {
            throw new IllegalArgumentException("丹毒要写五行里的一行：" + toxinElement);
        }
        boolean clears = effects.stream().anyMatch(PillEffect.ClearPillToxin.class::isInstance);
        if (toxinLevels < (clears ? 0 : 1)) {
            throw new IllegalArgumentException("服一颗至少加一级丹毒，清丹毒的才可以不加：" + id);
        }
        var copiedYield = new EnumMap<BrewQuality, Integer>(BrewQuality.class);
        int previous = 0;
        for (BrewQuality quality : BrewQuality.values()) {
            Integer count = yield.get(quality);
            if (count == null || count < 1 || count < previous) {
                throw new IllegalArgumentException("各品质出丹数要齐全、至少一颗、品质越高不越少：" + id);
            }
            copiedYield.put(quality, count);
            previous = count;
        }
        yield = Map.copyOf(copiedYield);
        sources = Set.copyOf(sources);
    }

    /** 三段火加起来一炉要走多少秒。 */
    public double totalSeconds() {
        return stages.values().stream().mapToDouble(PillStageRule::seconds).sum();
    }

    /** 记进 Human 成长账的来源 ID：按丹记，不按丹方记。 */
    public String growthSourceId() {
        return "meridian_brewing:" + pill;
    }

    /** 是不是同一种丹的另一张丹方。 */
    public boolean alternative() {
        return !pill.equals(id);
    }

    /** 这张丹方里的某一类药效；没有就是空。 */
    public <T extends PillEffect> Optional<T> effect(Class<T> type) {
        return effects.stream().filter(type::isInstance).map(type::cast).findFirst();
    }

    private static void requireText(String value, String label, String id) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("丹方" + label + "不能为空：" + id);
        }
    }
}
