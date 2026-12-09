package dev.kizuna.meridian.brewing.server;

import java.nio.file.Path;
import java.util.Properties;
import java.util.function.BiConsumer;

/**
 * 熬药耗真元的配置：开关、每锅基数（元/锅）和容许欠付的秒数，数值都是占位。
 *
 * <p>三级自动炉另算（暂定）：一锅 {@code furnaceCost} 元，起熬前先蓄元，每秒取所在区域剩余吸收速率的
 * {@code furnaceDrawShare}，蓄满才起熬，熬制那 30 秒从蓄下的里付。所以平地慢、真元浓的地方按速率成比例快；
 * 照当前速率蓄满还要超过 {@code furnacePatienceSeconds} 秒就算这片地方太稀薄，炉窗给提示（照样接着蓄）。</p>
 */
public record BrewQiSettings(boolean enabled, double costPerBrew, double graceSeconds, double furnaceCost,
                             double furnaceDrawShare, double furnacePatienceSeconds) {
    static final String ENABLED = "qi.enabled";
    static final String COST_PER_BREW = "qi.cost_per_brew";
    static final String GRACE_SECONDS = "qi.grace_seconds";
    static final String FURNACE_COST = "qi.furnace_cost";
    static final String FURNACE_DRAW_SHARE = "qi.furnace_draw_share";
    static final String FURNACE_PATIENCE_SECONDS = "qi.furnace_patience_seconds";

    public BrewQiSettings {
        // 基数和宽限都是有限非负数；基数为零等于这锅不耗元，宽限为零等于一付不满就断锅。
        if (!Double.isFinite(costPerBrew) || costPerBrew < 0) {
            throw new IllegalArgumentException("炼药配置数值无效：" + COST_PER_BREW);
        }
        if (!Double.isFinite(graceSeconds) || graceSeconds < 0) {
            throw new IllegalArgumentException("炼药配置数值无效：" + GRACE_SECONDS);
        }
        if (!Double.isFinite(furnaceCost) || furnaceCost < 0) {
            throw new IllegalArgumentException("炼药配置数值无效：" + FURNACE_COST);
        }
        // 取用比例在 (0, 1]：零等于自动炉永远蓄不满，超过 1 等于取得比区域给得还多。
        if (!(furnaceDrawShare > 0) || furnaceDrawShare > 1) {
            throw new IllegalArgumentException("炼药配置数值无效：" + FURNACE_DRAW_SHARE);
        }
        if (!(furnacePatienceSeconds > 0) || !Double.isFinite(furnacePatienceSeconds)) {
            throw new IllegalArgumentException("炼药配置数值无效：" + FURNACE_PATIENCE_SECONDS);
        }
    }

    public static BrewQiSettings load(Path path) {
        return BrewConfig.load(path, "耗元", BrewQiSettings::read);
    }

    public static BrewQiSettings read(Properties properties, BiConsumer<String, String> missing) {
        // 有键就按键读，非法值照常拒绝；缺键交给调用方提示，值取默认资源。
        String enabled = BrewConfig.value(properties, ENABLED, missing);
        boolean on;
        if (enabled.equals("true")) {
            on = true;
        } else if (enabled.equals("false")) {
            on = false;
        } else {
            throw new IllegalArgumentException(ENABLED + " 必须为 true 或 false");
        }
        double cost = Double.parseDouble(BrewConfig.value(properties, COST_PER_BREW, missing));
        double grace = Double.parseDouble(BrewConfig.value(properties, GRACE_SECONDS, missing));
        double furnace = Double.parseDouble(BrewConfig.value(properties, FURNACE_COST, missing));
        double share = Double.parseDouble(BrewConfig.value(properties, FURNACE_DRAW_SHARE, missing));
        double patience = Double.parseDouble(BrewConfig.value(properties, FURNACE_PATIENCE_SECONDS, missing));
        return new BrewQiSettings(on, cost, grace, furnace, share, patience);
    }

    public double brewCost(VesselKind vessel) {
        // 每锅基数乘釜的系数，三级自动炉用自己的一锅数；关掉耗元时这锅不要真元。
        if (!enabled) {
            return 0;
        }
        if (vessel == VesselKind.AUTOMATIC_FURNACE) {
            return furnaceCost;
        }
        return costPerBrew * vessel.qiCost();
    }

    /** 自动炉这一秒想向区域要多少：剩余吸收速率乘取用比例，不超过还差的。 */
    public double furnaceRequest(double spareAbsorptionPerSecond, double stillNeeded) {
        return Math.max(0, Math.min(stillNeeded, furnaceDrawShare * Math.max(0, spareAbsorptionPerSecond)));
    }

    /** 照这一秒取到的速度，还差的能不能在耐心秒数内蓄满；取到零就是蓄不满。 */
    public boolean furnaceCanGather(double stillNeeded, double drawnThisSecond) {
        if (stillNeeded <= 0) {
            return true;
        }
        return drawnThisSecond > 0 && stillNeeded / drawnThisSecond <= furnacePatienceSeconds;
    }
}
