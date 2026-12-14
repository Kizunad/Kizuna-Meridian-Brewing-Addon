package dev.kizuna.meridian.brewing.server;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/** 六种首版巫药和五行丹露的稳定身份和可用方式。已学药方按序号存位图，新种类只能追加。 */
public enum BrewKind {
    DEPLETION("depletion", "枯竭药水", 0xA08A4A, FireKind.SOUL_FIRE,
            EnumSet.of(BrewUse.SPLASH, BrewUse.THROW, BrewUse.FAN, BrewUse.MIST)),
    BITTER_YELLOW("bitter_yellow", "苦黄膏", 0xC9A227, FireKind.SUN_FIRE,
            EnumSet.of(BrewUse.DRINK, BrewUse.SPLASH, BrewUse.ANOINT, BrewUse.THROW, BrewUse.FAN, BrewUse.MIST)),
    ARMOR_ROT("armor_rot", "蚀甲水", 0x5E9C7A, FireKind.SOUL_FIRE,
            EnumSet.of(BrewUse.SPLASH, BrewUse.THROW, BrewUse.FAN, BrewUse.MIST)),
    INSECT_LURE("insect_lure", "招虫水", 0xE0A030, FireKind.SUN_FIRE,
            EnumSet.of(BrewUse.SPLASH, BrewUse.THROW, BrewUse.FAN, BrewUse.MIST)),
    QI_GATHER("qi_gather", "聚气汤", 0x4FA3A0, FireKind.SUN_FIRE,
            EnumSet.of(BrewUse.DRINK)),
    CHARM("charm", "魅惑药水", 0xC77DBA, FireKind.SOUL_FIRE,
            EnumSet.of(BrewUse.SPLASH, BrewUse.THROW, BrewUse.FAN, BrewUse.MIST)),
    /** 火行丹露：喝下得一份火行真元，留一段丹毒。 */
    FIRE_ELIXIR("fire_elixir", "烈火丹露", 0xD9541E, FireKind.SUN_FIRE, "meridian:fire"),
    METAL_ELIXIR("metal_elixir", "白矾丹露", 0xD8D8E0, FireKind.SUN_FIRE, "meridian:metal"),
    WOOD_ELIXIR("wood_elixir", "青藤丹露", 0x5FA84A, FireKind.SUN_FIRE, "meridian:wood"),
    WATER_ELIXIR("water_elixir", "清泉丹露", 0x4A7FD9, FireKind.SOUL_FIRE, "meridian:water"),
    EARTH_ELIXIR("earth_elixir", "地脉丹露", 0xA07A48, FireKind.SUN_FIRE, "meridian:earth"),
    /** 轻身散：喝下得「轻功」状态一段时间，期间按键位可贴墙攀爬、蹬墙一跳。已学药方按序号存位图，所以追加在末尾。 */
    QINGGONG_POWDER("qinggong_powder", "轻身散", FireKind.SUN_FIRE);

    /** 药色不归本表的种类。 */
    private static final int NO_OWN_COLOR = -1;

    private final String path;
    private final String displayName;
    private final int colorRgb;
    private final FireKind fireKind;
    private final Set<BrewUse> uses;
    private final Optional<String> elixirElement;

    BrewKind(String path, String displayName, int colorRgb, FireKind fireKind, Set<BrewUse> uses) {
        // 身份、颜色和用法集中在枚举，药效表不重复推导注册 ID。
        this.path = path;
        this.displayName = displayName;
        this.colorRgb = colorRgb;
        this.fireKind = fireKind;
        this.uses = Set.copyOf(uses);
        this.elixirElement = Optional.empty();
    }

    BrewKind(String path, String displayName, FireKind fireKind) {
        // 轻身散只能喝，颜色归轻功附属的状态效果，这里不再另写一份。
        this.path = path;
        this.displayName = displayName;
        this.colorRgb = NO_OWN_COLOR;
        this.fireKind = fireKind;
        this.uses = Set.of(BrewUse.DRINK);
        this.elixirElement = Optional.empty();
    }

    BrewKind(String path, String displayName, int colorRgb, FireKind fireKind, String elixirElement) {
        // 丹露只能喝：不泼、不抹、不给功法用，也就不留残药；给的是哪一行的真元写在这里。
        this.path = path;
        this.displayName = displayName;
        this.colorRgb = colorRgb;
        this.fireKind = fireKind;
        this.uses = Set.of(BrewUse.DRINK);
        this.elixirElement = Optional.of(elixirElement);
    }

    public String path() {
        // 路径是稳定的注册表尾段，也用于品质组件和残药键。
        return path;
    }

    public String displayName() {
        // 服务端规则和客户端语言键共用设计稿中的中文名。
        return displayName;
    }

    public int colorRgb() {
        // 颜色只作为药水颜色的默认值，不承担品质信息。
        if (colorRgb == NO_OWN_COLOR) {
            throw new IllegalStateException(path + " 的颜色归它给的状态效果");
        }
        return colorRgb;
    }

    public FireKind fireKind() {
        // 药方的阴阳火要求由内容身份直接决定。
        return fireKind;
    }

    public Set<BrewUse> uses() {
        // 返回不可变集合，避免调用方改变药方能力。
        return uses;
    }

    public static BrewKind[] elixirKinds() {
        // 注册、配置和验证共用同一份丹露目录。
        return Arrays.stream(values()).filter(BrewKind::elixir).toArray(BrewKind[]::new);
    }

    public String elementPath() {
        // 属性的路径也用于丹毒配置和效果身份。
        String element = elixirElement.orElseThrow();
        return element.substring(element.indexOf(':') + 1);
    }

    public Optional<String> elixirElement() {
        // 丹露给的那一行真元的属性 ID；六种巫药是空。
        return elixirElement;
    }

    public boolean qinggong() {
        // 轻身散的效果是轻功附属的状态，不是本仓注册的药效，没有身体剂量要撤。
        return this == QINGGONG_POWDER;
    }

    public boolean elixir() {
        // 是不是五行丹露。
        return elixirElement.isPresent();
    }

    public boolean supports(BrewUse use) {
        // 方式门禁集中在内容层，功法库只提交枚举方式。
        return uses.contains(use);
    }
}
