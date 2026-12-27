package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import dev.kizuna.meridian.brewing.server.BrewActionResult;
import dev.kizuna.meridian.brewing.server.BrewText;
import dev.kizuna.meridian.brewing.server.FireKind;
import dev.kizuna.meridian.brewing.server.HeatSourceKind;
import dev.kizuna.meridian.brewing.server.IngredientBatch;
import dev.kizuna.meridian.brewing.server.PreparationKind;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import dev.kizuna.meridian.brewing.server.alchemy.PillStage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * 丹炉炉心的方块实体：把右键、炉下的火和温养的真元接到 {@link PillFurnace} 上。
 *
 * <p>没起火前炉里只是一堆主药：投第一味时还不知道炼哪张丹方，只要求读过的丹方里有一张用得上这些主药；
 * 起火时按投进来的主药恰好凑齐的那张丹方开炉。规则每秒推进一次，炉温目标取炉下火源的平衡温度，
 * 火种不对就当没火。温养每秒先向环境要、不够从封炉人身上扣，付到几成就记几成控元。</p>
 *
 * <p>空手右键：没起火时起火，武火走完封炉，温养走完开炉；其余时候报炉况。潜行空手右键：没起火时取回主药，
 * 起火后强行开炉（出丹渣）。</p>
 *
 * <p>玩家右键走 {@link PillFurnaceMotions}：先起播动作，到剪辑的事件刻才调这里直接结算的入口
 * （{@link #feed}、{@link #advance}、{@link #forceOpen}、{@link #openInto}）。GameTest 和铜傀儡直接调这些入口。</p>
 */
public final class PillFurnaceBlockEntity extends BlockEntity {
    private static final int TICKS_PER_SECOND = 20;
    private static final long DAY_TICKS = 24_000L;
    private static final int FIRST_TIER = 1;
    /** 盖停下的方块事件号；其余事件号是动作序号加一。 */
    private static final int LID_STOP = 0;
    /** 盖往哪一侧，记在动作编号的第四位往上。 */
    private static final int LID_SIDE_SHIFT = 3;
    /** 火盆、铁灶从这一档起，小泥炉火口里画旺火。 */
    private static final int BIG_FIRE_LEVEL = 3;
    private static final String MOUTH_FIRE = "mouth_fire";

    /** 小泥炉火口里的火：没有，或阳火、阴火各有大小两档。 */
    enum MouthFire {
        NONE, SUN_SMALL, SUN_BIG, SOUL_SMALL, SOUL_BIG;

        static MouthFire of(boolean soul, boolean big) {
            if (soul) {
                return big ? SOUL_BIG : SOUL_SMALL;
            }
            return big ? SUN_BIG : SUN_SMALL;
        }

        boolean soul() {
            return this == SOUL_SMALL || this == SOUL_BIG;
        }

        boolean big() {
            return this == SUN_BIG || this == SOUL_BIG;
        }
    }

    /** 方块事件只带一个字节，速度按二百分之一格传。 */
    private static final float LID_RATE_STEPS = 200;
    /** 站到炉门这一侧：人在主格前面至少这么远（格）。 */
    private static final double DOOR_SIDE = 1.0;
    // 丹炉自己的几声，各挑一个原版声音，不借釜的。
    private static final BrewSounds.Cue FEED = new BrewSounds.Cue("pill_furnace.feed", 0.5F, 1.1F);
    private static final BrewSounds.Cue IGNITE = new BrewSounds.Cue("pill_furnace.ignite", 0.6F, 0.9F);
    private static final BrewSounds.Cue STAGE = new BrewSounds.Cue("pill_furnace.stage", 0.7F, 1.0F);
    private static final BrewSounds.Cue SEAL = new BrewSounds.Cue("pill_furnace.seal", 0.6F, 0.8F);
    private static final BrewSounds.Cue PILLS = new BrewSounds.Cue("pill_furnace.pills", 0.7F, 1.3F);
    private static final BrewSounds.Cue DROSS = new BrewSounds.Cue("pill_furnace.dross", 0.6F, 0.7F);

    private final List<IngredientBatch> loose = new ArrayList<>();
    private PillFurnace furnace;
    /** 读档后丹方要等服务器在手才查得到，先留着快照。 */
    private PillFurnace.Snapshot pending;
    private UUID sealer;
    private int batchNumber;
    private int temperingSecond;
    private long ticks;
    /** 每秒复核一次的二、三阶炉形；一阶（炉心坐火上）时为 null。不存档，读档后第一秒重认；客户端只在炉子烧着时认。 */
    private PillFurnaceForm.Formed formed;
    /** 守这座三阶炉的铜傀儡。 */
    private UUID keeper;
    /** 玩家正在这座炉上做的那段动作；不存档，读档后没做完的就作废。 */
    private PillFurnaceMotions.Motion motion;
    /** 客户端：整座放下的炉，盖正在放哪一段、从哪一刻起、多快；没在放就是 null。 */
    private PillFurnaceLid.Clip lidClip;
    private long lidStart;
    private Direction lidSide = Direction.EAST;
    private MouthFire mouthFire = MouthFire.NONE;
    private float lidRate;
    /** 这一炉是谁起的火（进武火时给他播武火诀）；不存档。 */
    private UUID igniter;

    public PillFurnaceBlockEntity(BlockPos pos, BlockState state) {
        super(AlchemyRegistry.PILL_FURNACE_ENTITY, pos, state);
    }

    static <T extends BlockEntity> BlockEntityTicker<T> ticker(BlockEntityType<T> type) {
        if (type != AlchemyRegistry.PILL_FURNACE_ENTITY) {
            return null;
        }
        return (level, pos, state, entity) -> {
            if (entity instanceof PillFurnaceBlockEntity furnace) {
                furnace.tick(level);
            }
        };
    }

    /** 正在炼的这一炉；没起火时为空。 */
    public Optional<PillFurnace> furnace() {
        return Optional.ofNullable(furnace);
    }

    /** 起火前投进来的主药。 */
    public List<IngredientBatch> loosePrimaries() {
        return List.copyOf(loose);
    }

    InteractionResult useItem(Player player, InteractionHand hand) {
        if (!serverSide() || !mayUse(player)) {
            return deny();
        }
        return PillFurnaceMotions.useItem(this, (ServerPlayer) player, hand);
    }

    InteractionResult useEmptyHand(Player player) {
        if (!serverSide() || !mayUse(player)) {
            return deny();
        }
        return PillFurnaceMotions.useEmptyHand(this, (ServerPlayer) player);
    }

    /** 这一味现在投会不会收：在副本上试，不动炉里的东西。 */
    BrewActionResult feedVerdict(ServerPlayer player, ItemStack stack) {
        IngredientBatch batch = batchOf(stack);
        if (furnace != null) {
            return PillFurnace.restore(furnace.recipe(), furnace.snapshot()).feed(batch);
        }
        return looseVerdict(player, batch);
    }

    /** 没起火时投主药收不收（不改炉里的东西）。 */
    private BrewActionResult looseVerdict(ServerPlayer player, IngredientBatch batch) {
        Optional<SortedSet<String>> known = knownRecipes(player);
        if (known.isEmpty()) {
            return BrewActionResult.returned(message("body_paused"));
        }
        String item = batch.itemId();
        if (loose.stream().anyMatch(fed -> fed.itemId().equals(item))) {
            return BrewActionResult.returned(message("feed.already"), batch);
        }
        Set<String> wanted = new HashSet<>(itemIds(loose));
        wanted.add(item);
        boolean usable = candidates(known.orElseThrow()).stream()
                .anyMatch(recipe -> recipe.primaries().containsAll(wanted));
        if (!usable) {
            return BrewActionResult.returned(message("feed.not_primary"), batch);
        }
        return BrewActionResult.accepted(message("feed.primary"));
    }

    /** 投一味药；GameTest 和铜傀儡也走这里。 */
    public BrewActionResult feed(ServerPlayer player, ItemStack stack) {
        IngredientBatch batch = batchOf(stack);
        if (furnace != null) {
            return furnace.feed(batch);
        }
        BrewActionResult verdict = looseVerdict(player, batch);
        if (verdict.accepted()) {
            loose.add(batch);
        }
        return verdict;
    }

    /** 空手右键的正常一步：起火、封炉、开炉，别的时候报炉况。 */
    public BrewText advance(ServerPlayer player) {
        if (furnace == null) {
            return ignite(player);
        }
        return switch (furnace.state()) {
            case AWAITING_SEAL -> {
                BrewActionResult sealed = furnace.seal();
                if (sealed.accepted()) {
                    sealer = player.getUUID();
                    temperingSecond = 0;
                    BrewSounds.atBlock(level, worldPosition, SEAL);
                }
                yield sealed.message();
            }
            case READY -> openFurnace();
            default -> status();
        };
    }

    /** 守炉者（铜傀儡）投辅药或引药：只收正炼着的这一炉在武火段要的那一味。 */
    public BrewActionResult keeperFeed(ItemStack stack) {
        if (furnace == null) {
            return BrewActionResult.returned(message("feed.closed"), batchOf(stack));
        }
        BrewActionResult result = furnace.feed(batchOf(stack));
        if (result.accepted()) {
            BrewSounds.atBlock(level, worldPosition, FEED);
            setChanged();
        }
        return result;
    }

    /** 守炉者封炉：傀儡没有真元，温养的真元只取环境那一份（和封炉人下线时一样）。 */
    public BrewActionResult keeperSeal() {
        if (furnace == null) {
            return BrewActionResult.returned(message("open.empty"));
        }
        BrewActionResult sealed = furnace.seal();
        if (sealed.accepted()) {
            sealer = null;
            temperingSecond = 0;
            BrewSounds.atBlock(level, worldPosition, SEAL);
            setChanged();
        }
        return sealed;
    }

    /** 守炉者开炉：温养走完才开，丹或丹渣交给 {@code sink}。 */
    public Optional<BrewText> keeperOpen(java.util.function.Consumer<List<ItemStack>> sink) {
        if (furnace == null || furnace.state() != PillFurnace.State.READY) {
            return Optional.empty();
        }
        BrewText message = openFurnace(sink);
        setChanged();
        return Optional.of(message);
    }

    /** 潜行空手：没起火时把主药拿回来，起火后强行开炉。 */
    public BrewText forceOpen(ServerPlayer player) {
        if (furnace == null) {
            if (loose.isEmpty()) {
                return message("open.empty");
            }
            dropAll(batchesToStacks(loose));
            loose.clear();
            return message("open.take_back");
        }
        return openFurnace();
    }

    /** 现在起火会被拒的话，拒的理由（不改炉里的东西）。 */
    Optional<BrewText> igniteRefusal(ServerPlayer player) {
        var chosen = igniteRecipe(player);
        if (chosen.refusal() != null) {
            return Optional.of(chosen.refusal());
        }
        var trial = new PillFurnace(chosen.recipe());
        loose.forEach(trial::feed);
        BrewActionResult result = trial.ignite();
        return result.accepted() ? Optional.empty() : Optional.of(result.message());
    }

    private record IgniteChoice(PillRecipe recipe, BrewText refusal) {
    }

    /** 按投进来的主药挑丹方，再核火种和炉阶。 */
    private IgniteChoice igniteRecipe(ServerPlayer player) {
        Optional<SortedSet<String>> known = knownRecipes(player);
        if (known.isEmpty()) {
            return new IgniteChoice(null, message("body_paused"));
        }
        Set<String> fed = new HashSet<>(itemIds(loose));
        Optional<PillRecipe> match = candidates(known.orElseThrow()).stream()
                .filter(recipe -> new HashSet<>(recipe.primaries()).equals(fed))
                .findFirst();
        if (match.isEmpty()) {
            return new IgniteChoice(null, message("ignite.missing_primary"));
        }
        PillRecipe recipe = match.orElseThrow();
        if (formed == null && model().isPresent()) {
            return new IgniteChoice(null, message("ignite.no_boxes"));
        }
        HeatSourceKind heat = heatSource(recipe.fire());
        if (heat.fireKind() != recipe.fire()) {
            return new IgniteChoice(null, message("ignite.wrong_fire"));
        }
        if (recipe.qi().minVesselTier() > tier()) {
            return new IgniteChoice(null, message("ignite.tier_low", recipe.qi().minVesselTier()));
        }
        return new IgniteChoice(recipe, null);
    }

    private BrewText ignite(ServerPlayer player) {
        var chosen = igniteRecipe(player);
        if (chosen.refusal() != null) {
            return chosen.refusal();
        }
        var started = new PillFurnace(chosen.recipe());
        loose.forEach(started::feed);
        BrewActionResult result = started.ignite();
        if (result.accepted()) {
            furnace = started;
            loose.clear();
            batchNumber++;
            igniter = player.getUUID();
            updateLit();
            BrewSounds.atBlock(level, worldPosition, IGNITE);
        }
        return result.message();
    }

    /** 温养走完、现在开炉会不会只出丹渣（挑开炉取丹还是出丹渣那段动作）。 */
    boolean wouldYieldDross() {
        return furnace != null && furnace.score(currentGameDay()).dross();
    }

    /** 人开炉取丹：丹收进背包（满了掉在脚下），丹渣照旧掉在炉前。温养没走完就报炉况。 */
    BrewText openInto(ServerPlayer player) {
        if (furnace == null || furnace.state() != PillFurnace.State.READY) {
            return furnace == null ? message("open.empty") : status();
        }
        return openFurnace(stacks -> {
            for (ItemStack stack : stacks) {
                if (stack.is(AlchemyRegistry.PILL_DROSS)) {
                    dropAll(List.of(stack));
                } else {
                    player.getInventory().placeItemBackInInventory(stack);
                }
            }
        });
    }

    private BrewText openFurnace() {
        return openFurnace(this::dropAll);
    }

    /** 开炉；出来的丹或丹渣交给 {@code sink}（人开炉掉在炉前，守炉傀儡放进丹盒）。 */
    private BrewText openFurnace(java.util.function.Consumer<List<ItemStack>> sink) {
        PillFurnace.Outcome outcome = furnace.open(currentGameDay());
        if (outcome.dross()) {
            sink.accept(List.of(new ItemStack(AlchemyRegistry.PILL_DROSS)));
            BrewSounds.atBlock(level, worldPosition, DROSS);
        } else {
            sink.accept(List.of(PillItem.create(furnace.recipe().pill(), outcome.quality().orElseThrow(),
                    outcome.count())));
            BrewSounds.atBlock(level, worldPosition, PILLS);
        }
        furnace = null;
        sealer = null;
        temperingSecond = 0;
        updateLit();
        return outcome.message();
    }

    private BrewText status() {
        return message("status." + furnace.state().name().toLowerCase(Locale.ROOT),
                (int) Math.round(furnace.temperature()), (int) Math.ceil(furnace.remainingSeconds()));
    }

    private void tick(Level current) {
        if (current.isClientSide()) {
            clientTick(current);
            return;
        }
        ticks++;
        if (formed == null && model().isPresent()) {
            // 刚放下、刚读档就能用，不等满一秒。
            formed = look(current);
        }
        if (pending != null) {
            resumePending(((ServerLevel) current).getServer());
        }
        PillFurnaceMotions.tick(this, (ServerLevel) current);
        watchMouthFire();
        if (ticks % TICKS_PER_SECOND != 0) {
            return;
        }
        if (getBlockState().getBlock() instanceof PillFurnaceModelBlock placed
                && !placed.intact(current, worldPosition, getBlockState())) {
            // 有一格被悄悄换掉了（命令、别的模组），整座照拆掉算。
            current.destroyBlock(worldPosition, true);
            return;
        }
        formed = look(current);
        house(formed != null);
        PillKeepers.tend((ServerLevel) current, this);
        updateLit();
        if (furnace == null) {
            return;
        }
        PillFurnace.State before = furnace.state();
        double share = payTempering((ServerLevel) current);
        furnace.tick(1.0, targetTemperature(), share);
        if (furnace.state() != before) {
            BrewSounds.atBlock(level, worldPosition, STAGE);
            if (furnace.state() == PillFurnace.State.STRONG_FIRE) {
                PillFurnaceMotions.strongFire(this, (ServerLevel) current);
            }
        }
        setChanged();
    }

    /** 客户端：二、三阶炉烧着时每秒认一次炉，从出气孔冒烟、炉膛里窜火苗、低声响着；停火就都停。 */
    private void clientTick(Level current) {
        if (!lit()) {
            formed = null;
            ticks = 0;
            return;
        }
        if (ticks % TICKS_PER_SECOND == 0) {
            formed = look(current);
        }
        if (formed != null && model().isPresent()) {
            PillFurnaceModel shape = model().orElseThrow();
            Vec3 smoke = lid().mouthOpen() ? shape.smokeOpen() : shape.smoke();
            PillFurnaceFireLook.tickPlaced(current, worldPosition,
                    PlacedShape.world(worldPosition, smoke, facing()), ticks);
        } else if (formed != null) {
            PillFurnaceFireLook.tick(current, worldPosition, formed, ticks);
        }
        ticks++;
    }

    /** 方块状态上的「在烧」：一炉正在炼（起火后到出丹前）且底下有火。只影响模型、光和粒子。 */
    private void updateLit() {
        boolean lit = furnace != null && furnace.state() != PillFurnace.State.OPEN
                && furnace.state() != PillFurnace.State.READY
                && heatSource(furnace.recipe().fire()) != HeatSourceKind.NONE;
        BlockState state = getBlockState();
        if (state.hasProperty(PillFurnaceBlock.LIT) && state.getValue(PillFurnaceBlock.LIT) != lit) {
            level.setBlock(worldPosition, state.setValue(PillFurnaceBlock.LIT, lit), Block.UPDATE_ALL);
        }
        updateFierce(lit);
    }

    /** 整座放下的炉，火苗的大小跟着火候：进了武火、还没封炉时，丹方用的那种火烧旺。 */
    private void updateFierce(boolean lit) {
        boolean strong = lit && (furnace.state() == PillFurnace.State.STRONG_FIRE
                || furnace.state() == PillFurnace.State.AWAITING_SEAL);
        PillFierceFire fierce = strong ? PillFierceFire.of(furnace.recipe().fire()) : PillFierceFire.NONE;
        BlockState state = getBlockState();
        if (state.hasProperty(PillFierceFire.FIERCE) && state.getValue(PillFierceFire.FIERCE) != fierce) {
            level.setBlock(worldPosition, state.setValue(PillFierceFire.FIERCE, fierce), Block.UPDATE_CLIENTS);
        }
    }

    boolean lit() {
        return getBlockState().getValue(PillFurnaceBlock.LIT);
    }

    /** 炉心嵌没嵌在用方块搭的炉里，换样子用；整座放下的炉没有这一项。 */
    private void house(boolean housed) {
        BlockState state = getBlockState();
        if (state.hasProperty(PillFurnaceBlock.HOUSED) && state.getValue(PillFurnaceBlock.HOUSED) != housed) {
            level.setBlock(worldPosition, state.setValue(PillFurnaceBlock.HOUSED, housed), Block.UPDATE_CLIENTS);
        }
    }

    /** 单独放着的一阶炉，样子是小泥炉。 */
    boolean clay() {
        BlockState state = getBlockState();
        return state.hasProperty(PillFurnaceBlock.HOUSED) && !state.getValue(PillFurnaceBlock.HOUSED);
    }

    /** 小泥炉火口里现在的火，和炼不炼丹无关；客户端由 {@link #getUpdateTag} 告诉。 */
    MouthFire mouthFire() {
        return mouthFire;
    }

    /** 服务端每刻看一眼底下的火，变了就告诉客户端：火盆、铁灶几档只有服务端知道。 */
    private void watchMouthFire() {
        MouthFire now = MouthFire.NONE;
        HeatSourceKind heat = clay() ? heatSource(FireKind.SUN_FIRE) : HeatSourceKind.NONE;
        if (heat != HeatSourceKind.NONE) {
            // 营火没有档位，算旺火；火盆、铁灶加到第三档起算旺火。
            boolean big = !(level.getBlockEntity(worldPosition.below()) instanceof BrewFireBlockEntity fire)
                    || fire.fire().level() >= BIG_FIRE_LEVEL;
            now = MouthFire.of(heat.fireKind() == FireKind.SOUL_FIRE, big);
        }
        if (now != mouthFire) {
            mouthFire = now;
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        // 只给火口的火；炉里炼着什么不发给客户端。
        CompoundTag tag = new CompoundTag();
        tag.putInt(MOUTH_FIRE, mouthFire.ordinal());
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /**
     * 这个人掀盖，盖搁到哪一侧：他的左手边。小泥炉只有火口左右两边有泥托，左手边不是泥托时搁到炉子另一头那只，
     * 不搁在他和炉子中间。
     */
    Direction lidSide(ServerPlayer player) {
        Direction left = player.getDirection().getCounterClockWise();
        if (!clay() || left.getAxis() != getBlockState().getValue(PillFurnaceBlock.FACING).getAxis()) {
            return left;
        }
        return player.getDirection();
    }

    private double payTempering(ServerLevel server) {
        // 每秒要付的先向环境取，差额从封炉人身上扣；封炉人不在线就只有环境那一份。
        double owed = furnace.temperingQiFor(1.0);
        if (owed <= 0) {
            return 1.0;
        }
        ServerPlayer payer = sealer == null ? null : server.getServer().getPlayerList().getPlayer(sealer);
        String drawId = "pill_furnace:" + worldPosition.asLong() + ":" + batchNumber + ":" + temperingSecond++;
        double paid = BrewQiPayment.payNow(payer, server, worldPosition, drawId, owed);
        return Math.max(0, Math.min(1.0, paid / owed));
    }

    private double targetTemperature() {
        HeatSourceKind heat = heatSource(furnace.recipe().fire());
        if (heat.fireKind() != furnace.recipe().fire()) {
            return HeatSourceKind.NONE.equilibriumTemperature();
        }
        if (formed != null) {
            // 二、三阶炉的火由炉膛自己调（和三阶药炉一样）：每段把炉温往这一段火候带正中引；封炉前后都按温养带。
            // 二阶省了人看火，投药、封炉、温养付真元、开炉仍要人来；三阶这些也交给傀儡。
            var stage = switch (furnace.state()) {
                case OPEN, GENTLE_FIRE -> PillStage.GENTLE_FIRE;
                case STRONG_FIRE -> PillStage.STRONG_FIRE;
                case AWAITING_SEAL, TEMPERING, READY -> PillStage.TEMPERING;
            };
            var band = furnace.recipe().stages().get(stage).heat();
            return (band.minimumDegrees() + band.maximumDegrees()) / 2;
        }
        return heat.equilibriumTemperature();
    }

    /** 认出来的二、三阶炉形（每秒复核）。 */
    Optional<PillFurnaceForm.Formed> formed() {
        return Optional.ofNullable(formed);
    }

    /** 由铜傀儡守的炉形（三阶）；一、二阶人手炼，招工和守炉都当没有这座炉。 */
    Optional<PillFurnaceForm.Formed> keptForm() {
        return formed().filter(PillFurnaceForm.Formed::keptByGolem);
    }

    UUID keeper() {
        return keeper;
    }

    PillFurnaceMotions.Motion motion() {
        return motion;
    }

    void motion(PillFurnaceMotions.Motion next) {
        motion = next;
    }

    /** 服务端：告诉看得见的客户端，盖开始放 {@code clip} 这一段；给 null 就停下，照方块状态摆。别的炉没有这个。 */
    void playLid(PillFurnaceLid.Clip clip, float rate, Direction side) {
        if (level == null || level.isClientSide() || !movesLid() || clay() && roofed()) {
            // 小泥炉顶上压着方块时盖提不高，不放动作，只按方块状态换位置。
            return;
        }
        int event = (clip == null ? LID_STOP : clip.ordinal() + 1) + (side.get2DDataValue() << LID_SIDE_SHIFT);
        level.blockEvent(worldPosition, getBlockState().getBlock(), event, Math.round(rate * LID_RATE_STEPS));
    }

    /** 盖由渲染器画、会照剪辑动的炉：整座放下的二、三阶炉和小泥炉。 */
    private boolean movesLid() {
        return model().isPresent() || clay();
    }

    @Override
    public boolean triggerEvent(int event, int value) {
        // 服务端答应了，这条才会发给客户端。低三位是哪一段，往上两位是盖往哪一侧。
        int clip = event & (1 << LID_SIDE_SHIFT) - 1;
        if (event < LID_STOP || clip > PillFurnaceLid.Clip.values().length || !movesLid()) {
            return super.triggerEvent(event, value);
        }
        if (level != null && level.isClientSide()) {
            lidClip = clip == LID_STOP ? null : PillFurnaceLid.Clip.values()[clip - 1];
            lidSide = Direction.from2DDataValue(event >> LID_SIDE_SHIFT);
            lidStart = level.getGameTime();
            lidRate = Math.max(1, value) / LID_RATE_STEPS;
        }
        return true;
    }

    /** 盖此刻的姿势：正放着一段就按那一段，不然照方块状态。 */
    PillFurnaceLid.Pose lidPose(double now) {
        PillFurnaceLid motions = PillFurnaceLid.of(model().map(PillFurnaceModel::tier).orElse(FIRST_TIER));
        double elapsed = (now - lidStart) * lidRate;
        if (lidClip != null && elapsed >= 0 && elapsed <= motions.until(lidClip)) {
            return motions.at(lidClip, elapsed);
        }
        // 刚放完一段就从那一刻起浮，接着末姿不会跳一下。
        double since = lidClip == null ? now : now - lidStart - motions.until(lidClip) / lidRate;
        return motions.resting(lid(), since);
    }

    /** 盖往哪一侧搁：正放着一段就按那一段，不然照方块状态；盖在炉口上时没有。 */
    Optional<Direction> lidSide(double now) {
        double elapsed = (now - lidStart) * lidRate;
        boolean moving = lidClip != null && elapsed >= 0
                && elapsed <= PillFurnaceLid.of(PillFurnaceForm.FIRST_TIER).until(lidClip);
        return moving ? Optional.of(lidSide) : lid().side();
    }

    UUID igniter() {
        return igniter;
    }

    PillFurnaceBlock.Lid lid() {
        BlockState state = getBlockState();
        return state.hasProperty(PillFurnaceBlock.LID) ? state.getValue(PillFurnaceBlock.LID)
                : PillFurnaceBlock.Lid.CLOSED;
    }

    /** 换炉盖的样子（只给人看，规则不读）。 */
    void lid(PillFurnaceBlock.Lid lid) {
        BlockState state = getBlockState();
        if (level != null && state.hasProperty(PillFurnaceBlock.LID) && state.getValue(PillFurnaceBlock.LID) != lid) {
            level.setBlock(worldPosition, state.setValue(PillFurnaceBlock.LID, lid), Block.UPDATE_CLIENTS);
        }
    }

    /** 炉心正上方有方块、炉子又没往下沉（二、三阶的炉肩）：盖提高了会没进那个方块里。 */
    boolean roofed() {
        if (model().isPresent()) {
            // 整座放下的炉，盖在人头顶上，自己升起再移开，和炉心顶上有炉肩时走同一套位置。
            return true;
        }
        BlockPos above = worldPosition.above();
        return seatDrop() == 0 && !level.getBlockState(above).getShape(level, above).isEmpty();
    }

    /** 炉盖在人头顶上，手够不着：整座放下的炉。 */
    boolean lidOverhead() {
        return model().isPresent();
    }

    /** 整座放下的丹炉的尺寸表；一阶炉心和用方块搭的炉没有。 */
    private Optional<PillFurnaceModel> model() {
        return PillFurnaceModel.of(getBlockState().getBlock());
    }

    private Direction facing() {
        return getBlockState().getValue(PillFurnaceModelBlock.FACING);
    }

    /** 人站多近才够得着，从这里量起：整座放下的炉从炉门底下的地面量，别的从炉心量。 */
    Vec3 workPoint() {
        return model().map(shape -> Vec3.atBottomCenterOf(
                        PlacedShape.world(worldPosition, shape.door().atY(0), facing())))
                .orElseGet(() -> Vec3.atBottomCenterOf(worldPosition));
    }

    /** 人是不是站在炉门这一侧、够得着：整座放下的炉只从炉门投药取丹；别的炉四面都行。 */
    boolean atDoor(Player player) {
        if (model().isEmpty()) {
            return true;
        }
        Vec3 from = player.position().subtract(Vec3.atBottomCenterOf(worldPosition));
        return from.x * facing().getStepX() + from.z * facing().getStepZ() >= DOOR_SIDE
                && player.position().distanceTo(workPoint()) <= PillFurnaceMotions.REACH;
    }

    /** 炉门外那一格：整座放下的炉，倒出来的东西落在这里。 */
    private Optional<BlockPos> outsideDoor() {
        return model().map(shape -> PlacedShape.world(worldPosition, shape.door(), facing())
                .relative(facing()));
    }

    /** 起火、出焦烟时冒火星和烟的地方：整座放下的炉在两口火上和炉门外，别的炉在炉心上，由调用方按炉心算。 */
    List<Vec3> firePoints() {
        return model().isEmpty() || formed == null ? List.of()
                : formed.fires().stream().map(Vec3::atCenterOf).toList();
    }

    Optional<Vec3> doorPoint() {
        return outsideDoor().map(Vec3::atCenterOf);
    }

    /** 整座放下的炉按尺寸表来，只看箱子放没放；搭的炉每秒认一次。 */
    private PillFurnaceForm.Formed look(Level current) {
        Optional<PillFurnaceModel> shape = model();
        if (shape.isEmpty()) {
            return PillFurnaceForm.match(current, worldPosition).orElse(null);
        }
        // 三阶的药箱、丹盒要玩家自己放，和搭的三阶炉一样，缺了就还不算一座能用的炉。
        PillFurnaceForm.Formed whole = shape.orElseThrow().formed(worldPosition, facing());
        return boxed(current, whole.inputs()) && boxed(current, whole.outputs()) ? whole : null;
    }

    private static boolean boxed(Level current, List<BlockPos> places) {
        return places.stream().allMatch(pos -> current.getBlockEntity(pos) instanceof Container);
    }

    /** 炉子坐在火源上往下沉了几格。 */
    double seatDrop() {
        BlockState state = getBlockState();
        return state.hasProperty(PillFurnaceBlock.SEAT) ? state.getValue(PillFurnaceBlock.SEAT).drop / 16.0 : 0;
    }

    void fedSound() {
        BrewSounds.atBlock(level, worldPosition, FEED);
    }

    void keeper(UUID id) {
        if (!java.util.Objects.equals(keeper, id)) {
            keeper = id;
            setChanged();
        }
    }

    /** 炉下的火；{@code wanted} 是丹方要的那种，只有二阶炉阴阳两口火都有时才用它挑。 */
    private HeatSourceKind heatSource(FireKind wanted) {
        if (formed != null) {
            return formed.heat(level, wanted);
        }
        // 和单口釜一样只从正下方取热：营火、铁火盆、铁灶。
        BlockPos firePos = worldPosition.below();
        BlockState fireBlock = level.getBlockState(firePos);
        if (fireBlock.is(Blocks.CAMPFIRE) && CampfireBlock.isLitCampfire(fireBlock)) {
            return HeatSourceKind.SUN_CAMPFIRE;
        }
        if (fireBlock.is(Blocks.SOUL_CAMPFIRE) && CampfireBlock.isLitCampfire(fireBlock)) {
            return HeatSourceKind.SOUL_CAMPFIRE;
        }
        if (level.getBlockEntity(firePos) instanceof BrewFireBlockEntity fire) {
            return fire.heatSource();
        }
        return HeatSourceKind.NONE;
    }

    private int tier() {
        // 一阶是炉心坐在火上，不要炉体；二、三阶按各自的角色格认（PillFurnaceForm，只认功能格）。
        return formed != null ? formed.tier() : FIRST_TIER;
    }

    private List<PillRecipe> candidates(SortedSet<String> known) {
        MinecraftServer server = ((ServerLevel) level).getServer();
        return PillRecipes.all(server).values().stream().filter(recipe -> known.contains(recipe.id())).toList();
    }

    private static Optional<SortedSet<String>> knownRecipes(ServerPlayer player) {
        // 身体暂停或不在时读不到丹方，和「没读过」分开报。
        BrewBodyHost.Observation observed = BrewBodyHost.observe(player);
        if (observed.presence() != BrewBodyHost.Presence.BOUND) {
            return Optional.empty();
        }
        return Optional.of(PillKnowledge.read(observed.found().orElseThrow().body()));
    }

    private void resumePending(MinecraftServer server) {
        // 丹方被数据包删掉了：这一炉炼不下去，把投进去的药原样吐出来。
        Optional<PillRecipe> recipe = PillRecipes.find(server, pending.recipeId());
        if (recipe.isPresent()) {
            furnace = PillFurnace.restore(recipe.orElseThrow(), pending);
        } else {
            var batches = new ArrayList<>(pending.primaries());
            Optional.ofNullable(pending.accessory()).ifPresent(batches::add);
            Optional.ofNullable(pending.catalyst()).ifPresent(batches::add);
            dropAll(batchesToStacks(batches));
        }
        pending = null;
        setChanged();
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        // 拆掉炉心：没起火的主药、炉里正炼的药都掉出来，不给丹。
        if (level != null && !level.isClientSide()) {
            PillFurnaceMotions.removed(this, (ServerLevel) level);
            var batches = new ArrayList<>(loose);
            PillFurnace.Snapshot snapshot = furnace != null ? furnace.snapshot() : pending;
            if (snapshot != null) {
                batches.addAll(snapshot.primaries());
                Optional.ofNullable(snapshot.accessory()).ifPresent(batches::add);
                Optional.ofNullable(snapshot.catalyst()).ifPresent(batches::add);
            }
            dropAll(batchesToStacks(batches));
        }
        super.preRemoveSideEffects(pos, state);
    }

    void dropAll(List<ItemStack> stacks) {
        NonNullList<ItemStack> drops = NonNullList.create();
        drops.addAll(stacks);
        BlockPos at = outsideDoor().orElse(worldPosition.above());
        for (ItemStack stack : drops) {
            Containers.dropItemStack(level, at.getX(), at.getY(), at.getZ(), stack);
        }
    }

    private IngredientBatch batchOf(ItemStack stack) {
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        Long preparedDay = stack.get(BrewingComponents.PREPARED_DAY);
        return preparedDay == null ? IngredientBatch.raw(itemId) : IngredientBatch.prepared(itemId, preparedDay);
    }

    private static List<ItemStack> batchesToStacks(List<IngredientBatch> batches) {
        var stacks = new ArrayList<ItemStack>();
        for (IngredientBatch batch : batches) {
            Item item = BuiltInRegistries.ITEM.getValue(Identifier.parse(batch.itemId()));
            var stack = new ItemStack(item, batch.count());
            if (batch.preparation() == PreparationKind.PREPARED) {
                stack.set(BrewingComponents.PREPARED_DAY, batch.preparedGameDay());
            }
            stacks.add(stack);
        }
        return stacks;
    }

    private static List<String> itemIds(List<IngredientBatch> batches) {
        return batches.stream().map(IngredientBatch::itemId).toList();
    }

    private boolean serverSide() {
        return level != null && !level.isClientSide();
    }

    private boolean mayUse(Player player) {
        return !player.isSpectator() && level.mayInteract(player, worldPosition) && player instanceof ServerPlayer;
    }

    private InteractionResult deny() {
        return level != null && level.isClientSide() ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    private long currentGameDay() {
        return Math.floorDiv(level.getOverworldClockTime(), DAY_TICKS);
    }

    private static BrewText message(String name, Object... args) {
        return BrewText.message("alchemy." + name, args);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        loose.clear();
        for (ValueInput child : input.childrenListOrEmpty("loose")) {
            loose.add(BrewCauldronSnapshots.readBatch(child));
        }
        furnace = null;
        pending = input.child("batch").map(PillFurnaceSnapshots::read).orElse(null);
        sealer = input.read("sealer", UUIDUtil.CODEC).orElse(null);
        batchNumber = input.getIntOr("batch_number", 0);
        temperingSecond = input.getIntOr("tempering_second", 0);
        mouthFire = MouthFire.values()[Math.clamp(input.getIntOr(MOUTH_FIRE, 0), 0, MouthFire.values().length - 1)];
        keeper = input.read("keeper", UUIDUtil.CODEC).orElse(null);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        ValueOutput.ValueOutputList list = output.childrenList("loose");
        for (IngredientBatch batch : loose) {
            BrewCauldronSnapshots.writeBatch(list.addChild(), batch);
        }
        PillFurnace.Snapshot snapshot = furnace != null ? furnace.snapshot() : pending;
        if (snapshot != null) {
            PillFurnaceSnapshots.write(output.child("batch"), snapshot);
        }
        if (sealer != null) {
            output.store("sealer", UUIDUtil.CODEC, sealer);
        }
        output.putInt("batch_number", batchNumber);
        output.putInt("tempering_second", temperingSecond);
        if (keeper != null) {
            output.store("keeper", UUIDUtil.CODEC, keeper);
        }
    }
}
