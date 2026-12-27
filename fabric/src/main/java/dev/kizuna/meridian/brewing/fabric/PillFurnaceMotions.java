package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewActionResult;
import dev.kizuna.meridian.brewing.server.BrewText;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.playeranimation.animation.PlayerAnimationAction;
import dev.kizuna.playeranimation.server.ServerPlayerAnimations;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * 玩家在丹炉上的动作（PA {@code alchemy} 分组，事件刻见 PA docs/asset-contract.md 炼丹工序段）：一阶和用方块搭的炉七段；
 * 整座放下的二、三阶炉盖在人头顶上，掀盖、封炉、取丹、出渣四段换成隔空托引的剪辑，事件刻一样，结算也就一样。
 *
 * <p>右键只起播剪辑，规则到剪辑的事件刻才结算；炉盖的方块状态也在事件刻换。会被拒的操作先在副本上试一遍，
 * 不起播、直接报原来的提示。人走开、下线、死了或炉没了，剪辑停，什么都不结算。一座炉、一个人同时只做一段，
 * 做着时再右键只吞掉这一下。</p>
 *
 * <p>剪辑速度按身体：读 Human 投到原版属性上的人体动作速度（{@code meridian_human:body_tempo}），臂上的动作看攻速倍率，
 * 武火诀要扎马步，取臂和腿（移速倍率）的平均。PA 只许放慢，最快原速，最慢 {@link #SLOWEST} 倍；事件刻跟着拉长。</p>
 *
 * <p>GameTest 和铜傀儡走 {@link PillFurnaceBlockEntity} 上直接结算的入口，不经这里。</p>
 */
final class PillFurnaceMotions {
    /** 人离炉心超过这么远（格）算走开：剪辑停、不结算。 */
    static final double REACH = 4.5;
    /** 进武火时起火人离炉心这么近、手上又没有别的动作，才播武火诀。 */
    static final double FIRE_SEAL_RANGE = 4.0;
    /** 最慢放到原速的几成（占位）。 */
    static final float SLOWEST = 0.5F;
    private static final Identifier BODY_TEMPO = Identifier.fromNamespaceAndPath("meridian_human", "body_tempo");
    private static final double MOUTH_HEIGHT = 12.5 / 16.0;
    private static final double BASE_HEIGHT = 2.0 / 16.0;
    /** 正在炉上做动作的人 → 那座炉；读的时候核一遍炉上记的是不是还是这个人。 */
    private static final Map<UUID, PillFurnaceBlockEntity> BUSY = new HashMap<>();

    private PillFurnaceMotions() {
    }

    /** 剪辑里游戏要做的事；刻数按原速，事件刻见 PA 资源契约。 */
    enum Cue { LID_ASIDE, LID_AJAR, LID_SLIDE, LID_BACK, LID_CLOSED, SETTLE, FIRE_PUSH }

    record Event(int tick, Cue cue) {
    }

    enum Step {
        /** 掀炉盖：第 17 刻盖离炉口，放到人的左手边。 */
        LID_OPEN(PlayerAnimationAction.ALCHEMY_LID_OPEN, false, new Event(17, Cue.LID_ASIDE)),
        /** 投药：第 14 刻药落进炉。 */
        FEED(PlayerAnimationAction.ALCHEMY_FEED, false, new Event(14, Cue.SETTLE)),
        /** 文火诀：第 27 刻短推，起火。 */
        FIRE_WEN(PlayerAnimationAction.ALCHEMY_FIRE_SEAL_WEN, false, new Event(27, Cue.SETTLE)),
        /** 武火诀：第 21 刻送腰长推到炉膛口，炉底窜一股火；只是表现，武火由规则按时进。 */
        FIRE_WU(PlayerAnimationAction.ALCHEMY_FIRE_SEAL_WU, true, new Event(21, Cue.FIRE_PUSH)),
        /** 封炉：第 20 刻双掌按盖，盖合上、封炉。 */
        LID_CLOSE(PlayerAnimationAction.ALCHEMY_LID_CLOSE, false,
                new Event(20, Cue.LID_CLOSED), new Event(20, Cue.SETTLE)),
        /**
         * 开炉取丹：第 10 刻左手把盖提起悬着，第 17 刻拈丹（丹进背包），第 23 刻左手把盖放回炉口（剪辑 1.16 s）。
         * 炉心上方有炉肩挡着时盖提不高：刚离炉口，第 12 刻移到人的左手边，第 21 刻移回来。
         */
        PILL_TAKE(PlayerAnimationAction.ALCHEMY_PILL_TAKE, false,
                new Event(10, Cue.LID_AJAR), new Event(12, Cue.LID_SLIDE), new Event(17, Cue.SETTLE),
                new Event(21, Cue.LID_BACK), new Event(23, Cue.LID_CLOSED)),
        /** 出丹渣：第 9 刻左手提钮把盖掀起（剪辑 0.44 s），第 10 刻冒烟出渣，第 12 刻一呛松手、盖落回（剪辑 0.58 s）。 */
        FAIL(PlayerAnimationAction.ALCHEMY_FAIL, false,
                new Event(9, Cue.LID_AJAR), new Event(10, Cue.SETTLE), new Event(12, Cue.LID_CLOSED));

        final PlayerAnimationAction action;
        /** 要扎马步、挪脚：速度也看腿。 */
        final boolean legs;
        final List<Event> events;

        Step(PlayerAnimationAction action, boolean legs, Event... events) {
            this.action = action;
            this.legs = legs;
            this.events = List.of(events);
        }

        int length() {
            return action.naturalDurationTicks();
        }

        /** 这一段播哪条剪辑；{@code overhead} 是盖在人头顶上，手不碰盖，只托、引、按。 */
        PlayerAnimationAction clip(boolean overhead) {
            if (!overhead) {
                return action;
            }
            return switch (this) {
                case LID_OPEN -> PlayerAnimationAction.ALCHEMY_LID_RAISE;
                case LID_CLOSE -> PlayerAnimationAction.ALCHEMY_LID_LOWER;
                case PILL_TAKE -> PlayerAnimationAction.ALCHEMY_DING_TAKE;
                case FAIL -> PlayerAnimationAction.ALCHEMY_DING_FAIL;
                default -> action;
            };
        }
    }

    /** 炉上正在做的一段。 */
    static final class Motion {
        final UUID player;
        final Step step;
        final long start;
        final float rate;
        /** 投药那一味：结算时手上还得是它。 */
        final ItemStack held;
        final InteractionHand hand;
        /** 盖移开时放到哪一侧（人的左手边）。 */
        final Direction side;
        /** 掀完盖接着投药。 */
        final boolean thenFeed;
        /** 起播时盖在炉口上：出丹渣这段才去动盖。 */
        final boolean lidOn;
        int fired;

        Motion(UUID player, Step step, long start, float rate, ItemStack held, InteractionHand hand,
               Direction side, boolean thenFeed, boolean lidOn) {
            this.player = player;
            this.step = step;
            this.start = start;
            this.rate = rate;
            this.held = held;
            this.hand = hand;
            this.side = side;
            this.thenFeed = thenFeed;
            this.lidOn = lidOn;
        }

        /** 剪辑放到原速的第几刻。 */
        double elapsed(long now) {
            return (now - start) * (double) rate;
        }
    }

    // ------------------------------------------------------------------ 右键

    static InteractionResult useItem(PillFurnaceBlockEntity furnace, ServerPlayer player, InteractionHand hand) {
        if (busy(furnace, player)) {
            return InteractionResult.SUCCESS;
        }
        ItemStack stack = player.getItemInHand(hand);
        BrewActionResult verdict = furnace.feedVerdict(player, stack);
        if (!verdict.accepted()) {
            BrewTexts.sendOverlay(player, verdict.message());
            return InteractionResult.SUCCESS;
        }
        if (sentToDoor(furnace, player)) {
            return InteractionResult.SUCCESS;
        }
        PillFurnaceBlock.Lid lid = furnace.lid();
        if (lid == PillFurnaceBlock.Lid.AJAR) {
            return InteractionResult.SUCCESS;
        }
        ItemStack held = stack.copyWithCount(1);
        Step step = lid == PillFurnaceBlock.Lid.CLOSED ? Step.LID_OPEN : Step.FEED;
        start(furnace, player, step, held, hand, step == Step.LID_OPEN, true);
        return InteractionResult.SUCCESS;
    }

    /** 不在炉门这一侧：提示他站过去，这一下什么都不做。 */
    private static boolean sentToDoor(PillFurnaceBlockEntity furnace, ServerPlayer player) {
        if (furnace.atDoor(player)) {
            return false;
        }
        BrewTexts.sendOverlay(player, BrewText.message("alchemy.at_door"));
        return true;
    }

    static InteractionResult useEmptyHand(PillFurnaceBlockEntity furnace, ServerPlayer player) {
        if (busy(furnace, player) || sentToDoor(furnace, player)) {
            return InteractionResult.SUCCESS;
        }
        Optional<PillFurnace> batch = furnace.furnace();
        boolean lidOn = furnace.lid() == PillFurnaceBlock.Lid.CLOSED;
        if (player.isShiftKeyDown()) {
            if (batch.isEmpty()) {
                // 没起火时潜行是取回主药：没有专门的动作，照旧当场取回。
                BrewTexts.sendOverlay(player, furnace.forceOpen(player));
                furnace.setChanged();
            } else {
                start(furnace, player, Step.FAIL, ItemStack.EMPTY, InteractionHand.MAIN_HAND, false, lidOn);
            }
            return InteractionResult.SUCCESS;
        }
        if (batch.isEmpty()) {
            Optional<BrewText> refused = furnace.igniteRefusal(player);
            if (refused.isPresent()) {
                BrewTexts.sendOverlay(player, refused.orElseThrow());
            } else {
                start(furnace, player, Step.FIRE_WEN, ItemStack.EMPTY, InteractionHand.MAIN_HAND, false, lidOn);
            }
            return InteractionResult.SUCCESS;
        }
        switch (batch.orElseThrow().state()) {
            case AWAITING_SEAL -> start(furnace, player, Step.LID_CLOSE, ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                    false, lidOn);
            case READY -> start(furnace, player, furnace.wouldYieldDross() ? Step.FAIL : Step.PILL_TAKE,
                    ItemStack.EMPTY, InteractionHand.MAIN_HAND, false, lidOn);
            default -> BrewTexts.sendOverlay(player, furnace.advance(player));
        }
        return InteractionResult.SUCCESS;
    }

    /** 炉子刚进武火：起火人就在边上、手上空着，就给他播一遍武火诀。 */
    static void strongFire(PillFurnaceBlockEntity furnace, ServerLevel level) {
        UUID igniter = furnace.igniter();
        if (igniter == null || furnace.motion() != null) {
            return;
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(igniter);
        if (player == null || player.level() != level || !player.isAlive() || player.isSpectator()
                || distance(furnace, player) > FIRE_SEAL_RANGE || busyElsewhere(player)) {
            return;
        }
        start(furnace, player, Step.FIRE_WU, ItemStack.EMPTY, InteractionHand.MAIN_HAND, false,
                furnace.lid() == PillFurnaceBlock.Lid.CLOSED);
    }

    // ------------------------------------------------------------------ 每刻

    static void tick(PillFurnaceBlockEntity furnace, ServerLevel level) {
        Motion motion = furnace.motion();
        if (motion == null) {
            return;
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(motion.player);
        if (player == null || player.level() != level || !player.isAlive() || player.isSpectator()
                || distance(furnace, player) > REACH) {
            cancel(furnace, player);
            return;
        }
        double elapsed = motion.elapsed(level.getGameTime());
        List<Event> events = motion.step.events;
        while (motion.fired < events.size() && events.get(motion.fired).tick() <= elapsed) {
            Event event = events.get(motion.fired++);
            if (!fire(furnace, level, player, motion, event.cue())) {
                cancel(furnace, player);
                return;
            }
        }
        if (elapsed >= motion.step.length()) {
            furnace.motion(null);
            BUSY.remove(motion.player);
            if (motion.thenFeed) {
                start(furnace, player, Step.FEED, motion.held, motion.hand, false, false);
            }
        }
    }

    /** 炉被拆、卸载：停掉正在放的剪辑。 */
    static void removed(PillFurnaceBlockEntity furnace, ServerLevel level) {
        Motion motion = furnace.motion();
        if (motion != null) {
            cancel(furnace, level.getServer().getPlayerList().getPlayer(motion.player));
        }
    }

    private static boolean fire(PillFurnaceBlockEntity furnace, ServerLevel level, ServerPlayer player, Motion motion,
                                Cue cue) {
        switch (cue) {
            case LID_ASIDE -> furnace.lid(PillFurnaceBlock.Lid.aside(motion.side));
            case LID_AJAR -> {
                if (motion.lidOn) {
                    furnace.lid(furnace.roofed() ? PillFurnaceBlock.Lid.RAISED : PillFurnaceBlock.Lid.AJAR);
                }
            }
            case LID_SLIDE -> {
                if (furnace.lid() == PillFurnaceBlock.Lid.RAISED) {
                    furnace.lid(PillFurnaceBlock.Lid.aside(motion.side));
                }
            }
            case LID_BACK -> {
                if (motion.lidOn && furnace.lid() == PillFurnaceBlock.Lid.aside(motion.side)) {
                    furnace.lid(PillFurnaceBlock.Lid.RAISED);
                }
            }
            case LID_CLOSED -> {
                if (motion.lidOn || motion.step == Step.LID_CLOSE) {
                    furnace.lid(PillFurnaceBlock.Lid.CLOSED);
                }
            }
            case FIRE_PUSH -> firePush(furnace, level);
            case SETTLE -> {
                return settle(furnace, level, player, motion);
            }
        }
        return true;
    }

    /** 到事件刻结算；返回 false 表示这一下作废（手上的药换了），剪辑停。 */
    private static boolean settle(PillFurnaceBlockEntity furnace, ServerLevel level, ServerPlayer player,
                                  Motion motion) {
        switch (motion.step) {
            case FEED -> {
                ItemStack stack = player.getItemInHand(motion.hand);
                if (!ItemStack.isSameItemSameComponents(stack, motion.held)) {
                    return false;
                }
                BrewActionResult result = furnace.feed(player, stack);
                BrewTexts.sendOverlay(player, result.message());
                if (result.accepted()) {
                    stack.consume(1, player);
                    furnace.fedSound();
                }
            }
            case FIRE_WEN, LID_CLOSE -> BrewTexts.sendOverlay(player, furnace.advance(player));
            case PILL_TAKE -> BrewTexts.sendOverlay(player, furnace.openInto(player));
            case FAIL -> {
                if (furnace.furnace().isEmpty()) {
                    return true;
                }
                BrewTexts.sendOverlay(player, furnace.forceOpen(player));
                smokeBurst(furnace, level);
            }
            default -> {
                return true;
            }
        }
        furnace.setChanged();
        return true;
    }

    // ------------------------------------------------------------------ 起播、取消

    private static void start(PillFurnaceBlockEntity furnace, ServerPlayer player, Step step, ItemStack held,
                              InteractionHand hand, boolean thenFeed, boolean lidOn) {
        float rate = rate(player, step);
        Direction side = player.getDirection().getCounterClockWise();
        long now = player.level().getGameTime();
        furnace.motion(new Motion(player.getUUID(), step, now, rate, held, hand, side, thenFeed, lidOn));
        BUSY.put(player.getUUID(), furnace);
        lidClip(step, lidOn).ifPresent(clip -> furnace.playLid(clip, rate));
        ServerPlayerAnimations.play(player, step.clip(furnace.lidOverhead()), rate);
    }

    /** 整座放下的炉，这一段里盖怎么动；盖本来就不在炉口上，取丹、出渣时不碰它。 */
    private static Optional<PillFurnaceLid.Clip> lidClip(Step step, boolean lidOn) {
        return switch (step) {
            case LID_OPEN -> Optional.of(PillFurnaceLid.Clip.OPEN);
            case LID_CLOSE -> lidOn ? Optional.empty() : Optional.of(PillFurnaceLid.Clip.CLOSE);
            case PILL_TAKE -> lidOn ? Optional.of(PillFurnaceLid.Clip.TAKE) : Optional.empty();
            case FAIL -> lidOn ? Optional.of(PillFurnaceLid.Clip.FAIL) : Optional.empty();
            default -> Optional.empty();
        };
    }

    private static void cancel(PillFurnaceBlockEntity furnace, ServerPlayer player) {
        Motion motion = furnace.motion();
        furnace.motion(null);
        if (motion == null) {
            return;
        }
        BUSY.remove(motion.player);
        furnace.playLid(null, motion.rate);
        // 起播时盖着、中途提起或移开的盖：放回炉口，不能悬在半空。
        if (motion.lidOn && (motion.step == Step.PILL_TAKE || motion.step == Step.FAIL)) {
            furnace.lid(PillFurnaceBlock.Lid.CLOSED);
        }
        if (player != null) {
            ServerPlayerAnimations.stop(player, motion.step.clip(furnace.lidOverhead()));
        }
    }

    private static boolean busy(PillFurnaceBlockEntity furnace, ServerPlayer player) {
        return furnace.motion() != null || busyElsewhere(player);
    }

    /** 这人是不是正在某座炉上做着一段（炉上记的还是他才算）。 */
    private static boolean busyElsewhere(ServerPlayer player) {
        PillFurnaceBlockEntity other = BUSY.get(player.getUUID());
        if (other == null) {
            return false;
        }
        Motion motion = other.motion();
        if (other.isRemoved() || motion == null || !motion.player.equals(player.getUUID())) {
            BUSY.remove(player.getUUID());
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ 身体、表现

    /** 剪辑速度：臂上的动作看攻速倍率，要扎马步的取臂和腿的平均；最快原速，最慢 {@link #SLOWEST}。 */
    static float rate(ServerPlayer player, Step step) {
        double arm = tempo(player, Attributes.ATTACK_SPEED);
        double scale = step.legs ? (arm + tempo(player, Attributes.MOVEMENT_SPEED)) / 2 : arm;
        return (float) Math.max(SLOWEST, Math.min(1.0, scale));
    }

    private static double tempo(ServerPlayer player, Holder<Attribute> type) {
        // Human 把人体动作速度投成 ADD_MULTIPLIED_TOTAL 修饰（倍率 - 1）；没有这个修饰就是常人。
        var attribute = player.getAttribute(type);
        AttributeModifier modifier = attribute == null ? null : attribute.getModifier(BODY_TEMPO);
        return modifier == null ? 1.0 : 1.0 + modifier.amount();
    }

    private static double distance(PillFurnaceBlockEntity furnace, ServerPlayer player) {
        return player.position().distanceTo(furnace.workPoint());
    }

    private static void firePush(PillFurnaceBlockEntity furnace, ServerLevel level) {
        BlockPos pos = furnace.getBlockPos();
        double y = pos.getY() - furnace.seatDrop() + BASE_HEIGHT;
        for (Vec3 fire : furnace.firePoints()) {
            level.sendParticles(ParticleTypes.FLAME, fire.x, fire.y, fire.z, 6, 0.18, 0.04, 0.18, 0.02);
        }
        if (furnace.firePoints().isEmpty()) {
            level.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, y, pos.getZ() + 0.5, 12, 0.18, 0.04, 0.18,
                    0.02);
        }
        level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 0.35F, 1.4F);
    }

    private static void smokeBurst(PillFurnaceBlockEntity furnace, ServerLevel level) {
        Vec3 mouth = furnace.doorPoint().orElseGet(() -> Vec3.atBottomCenterOf(furnace.getBlockPos())
                .add(0, MOUTH_HEIGHT - furnace.seatDrop(), 0));
        level.sendParticles(ParticleTypes.LARGE_SMOKE, mouth.x, mouth.y, mouth.z, 10, 0.15, 0.1, 0.15, 0.03);
    }
}
