package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.PillFurnaceBlockEntity.MouthFire;
import dev.kizuna.meridian.brewing.fabric.alchemy.HumanPillGrowth;
import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import dev.kizuna.meridian.brewing.server.BrewActionResult;
import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillGrowth;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import dev.kizuna.meridian.brewing.server.alchemy.PillSource;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import dev.kizuna.meridian.brewing.server.alchemy.PillKeeperPlan;
import net.minecraft.world.Container;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 丹炉炉心坐在魂火营火上，用测试数据包里的速成丹方 test_quick（文火 2 秒、武火 4 秒、温养 3 秒、不耗元）走完一炉。
 */
public final class PillFurnaceGameTest {
    private static final String RECIPE = "test_quick";
    private static final BlockPos FIRE = new BlockPos(1, 1, 1);
    private static final BlockPos CORE = FIRE.above();
    private static final BlockPos STORES = FIRE.west();
    private static final BlockPos PILL_BOX = FIRE.east();
    private static final int INTO_STRONG_FIRE = 60;
    private static final int STRONG_FIRE_DONE = 90;
    private static final int TEMPERING_DONE = 90;
    private static final int TIMEOUT = 400;
    private static final int SUPERIOR_YIELD = 3;
    /** 剪辑原速时的事件刻（PA 资源契约）：身体只会让它更晚，不会更早。 */
    private static final int LID_ASIDE_TICK = 17;
    private static final int LID_OPEN_TICKS = 30;
    private static final int FEED_TICK = 14;
    private static final int FIRE_WEN_TICK = 27;
    private static final int WALK_AWAY_AFTER = 5;
    private static final double WALK_AWAY_UP = 7;
    private static final int PLAYER_BATCH_TICKS = 800;

    @GameTest(maxTicks = TIMEOUT)
    public void carefulBatchGivesSuperiorPills(GameTestHelper context) {
        // 主药投齐起火，武火里按时窗投辅药、引药，封炉温养，开炉得极品丹三颗。
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = build(context);

        context.assertTrue(core.feed(player, new ItemStack(Items.KELP)).accepted(), "第一味主药没收");
        BrewActionResult again = core.feed(player, new ItemStack(Items.KELP));
        context.assertFalse(again.accepted(), "同一味主药收了两次");
        context.assertFalse(core.feed(player, new ItemStack(Items.DIRT)).accepted(), "丹方外的东西也收了");
        context.assertTrue(core.feed(player, new ItemStack(Items.BONE_MEAL)).accepted(), "第二味主药没收");
        context.assertFalse(lit(context), "没起火炉子就显示在烧");
        core.advance(player);
        context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "起火后不在文火：" + state(core));
        context.assertTrue(lit(context), "起火后炉子不显示在烧");

        context.runAfterDelay(INTO_STRONG_FIRE, () -> {
            context.assertTrue(state(core) == PillFurnace.State.STRONG_FIRE, "该进武火了：" + state(core));
            context.assertTrue(core.feed(player, new ItemStack(Items.GLOW_BERRIES)).accepted(), "武火里辅药没收");
            context.assertTrue(core.feed(player, new ItemStack(Items.GLOWSTONE_DUST)).accepted(), "武火里引药没收");
            assertSaveRoundTrips(context, core);
            context.runAfterDelay(STRONG_FIRE_DONE, () -> {
                context.assertTrue(state(core) == PillFurnace.State.AWAITING_SEAL, "武火走完该等封炉：" + state(core));
                core.advance(player);
                context.assertTrue(state(core) == PillFurnace.State.TEMPERING, "封炉后不在温养：" + state(core));
                context.runAfterDelay(TEMPERING_DONE, () -> {
                    context.assertTrue(state(core) == PillFurnace.State.READY, "温养走完该能开炉：" + state(core));
                    core.advance(player);
                    context.assertTrue(core.furnace().isEmpty(), "开炉后炉里还留着这一炉");
                    context.assertFalse(lit(context), "开炉出丹后炉子还显示在烧");
                    List<ItemStack> pills = drops(context);
                    context.assertTrue(pills.size() == 1 && pills.getFirst().is(AlchemyRegistry.PILL),
                            "开炉掉出来的不是一堆丹：" + pills);
                    ItemStack pill = pills.getFirst();
                    context.assertTrue(pill.getCount() == SUPERIOR_YIELD, "极品该出三颗：" + pill.getCount());
                    context.assertTrue(RECIPE.equals(pill.get(AlchemyRegistry.PILL_RECIPE)), "丹上没记丹方");
                    context.assertTrue(BrewItemStacks.quality(pill) == BrewQuality.SUPERIOR,
                            "品质不对：" + BrewItemStacks.quality(pill));
                    BrewingTestPlayers.close(player);
                    context.succeed();
                });
            });
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void survivalPlayerCraftsPlacesAndRefines(GameTestHelper context) {
        // 生存玩家从头走一遍：工作台合出炉心，点着的灵魂营火上放下，炉子认得火，炼出三颗丹，挖掉还能收回来。
        ItemStack made = CraftingBench.craft(context, AlchemyRegistry.PILL_FURNACE.asItem(),
                List.of("CBC", "B B", "CBC"), Map.of('C', CraftingBench.vanilla("copper_block"), 'B', Items.BRICKS));
        context.setBlock(FIRE, Blocks.SOUL_CAMPFIRE);
        ServerPlayer player = BrewingTestPlayers.create(context);
        // 假玩家一直算创造模式，放下不扣物品；按生存算。
        player.getAbilities().instabuild = false;
        learn(player);
        BlockPos fire = context.absolutePos(FIRE);
        player.setPos(Vec3.atBottomCenterOf(fire.south(2)));
        player.setItemInHand(InteractionHand.MAIN_HAND, made);
        made.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(fire), Direction.UP, fire, false)));
        context.assertBlockPresent(AlchemyRegistry.PILL_FURNACE, CORE);
        context.assertTrue(player.getMainHandItem().isEmpty(), "放下以后炉心还在手里");
        PillFurnaceBlockEntity core = context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
        context.assertTrue(core.feed(player, new ItemStack(Items.KELP)).accepted(), "第一味主药没收");
        context.assertTrue(core.feed(player, new ItemStack(Items.BONE_MEAL)).accepted(), "第二味主药没收");
        core.advance(player);
        context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "放好的炉子起不了火：" + state(core));
        context.runAfterDelay(INTO_STRONG_FIRE, () -> {
            context.assertTrue(core.feed(player, new ItemStack(Items.GLOW_BERRIES)).accepted(), "武火里辅药没收");
            context.assertTrue(core.feed(player, new ItemStack(Items.GLOWSTONE_DUST)).accepted(), "武火里引药没收");
        });
        context.runAfterDelay(INTO_STRONG_FIRE + STRONG_FIRE_DONE, () -> core.advance(player));
        context.runAfterDelay(INTO_STRONG_FIRE + STRONG_FIRE_DONE + TEMPERING_DONE, () -> {
            core.advance(player);
            int pills = drops(context).stream().filter(stack -> stack.is(AlchemyRegistry.PILL))
                    .mapToInt(ItemStack::getCount).sum();
            context.assertTrue(pills == SUPERIOR_YIELD, "该炼出三颗丹：" + pills);
            context.getLevel().destroyBlock(context.absolutePos(CORE), true);
            context.assertTrue(drops(context).stream().anyMatch(stack ->
                    stack.is(AlchemyRegistry.PILL_FURNACE.asItem())), "挖掉炉子没掉出来：" + drops(context));
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void wrongFireRefusesAndEarlyOpeningGivesDross(GameTestHelper context) {
        // 普通营火是阳火，速成丹方要魂火：不起火。换上魂火起火后潜行开炉，只出一块丹渣，不炸。
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        context.setBlock(FIRE, Blocks.CAMPFIRE);
        context.setBlock(CORE, AlchemyRegistry.PILL_FURNACE);
        PillFurnaceBlockEntity core = context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
        core.feed(player, new ItemStack(Items.KELP));
        core.feed(player, new ItemStack(Items.BONE_MEAL));
        core.advance(player);
        context.assertTrue(core.furnace().isEmpty(), "阳火也起了魂火丹方");
        context.assertTrue(core.loosePrimaries().size() == 2, "没起成火，主药该还在炉里");
        context.assertFalse(lit(context), "没起成火炉子就显示在烧");

        context.setBlock(FIRE, Blocks.SOUL_CAMPFIRE);
        core.advance(player);
        context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "换魂火后该能起火：" + state(core));
        core.forceOpen(player);
        List<ItemStack> drops = drops(context);
        context.assertTrue(drops.size() == 1 && drops.getFirst().is(AlchemyRegistry.PILL_DROSS),
                "提前开炉该只出丹渣：" + drops);
        context.assertTrue(context.getBlockState(CORE).is(AlchemyRegistry.PILL_FURNACE), "丹炉不该被炸掉");
        context.assertFalse(lit(context), "出丹渣后炉子还显示在烧");
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    // ------------------------------------------------------------------ 玩家右键：起播动作，到事件刻才结算

    @GameTest(maxTicks = TIMEOUT)
    public void playerFeedLiftsLidThenFeedsOnClipEvents(GameTestHelper context) {
        // 盖着时手拿主药右键：先掀盖（第 17 刻盖放到人的左手边），接着投药（第 14 刻药进炉，手上这时才少一个）。
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = build(context);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.KELP, 3));
        long start = context.getTick();
        core.useItem(player, InteractionHand.MAIN_HAND);
        context.assertTrue(step(core) == PillFurnaceMotions.Step.LID_OPEN, "盖着时投药该先掀盖：" + step(core));
        context.assertTrue(core.loosePrimaries().isEmpty() && player.getMainHandItem().getCount() == 3,
                "右键当下就结算了");
        PillFurnaceBlock.Lid left = PillFurnaceBlock.Lid.aside(player.getDirection().getCounterClockWise());
        long[] asideAt = {-1};
        long[] fedAt = {-1};
        context.onEachTick(() -> {
            long now = context.getTick();
            if (asideAt[0] < 0 && core.lid() == left) {
                asideAt[0] = now;
            }
            if (fedAt[0] < 0 && !core.loosePrimaries().isEmpty()) {
                fedAt[0] = now;
                context.assertTrue(player.getMainHandItem().getCount() == 2, "药进炉了手上没少");
            }
            if (fedAt[0] < 0 || core.motion() != null) {
                return;
            }
            context.assertTrue(asideAt[0] >= 0, "盖没放到人的左手边（" + left + "）：" + core.lid());
            context.assertTrue(asideAt[0] - start >= LID_ASIDE_TICK, "盖放早了：第 " + (asideAt[0] - start) + " 刻");
            context.assertTrue(fedAt[0] - start >= LID_OPEN_TICKS + FEED_TICK, "药投早了：第 " + (fedAt[0] - start) + " 刻");
            context.assertTrue(alchemyPlays(player).equals(List.of("alchemy_lid_open", "alchemy_feed")),
                    "播的段不对：" + alchemyPlays(player));
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void refusedOrAbandonedFeedSettlesNothing(GameTestHelper context) {
        // 丹方外的东西不起播；投药投到一半人走开（升到七格外），剪辑停，药不进炉、手上不少。
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = build(context);
        core.lid(PillFurnaceBlock.Lid.WEST);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT));
        core.useItem(player, InteractionHand.MAIN_HAND);
        context.assertTrue(core.motion() == null && alchemyPlays(player).isEmpty(), "丹方外的东西也起播了");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.KELP, 3));
        core.useItem(player, InteractionHand.MAIN_HAND);
        context.assertTrue(step(core) == PillFurnaceMotions.Step.FEED, "盖已掀开该直接投药：" + step(core));
        context.runAfterDelay(WALK_AWAY_AFTER, () -> player.setPos(player.getX(), player.getY() + WALK_AWAY_UP,
                player.getZ()));
        context.runAfterDelay(LID_OPEN_TICKS * 2, () -> {
            context.assertTrue(core.motion() == null, "人走了动作还挂着");
            context.assertTrue(core.loosePrimaries().isEmpty(), "人走了药还进了炉");
            context.assertTrue(player.getMainHandItem().getCount() == 3, "人走了手上的药少了");
            context.assertTrue(BrewingTestPlayers.playsAndStops(player, "alchemy_feed").equals(List.of(true, false)),
                    "投药那段没停：" + BrewingTestPlayers.playsAndStops(player, "alchemy_feed"));
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    @GameTest(maxTicks = PLAYER_BATCH_TICKS)
    public void playerBatchRunsOnClipsAndPillsGoToBackpack(GameTestHelper context) {
        // 玩家空手走完一炉：文火诀起火 → 进武火时自动播武火诀 → 封炉（盖合上）→ 开炉取丹（盖提起又放回，丹进背包）。
        // 辅药、引药直接投（投药那段上面测过）。
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = build(context);
        core.feed(player, new ItemStack(Items.KELP));
        core.feed(player, new ItemStack(Items.BONE_MEAL));
        core.lid(PillFurnaceBlock.Lid.WEST);
        long start = context.getTick();
        core.useEmptyHand(player);
        context.assertTrue(step(core) == PillFurnaceMotions.Step.FIRE_WEN, "空手起火该播文火诀：" + step(core));
        context.assertTrue(core.furnace().isEmpty(), "右键当下就起了火");
        var seen = new Object() {
            long ignitedAt = -1;
            boolean accessories;
            boolean sealClicked;
            boolean takeClicked;
            boolean ajar;
        };
        context.onEachTick(() -> {
            long now = context.getTick();
            PillFurnace.State state = state(core);
            if (seen.ignitedAt < 0 && state != null) {
                seen.ignitedAt = now;
                context.assertTrue(now - start >= FIRE_WEN_TICK, "起火早了：第 " + (now - start) + " 刻");
            }
            if (state == PillFurnace.State.STRONG_FIRE && !seen.accessories) {
                context.assertTrue(core.feed(player, new ItemStack(Items.GLOW_BERRIES)).accepted(), "武火里辅药没收");
                context.assertTrue(core.feed(player, new ItemStack(Items.GLOWSTONE_DUST)).accepted(), "武火里引药没收");
                seen.accessories = true;
            }
            if (state == PillFurnace.State.AWAITING_SEAL && !seen.sealClicked && core.motion() == null) {
                core.useEmptyHand(player);
                context.assertTrue(step(core) == PillFurnaceMotions.Step.LID_CLOSE, "封炉该播封炉：" + step(core));
                seen.sealClicked = true;
            }
            if (state == PillFurnace.State.TEMPERING) {
                context.assertTrue(core.lid() == PillFurnaceBlock.Lid.CLOSED, "封了炉盖没合上：" + core.lid());
            }
            if (state == PillFurnace.State.READY && !seen.takeClicked && core.motion() == null) {
                core.useEmptyHand(player);
                context.assertTrue(step(core) == PillFurnaceMotions.Step.PILL_TAKE, "开炉该播取丹：" + step(core));
                seen.takeClicked = true;
            }
            seen.ajar |= core.lid() == PillFurnaceBlock.Lid.AJAR;
            if (!seen.takeClicked || core.motion() != null) {
                return;
            }
            context.assertTrue(core.furnace().isEmpty(), "取丹那段放完了炉里还留着这一炉");
            context.assertTrue(seen.ajar, "开炉时盖没提起来");
            context.assertTrue(core.lid() == PillFurnaceBlock.Lid.CLOSED, "取完丹盖没放回：" + core.lid());
            context.assertTrue(drops(context).isEmpty(), "丹该进背包，不该掉在炉前：" + drops(context));
            int pills = player.getInventory().countItem(AlchemyRegistry.PILL);
            context.assertTrue(pills == SUPERIOR_YIELD, "背包里该有三颗丹：" + pills);
            context.assertTrue(alchemyPlays(player).equals(List.of("alchemy_fire_seal_wen", "alchemy_fire_seal_wu",
                    "alchemy_lid_close", "alchemy_pill_take")), "播的段不对：" + alchemyPlays(player));
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    private static PillFurnaceMotions.Step step(PillFurnaceBlockEntity core) {
        return core.motion() == null ? null : core.motion().step;
    }

    private static List<String> alchemyPlays(ServerPlayer player) {
        return BrewingTestPlayers.animations(player).stream()
                .filter(sent -> sent.play() && sent.animationId().startsWith("alchemy_"))
                .map(BrewingTestPlayers.AnimationSent::animationId)
                .toList();
    }

    @GameTest
    public void clayFurnaceWorksFromAllFourSides(GameTestHelper context) {
        // 炉子朝哪边、人站哪边都能掀盖；盖只搁在火口左右的泥托上，搁得到左手边就搁左手边，也不搁在人和炉子中间。
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = build(context);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.KELP, 3));
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            context.getLevel().setBlockAndUpdate(core.getBlockPos(),
                    core.getBlockState().setValue(PillFurnaceBlock.FACING, facing));
            for (Direction look : Direction.Plane.HORIZONTAL) {
                String where = "炉子朝 " + facing + "、人朝 " + look;
                Vec3 at = Vec3.atBottomCenterOf(core.getBlockPos().relative(look.getOpposite()));
                player.snapTo(at.x, at.y, at.z, look.toYRot(), 0);
                core.useItem(player, InteractionHand.MAIN_HAND);
                context.assertTrue(step(core) == PillFurnaceMotions.Step.LID_OPEN, where + "，没掀盖：" + step(core));
                Direction side = core.lidSide(player);
                context.assertTrue(side.getAxis() != facing.getAxis(), where + "，盖搁到没有泥托的 " + side);
                context.assertTrue(side != look.getOpposite(), where + "，盖搁在人和炉子中间");
                if (look.getAxis() == facing.getAxis()) {
                    context.assertTrue(side == look.getCounterClockWise(), where + "，盖没搁在左手边：" + side);
                }
                PillFurnaceMotions.removed(core, context.getLevel());
            }
        }
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void mouthFireFollowsTheFireBelow(GameTestHelper context) {
        // 火口跟着底下的火亮暗、分大小，和炼不炼丹无关；从头到尾没投过药。
        context.setBlock(CORE, AlchemyRegistry.PILL_FURNACE);
        PillFurnaceBlockEntity core = context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
        context.startSequence()
                .thenExecuteAfter(2, () -> assertMouth(context, core, MouthFire.NONE, "底下是空的"))
                .thenExecute(() -> context.setBlock(FIRE, Blocks.CAMPFIRE.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.CampfireBlock.LIT, false)))
                .thenExecuteAfter(2, () -> assertMouth(context, core, MouthFire.NONE, "营火没点"))
                .thenExecute(() -> context.setBlock(FIRE, Blocks.CAMPFIRE))
                .thenExecuteAfter(2, () -> assertMouth(context, core, MouthFire.SUN_BIG, "营火"))
                .thenExecute(() -> context.setBlock(FIRE, Blocks.SOUL_CAMPFIRE))
                .thenExecuteAfter(2, () -> assertMouth(context, core, MouthFire.SOUL_BIG, "灵魂营火"))
                .thenExecute(() -> context.setBlock(FIRE, BrewingBlocks.IRON_BRAZIER))
                .thenExecuteAfter(2, () -> assertMouth(context, core, MouthFire.NONE, "空火盆"))
                .thenExecute(() -> addCoal(context, 1))
                .thenExecuteAfter(2, () -> assertMouth(context, core, MouthFire.SUN_SMALL, "火盆一档"))
                .thenExecute(() -> addCoal(context, 2))
                .thenExecuteAfter(2, () -> assertMouth(context, core, MouthFire.SUN_BIG, "火盆三档"))
                .thenExecute(() -> context.assertFalse(lit(context), "没炼丹炉子却显示在烧"))
                .thenSucceed();
    }

    private static void addCoal(GameTestHelper context, int pieces) {
        // 一块煤加一档。
        BrewFireBlockEntity fire = context.getBlockEntity(FIRE, BrewFireBlockEntity.class);
        for (int i = 0; i < pieces; i++) {
            fire.fire().addFuel("minecraft:coal");
        }
    }

    private static void assertMouth(GameTestHelper context, PillFurnaceBlockEntity core,
                                    MouthFire expected, String when) {
        // 发给客户端的那一份也要是这个数。
        context.assertTrue(core.mouthFire() == expected, when + "，火口该是 " + expected + "，实际 " + core.mouthFire());
        int sent = core.getUpdateTag(context.getLevel().registryAccess()).getIntOr("mouth_fire", -1);
        context.assertTrue(sent == expected.ordinal(), when + "，发给客户端的是 " + sent);
    }

    @GameTest
    public void furnaceSinksOntoWhateverFireIsBelow(GameTestHelper context) {
        // 炉座只管样子：底下换营火、铁火盆、铁灶，炉子跟着下沉到对应的横架高度；拆掉火源就回到平地。
        context.setBlock(CORE, AlchemyRegistry.PILL_FURNACE);
        assertSeat(context, PillFurnaceBlock.Seat.GROUND, "底下是空的");
        context.setBlock(FIRE, Blocks.CAMPFIRE);
        assertSeat(context, PillFurnaceBlock.Seat.CAMPFIRE, "底下放了营火");
        context.setBlock(FIRE, BrewingBlocks.IRON_BRAZIER);
        assertSeat(context, PillFurnaceBlock.Seat.BRAZIER, "底下换成铁火盆");
        context.setBlock(FIRE, BrewingBlocks.IRON_STOVE);
        assertSeat(context, PillFurnaceBlock.Seat.STOVE, "底下换成铁灶");
        context.setBlock(FIRE, Blocks.AIR);
        assertSeat(context, PillFurnaceBlock.Seat.GROUND, "拆掉铁灶");
        // 直接放到火盆上（不走玩家放置）也要认出来。
        context.setBlock(CORE, Blocks.AIR);
        context.setBlock(FIRE, BrewingBlocks.IRON_BRAZIER);
        context.setBlock(CORE, AlchemyRegistry.PILL_FURNACE);
        assertSeat(context, PillFurnaceBlock.Seat.BRAZIER, "直接放在铁火盆上");
        context.succeed();
    }

    private static void assertSeat(GameTestHelper context, PillFurnaceBlock.Seat expected, String when) {
        PillFurnaceBlock.Seat seat = context.getBlockState(CORE).getValue(PillFurnaceBlock.SEAT);
        context.assertTrue(seat == expected, when + "，炉座该是 " + expected + "，实际 " + seat);
    }

    @GameTest(maxTicks = TIMEOUT)
    public void eatingPillGrowsBodyAndToxinDullsTheNext(GameTestHelper context) {
        // 第一颗足量长进成长账、挂一级火毒；丹毒未散再吃一颗（走物品吃完的路子，扣一颗），成长按再服折数打折、火毒升到二级。
        // 认不出丹方的丹吃不下去，也不扣。
        ServerPlayer player = BrewingTestPlayers.create(context);
        PillRecipe recipe = PillRecipes.find(context.getLevel().getServer(), RECIPE).orElseThrow();
        PillGrowth growth = recipe.growth().getFirst();
        var fireToxin = BrewingEffects.status(BrewKind.FIRE_ELIXIR);

        context.assertTrue(PillEating.eat(player, PillItem.create(RECIPE, BrewQuality.COMMON, 1)), "第一颗没吃下去");
        double first = granted(player, recipe, growth);
        context.assertTrue(Math.abs(first - growth.amount()) < 1e-9, "第一颗该足量长：" + first);
        context.assertTrue(BrewElixirs.level(player, fireToxin) == 1, "第一颗该挂一级火毒");

        ItemStack stack = PillItem.create(RECIPE, BrewQuality.COMMON, 2);
        ItemStack left = stack.finishUsingItem(context.getLevel(), player);
        context.assertTrue(left.getCount() == 1, "吃完一颗该扣一颗：" + left.getCount());
        double second = granted(player, recipe, growth) - first;
        double factor = BrewElixirs.settings().toxinFactor(1);
        context.assertTrue(Math.abs(second - growth.amount() * factor) < 1e-9,
                "丹毒未散该按 " + factor + " 打折：" + second);
        context.assertTrue(BrewElixirs.level(player, fireToxin) == 2, "第二颗该把火毒升到二级");

        ItemStack stranger = PillItem.create("no_such_recipe", BrewQuality.COMMON, 1);
        context.assertTrue(stranger.finishUsingItem(context.getLevel(), player).getCount() == 1,
                "认不出丹方的丹不该被吃掉");
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    private static double granted(ServerPlayer player, PillRecipe recipe, PillGrowth growth) {
        var body = BrewBodyHost.observe(player).found().orElseThrow().body();
        return HumanPillGrowth.INSTANCE.granted(body, growth.target(), recipe.growthSourceId());
    }

    @GameTest(maxTicks = TIMEOUT)
    public void keeperTendsBatchIntoPillBox(GameTestHelper context) {
        // 人投主药起火；之后守炉规则从药箱取辅药、引药按时窗投，封炉，温养满开炉，丹进铜丹盒。没有傀儡画面，直调规则。
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = build(context);
        context.setBlock(STORES, Blocks.CHEST);
        context.setBlock(PILL_BOX, Blocks.COPPER_CHEST.weathering().unaffected());
        Container stores = (Container) context.getBlockEntity(STORES, net.minecraft.world.level.block.entity.BlockEntity.class);
        Container box = (Container) context.getBlockEntity(PILL_BOX, net.minecraft.world.level.block.entity.BlockEntity.class);
        stores.setItem(0, new ItemStack(Items.GLOWSTONE_DUST, 2));
        stores.setItem(1, new ItemStack(Items.GLOW_BERRIES, 2));
        core.feed(player, new ItemStack(Items.KELP));
        core.feed(player, new ItemStack(Items.BONE_MEAL));
        core.advance(player);
        context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "人起火没起来：" + state(core));
        List<PillKeeperPlan.Step> done = new ArrayList<>();
        context.onEachTick(() -> {
            if (context.getTick() % 20 == 10) {
                PillKeeperPlan.Step step = PillFurnaceKeeper.tend(core, stores, box);
                if (step != PillKeeperPlan.Step.WAIT) {
                    done.add(step);
                }
            }
        });
        context.succeedWhen(() -> {
            context.assertTrue(done.contains(PillKeeperPlan.Step.OPEN), "还没开炉：" + done);
            context.assertTrue(done.equals(List.of(PillKeeperPlan.Step.FEED_ACCESSORY, PillKeeperPlan.Step.FEED_CATALYST,
                    PillKeeperPlan.Step.SEAL, PillKeeperPlan.Step.OPEN)), "守炉顺序不对：" + done);
            ItemStack pills = box.getItem(0);
            context.assertTrue(pills.is(AlchemyRegistry.PILL) && RECIPE.equals(pills.get(AlchemyRegistry.PILL_RECIPE)),
                    "丹盒里不是这一炉的丹：" + pills);
            context.assertTrue(stores.getItem(0).getCount() == 1 && stores.getItem(1).getCount() == 1,
                    "辅药、引药该各取一份");
            context.assertTrue(drops(context).isEmpty(), "守炉开炉不该把丹掉在地上");
            context.assertFalse(lit(context), "开炉后炉子还显示在烧");
            BrewingTestPlayers.close(player);
        });
    }

    @GameTest(maxTicks = TIMEOUT)
    public void scrollTeachesFormulaOnce(GameTestHelper context) {
        // 读一张丹方记进身体，纸不消耗；再读只说已会；认不出的丹方不写身体。
        ServerPlayer player = BrewingTestPlayers.create(context);
        ItemStack scroll = PillScrollItem.stack(RECIPE);
        context.assertTrue(known(player).isEmpty(), "新身体就会丹方");
        String first = PillScrollItem.read(player, scroll).getContents().toString();
        context.assertTrue(first.contains("scroll.learned"), "第一次读没学会：" + first);
        context.assertTrue(known(player).equals(java.util.Set.of(RECIPE)), "账本里没记上：" + known(player));
        String again = PillScrollItem.read(player, scroll).getContents().toString();
        context.assertTrue(again.contains("scroll.already_known"), "再读该说已会：" + again);
        String blank = PillScrollItem.read(player, PillScrollItem.stack("no_such_pill")).getContents().toString();
        context.assertTrue(blank.contains("scroll.illegible"), "认不出的丹方该说字迹残缺：" + blank);
        context.assertTrue(known(player).equals(java.util.Set.of(RECIPE)), "认不出的丹方也写进了账本");
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(maxTicks = TIMEOUT)
    public void strongholdLibraryHoldsFormulas(GameTestHelper context) {
        // 要塞图书馆箱子按配置几率出一张丹方；抽两百次总该见到，且每张都记着本仓的丹方。
        ServerLevel level = context.getLevel();
        var table = level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(Registries.LOOT_TABLE,
                Identifier.withDefaultNamespace("chests/stronghold_library")));
        var params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, context.absoluteVec(net.minecraft.world.phys.Vec3.ZERO))
                .create(LootContextParamSets.CHEST);
        int scrolls = 0;
        for (long seed = 0; seed < 200; seed++) {
            for (ItemStack stack : table.getRandomItems(params, seed)) {
                if (stack.is(AlchemyRegistry.PILL_SCROLL)) {
                    scrolls++;
                    String id = stack.get(AlchemyRegistry.PILL_RECIPE);
                    context.assertTrue(PillLoot.recipes(level.getServer(), PillSource.STRONGHOLD_LIBRARY).contains(id), "箱子里的丹方不认得：" + id);
                }
            }
        }
        context.assertTrue(scrolls > 0, "两百个要塞图书馆箱子一张丹方也没有");
        context.succeed();
    }

    private static java.util.SortedSet<String> known(ServerPlayer player) {
        return PillKnowledge.read(BrewBodyHost.observe(player).found().orElseThrow().body());
    }

    private static boolean lit(GameTestHelper context) {
        return context.getBlockState(CORE).getValue(PillFurnaceBlock.LIT);
    }

    private static PillFurnaceBlockEntity build(GameTestHelper context) {
        context.setBlock(FIRE, Blocks.SOUL_CAMPFIRE);
        context.setBlock(CORE, AlchemyRegistry.PILL_FURNACE);
        return context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
    }

    private static void learn(ServerPlayer player) {
        // 丹方羊皮纸还没做，直接把速成丹方写进身体进度。
        BrewBodyHost.Binding binding = BrewBodyHost.observe(player).found().orElseThrow();
        var activity = BodyActivity.newBuilder();
        PillKnowledge.write(activity, List.of(RECIPE));
        BrewBodyHost.activity(binding, activity.build());
    }

    private static PillFurnace.State state(PillFurnaceBlockEntity core) {
        return core.furnace().map(PillFurnace::state).orElse(null);
    }

    private static List<ItemStack> drops(GameTestHelper context) {
        BlockPos absolute = context.absolutePos(CORE);
        return context.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(absolute).inflate(2)).stream()
                .map(ItemEntity::getItem).toList();
    }

    private static void assertSaveRoundTrips(GameTestHelper context, PillFurnaceBlockEntity core) {
        // 武火中途存一次档，读进一个新炉心再存，两份一样：投料、时机、温度都在。
        ServerLevel level = context.getLevel();
        CompoundTag saved = save(level, core);
        var fresh = new PillFurnaceBlockEntity(core.getBlockPos(), core.getBlockState());
        fresh.loadCustomOnly(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
        CompoundTag again = save(level, fresh);
        context.assertTrue(saved.equals(again), "存读一遍对不上：\n" + saved + "\n" + again);
        context.assertTrue(saved.getCompoundOrEmpty("batch").contains("accessory"), "存档里没有辅药");
    }

    private static CompoundTag save(ServerLevel level, PillFurnaceBlockEntity entity) {
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        entity.saveCustomOnly(output);
        return output.buildResult();
    }
}
