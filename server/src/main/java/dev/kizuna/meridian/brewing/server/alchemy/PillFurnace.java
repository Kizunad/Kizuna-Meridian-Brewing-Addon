package dev.kizuna.meridian.brewing.server.alchemy;

import dev.kizuna.meridian.brewing.server.BrewActionResult;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.BrewText;
import dev.kizuna.meridian.brewing.server.IngredientBatch;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 一座丹炉里的一炉丹，纯规则，不碰方块和实体。
 *
 * <p>工序：开盖投主药 → 起火走文火 → 武火（按时窗投辅药、引药）→ 封炉温养（每秒耗真元）→ 开炉取丹。
 * 温度由调用方按火档给出目标值，这里只按炉体惯性逼近。温养没走完就开炉、或总分不到药渣线，出丹渣，不炸炉。</p>
 */
public final class PillFurnace {
    /** 炉温每秒向目标温度逼近的比例。 */
    public static final double CONVERGENCE_PER_SECOND = 0.15;
    /** 高出火候带上沿这么多度算焦炉，持续 {@link #SCORCH_INTERVAL_SECONDS} 秒记一次。 */
    public static final double SCORCH_MARGIN = 8.0;
    public static final double SCORCH_INTERVAL_SECONDS = 3.0;

    public enum State {
        /** 炉盖开着，还没投齐主药。 */
        OPEN,
        GENTLE_FIRE,
        STRONG_FIRE,
        /** 武火走完，等人封炉。 */
        AWAITING_SEAL,
        TEMPERING,
        /** 温养走完，等人开炉。 */
        READY
    }

    /** 开炉的结果：丹渣时 quality 为空、count 为 0。 */
    public record Outcome(Optional<BrewQuality> quality, int count, PillScoring.Score score, BrewText message) {
        public boolean dross() {
            return quality.isEmpty();
        }
    }

    public record Snapshot(String recipeId, State state, List<IngredientBatch> primaries, IngredientBatch accessory,
                           Double accessorySeconds, IngredientBatch catalyst, Double catalystSeconds,
                           double temperature, double stageSeconds, double fireInBandSeconds,
                           double temperingInBandSeconds, double qiPaidSeconds, double overheatSeconds,
                           int scorchCount) {
        public Snapshot {
            primaries = List.copyOf(primaries);
        }
    }

    private final PillRecipe recipe;
    private State state = State.OPEN;
    private final List<IngredientBatch> primaries = new ArrayList<>();
    private IngredientBatch accessory;
    private Double accessorySeconds;
    private IngredientBatch catalyst;
    private Double catalystSeconds;
    private double temperature;
    private double stageSeconds;
    private double fireInBandSeconds;
    private double temperingInBandSeconds;
    private double qiPaidSeconds;
    private double overheatSeconds;
    private int scorchCount;

    public PillFurnace(PillRecipe recipe) {
        if (recipe == null) {
            throw new IllegalArgumentException("丹炉缺丹方");
        }
        this.recipe = recipe;
    }

    public PillRecipe recipe() {
        return recipe;
    }

    public State state() {
        return state;
    }

    public double temperature() {
        return temperature;
    }

    /** 当前这一段已走的秒数。 */
    public double stageSeconds() {
        return stageSeconds;
    }

    /** 当前这一段还剩几秒；不在火段里时为 0。 */
    public double remainingSeconds() {
        return currentStage().map(stage -> Math.max(0, recipe.stages().get(stage).seconds() - stageSeconds))
                .orElse(0.0);
    }

    public Optional<PillStage> currentStage() {
        return switch (state) {
            case GENTLE_FIRE -> Optional.of(PillStage.GENTLE_FIRE);
            case STRONG_FIRE -> Optional.of(PillStage.STRONG_FIRE);
            case TEMPERING -> Optional.of(PillStage.TEMPERING);
            default -> Optional.empty();
        };
    }

    public List<IngredientBatch> primaries() {
        return List.copyOf(primaries);
    }

    public int scorchCount() {
        return scorchCount;
    }

    /** 投一味药：开盖时只收丹方里的主药；武火段只收辅药、引药，各一次。 */
    public BrewActionResult feed(IngredientBatch batch) {
        if (batch == null) {
            throw new IllegalArgumentException("投药为空");
        }
        String item = batch.itemId();
        if (state == State.OPEN) {
            if (!recipe.primaries().contains(item)) {
                return BrewActionResult.returned(message("feed.not_primary"), batch);
            }
            if (primaries.stream().anyMatch(fed -> fed.itemId().equals(item))) {
                return BrewActionResult.returned(message("feed.already"), batch);
            }
            primaries.add(batch);
            return BrewActionResult.accepted(message("feed.primary"));
        }
        if (state == State.STRONG_FIRE) {
            if (item.equals(recipe.accessory()) && accessory == null) {
                accessory = batch;
                accessorySeconds = stageSeconds;
                return BrewActionResult.accepted(message("feed.accessory"));
            }
            if (item.equals(recipe.catalyst()) && catalyst == null) {
                catalyst = batch;
                catalystSeconds = stageSeconds;
                return BrewActionResult.accepted(message("feed.catalyst"));
            }
            return BrewActionResult.returned(message("feed.not_now"), batch);
        }
        return BrewActionResult.returned(message("feed.closed"), batch);
    }

    /** 主药投齐后起火，进文火。 */
    public BrewActionResult ignite() {
        if (state != State.OPEN) {
            return BrewActionResult.returned(message("ignite.not_open"));
        }
        if (primaries.size() < recipe.primaries().size()) {
            return BrewActionResult.returned(message("ignite.missing_primary"));
        }
        enter(State.GENTLE_FIRE);
        return BrewActionResult.accepted(message("ignite.done"));
    }

    /** 武火走完后封炉，进温养。 */
    public BrewActionResult seal() {
        if (state != State.AWAITING_SEAL) {
            return BrewActionResult.returned(message("seal.not_ready"));
        }
        enter(State.TEMPERING);
        return BrewActionResult.accepted(message("seal.done"));
    }

    /**
     * 推进一段时间。
     *
     * @param targetTemperature 火档给的目标炉温
     * @param qiPaidShare 这段时间温养应付的真元付足了几成（0–1）；不在温养段时忽略
     */
    public void tick(double seconds, double targetTemperature, double qiPaidShare) {
        if (!Double.isFinite(seconds) || seconds <= 0 || !Double.isFinite(targetTemperature)
                || !Double.isFinite(qiPaidShare) || qiPaidShare < 0 || qiPaidShare > 1) {
            throw new IllegalArgumentException("丹炉推进参数非法");
        }
        temperature += (Math.max(0, targetTemperature) - temperature)
                * Math.min(1.0, CONVERGENCE_PER_SECOND * seconds);
        Optional<PillStage> stage = currentStage();
        if (stage.isEmpty()) {
            return;
        }
        PillStageRule rule = recipe.stages().get(stage.orElseThrow());
        double elapsed = Math.min(seconds, rule.seconds() - stageSeconds);
        boolean inBand = rule.heat().contains(temperature);
        if (stage.orElseThrow() == PillStage.TEMPERING) {
            if (inBand) {
                temperingInBandSeconds += elapsed;
            }
            qiPaidSeconds += elapsed * qiPaidShare;
        } else if (inBand) {
            fireInBandSeconds += elapsed;
        }
        updateScorch(elapsed, rule);
        stageSeconds += elapsed;
        if (stageSeconds >= rule.seconds()) {
            enter(switch (state) {
                case GENTLE_FIRE -> State.STRONG_FIRE;
                case STRONG_FIRE -> State.AWAITING_SEAL;
                default -> State.READY;
            });
        }
    }

    /** 温养应付的真元：每秒按丹方的数，交给调用方去付。 */
    public double temperingQiFor(double seconds) {
        return state == State.TEMPERING ? recipe.temperingQiPerSecond() * seconds : 0;
    }

    /**
     * 开炉。温养走完时按评分出丹；起火后、温养走完前开炉，这一炉就成丹渣。没起火时开盖不算一炉，什么也不出。
     */
    public Outcome open(long currentGameDay) {
        if (state == State.OPEN) {
            throw new IllegalStateException("炉盖本来就开着");
        }
        var score = score(currentGameDay);
        if (state != State.READY) {
            var dross = new PillScoring.Score(score.ingredient(), score.heat(), score.timing(), score.qi(),
                    score.tempering(), score.scorchPenalty(), score.total(), Optional.empty());
            return new Outcome(Optional.empty(), 0, dross, message("open.early"));
        }
        if (score.dross()) {
            return new Outcome(Optional.empty(), 0, score, message("open.dross"));
        }
        BrewQuality quality = score.quality().orElseThrow();
        int count = recipe.yield().get(quality);
        return new Outcome(score.quality(), count, score, message("open.done", count, quality));
    }

    public PillScoring.Score score(long currentGameDay) {
        double fireSeconds = recipe.stages().get(PillStage.GENTLE_FIRE).seconds()
                + recipe.stages().get(PillStage.STRONG_FIRE).seconds();
        double temperingSeconds = recipe.stages().get(PillStage.TEMPERING).seconds();
        if (primaries.isEmpty()) {
            throw new IllegalStateException("没投主药，无从评分");
        }
        return PillScoring.score(primaries, accessory, catalyst, currentGameDay,
                Math.min(1.0, fireInBandSeconds / fireSeconds), recipe.accessoryWindow(), accessorySeconds,
                recipe.catalystWindow(), catalystSeconds, Math.min(1.0, qiPaidSeconds / temperingSeconds),
                Math.min(1.0, temperingInBandSeconds / temperingSeconds), scorchCount);
    }

    public Snapshot snapshot() {
        return new Snapshot(recipe.id(), state, primaries, accessory, accessorySeconds, catalyst, catalystSeconds,
                temperature, stageSeconds, fireInBandSeconds, temperingInBandSeconds, qiPaidSeconds,
                overheatSeconds, scorchCount);
    }

    public static PillFurnace restore(PillRecipe recipe, Snapshot snapshot) {
        if (!recipe.id().equals(snapshot.recipeId())) {
            throw new IllegalArgumentException("快照的丹方和给的丹方不符：" + snapshot.recipeId());
        }
        var furnace = new PillFurnace(recipe);
        furnace.state = snapshot.state();
        furnace.primaries.addAll(snapshot.primaries());
        furnace.accessory = snapshot.accessory();
        furnace.accessorySeconds = snapshot.accessorySeconds();
        furnace.catalyst = snapshot.catalyst();
        furnace.catalystSeconds = snapshot.catalystSeconds();
        furnace.temperature = snapshot.temperature();
        furnace.stageSeconds = snapshot.stageSeconds();
        furnace.fireInBandSeconds = snapshot.fireInBandSeconds();
        furnace.temperingInBandSeconds = snapshot.temperingInBandSeconds();
        furnace.qiPaidSeconds = snapshot.qiPaidSeconds();
        furnace.overheatSeconds = snapshot.overheatSeconds();
        furnace.scorchCount = snapshot.scorchCount();
        return furnace;
    }

    private void enter(State next) {
        state = next;
        stageSeconds = 0;
        overheatSeconds = 0;
    }

    private void updateScorch(double seconds, PillStageRule rule) {
        if (temperature > rule.heat().maximumDegrees() + SCORCH_MARGIN) {
            overheatSeconds += seconds;
            while (overheatSeconds >= SCORCH_INTERVAL_SECONDS) {
                scorchCount++;
                overheatSeconds -= SCORCH_INTERVAL_SECONDS;
            }
        } else {
            overheatSeconds = 0;
        }
    }

    private static BrewText message(String name, Object... args) {
        return BrewText.message("alchemy." + name, args);
    }
}
