package dev.kizuna.meridian.brewing.fabric;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;

import com.mojang.logging.LogUtils;
import dev.kizuna.meridian.brewing.fabric.climb.CopperClimb;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * 三阶丹炉（角色格 pill-v1-lv3-auto）：认炉只看功能格和傀儡爬的墙面，外墙换什么方块都认；一只铜傀儡守完一整炉。
 * 炉体用测试夹具按角色格临时摆方块（不是 Agent 搭的样子，只为验规则），不进任何结构文件。
 * 每个用例单独一个测试环境：成形的炉按 32 格搜箱盒招工，同批的场地会互相抢傀儡。
 */
public final class PillKeeperGameTest {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String RECIPE = "test_keeper";
    /** 炉心在场地里的位置：7×7×7 的炉体从 (4,1,4) 摆到 (10,7,10)，南面留出傀儡和人站的地方。 */
    private static final BlockPos CORE = new BlockPos(7, 4, 9);
    private static final int YARD = 21;
    private static final int FORM_TICKS = 25;
    private static final int BATCH_TICKS = 4_800;
    private static final double GAP_TOLERANCE = 0.02;
    /** 普通搬运傀儡的场边箱子和出生点：在炉体南面，离丹盒、药箱都在它的搜箱范围里。 */
    private static final BlockPos CARRIER_SOURCE = new BlockPos(14, 1, 17);
    private static final BlockPos CARRIER_TARGET = new BlockPos(18, 1, 17);
    private static final BlockPos CARRIER_SPAWN = new BlockPos(16, 1, 14);
    /** 送完一趟以后再看的刻数：原版搬运傀儡两趟之间要歇一阵，这段时间够它再挑一次箱子。 */
    private static final int WATCH_AFTER_DELIVERY = 400;
    private static final int CARRIER_TICKS = 2_400;
    /** 第二座炉的炉心：炉体 (13,1,4)–(19,7,10)，和第一座并排，相隔两格，离第一座的傀儡远在 35 格招工范围里。 */
    private static final BlockPos SECOND_CORE = new BlockPos(16, 4, 9);
    /** 起火后看多久：守炉用例里傀儡第 222 刻前后挂上墙，看到挂墙再多看一段。 */
    private static final int BUSY_TICKS = 1_200;
    private static final int WATCH_AFTER_HANG = 100;
    /** 搬运傀儡场边的两只箱子离得远，搬一趟要走十几格，炉子在它半路上成形。 */
    private static final BlockPos HAUL_SOURCE = new BlockPos(1, 1, 18);
    private static final BlockPos HAUL_TARGET = new BlockPos(19, 1, 18);
    private static final BlockPos HAUL_SPAWN = new BlockPos(2, 1, 16);
    private static final int HAUL_STACK = 8;

    // ------------------------------------------------------------------ 认炉

    @GameTest(environment = "meridian_brewing_test:pill_keeper_form", structure = ARENA, maxTicks = 200)
    public void tierThreeFormIgnoresOuterBlocks(GameTestHelper context) {
        ground(context);
        build(context, 0, false, Blocks.STONE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.CAMPFIRE);
        BlockPos core = context.absolutePos(CORE);
        ServerLevel level = context.getLevel();
        var formed = PillFurnaceForm.match(level, core);
        context.assertTrue(formed.isPresent(), "石砖外墙的三阶炉没认出来："
                + PillFurnaceForm.firstProblem(PillFurnaceForm.THIRD_TIER, level, core, Direction.SOUTH));

        // 外墙、炉盖整个换掉（铜块、苔石、木板混着用），功能格不动：照样认。
        int index = 0;
        Block[] outer = {Blocks.CUT_COPPER.weathering().unaffected(), Blocks.MOSSY_COBBLESTONE, Blocks.OAK_PLANKS,
                Blocks.POLISHED_BLACKSTONE};
        for (var entry : PillFurnaceForm.fixture(PillFurnaceForm.THIRD_TIER, 0, false).entrySet()) {
            if (entry.getValue().equals("body") && !entry.getKey().equals(BlockPos.ZERO)
                    || entry.getValue().equals("lid")) {
                context.setBlock(CORE.offset(entry.getKey()), outer[index++ % outer.length]);
            }
        }
        context.assertTrue(PillFurnaceForm.match(level, core).isPresent(), "换了外墙方块就不认了："
                + PillFurnaceForm.firstProblem(PillFurnaceForm.THIRD_TIER, level, core, Direction.SOUTH));

        // 傀儡那一列被堵：不认。
        BlockPos column = CORE.south();
        context.setBlock(column, Blocks.LANTERN);
        context.assertFalse(PillFurnaceForm.match(level, core).isPresent(), "傀儡那一列堵了还认");
        context.setBlock(column, Blocks.AIR);

        // 傀儡爬的那面墙换成栅栏（不是实面）：不认。
        BlockPos climb = CORE.below();
        context.setBlock(climb, Blocks.OAK_FENCE);
        context.assertFalse(PillFurnaceForm.match(level, core).isPresent(), "爬墙那面不实还认");
        context.setBlock(climb, Blocks.CUT_COPPER.weathering().unaffected());

        // 炉膛格多塞一口火：不认。
        BlockPos hearth = PillFurnaceForm.fixture(PillFurnaceForm.THIRD_TIER, 0, false).entrySet().stream()
                .filter(entry -> entry.getValue().equals("hearth")).map(Map.Entry::getKey).findFirst().orElseThrow();
        context.setBlock(CORE.offset(hearth), Blocks.CAMPFIRE);
        context.assertFalse(PillFurnaceForm.match(level, core).isPresent(), "炉膛多塞了火还认");
        context.setBlock(CORE.offset(hearth), Blocks.STONE_BRICKS);
        context.assertTrue(PillFurnaceForm.match(level, core).isPresent(), "改回来以后不认了");
        context.succeed();
    }

    @GameTest(environment = "meridian_brewing_test:pill_keeper_form", structure = ARENA, maxTicks = 200)
    public void tierThreeFormTurnedAndMirrored(GameTestHelper context) {
        // 正面朝东、左右镜像（药箱丹盒对调）摆一座：也认，认出来的正面朝东，傀儡那一列在炉心东边。
        ground(context);
        build(context, 3, true, Blocks.BRICKS, Blocks.DARK_PRISMARINE, Blocks.CAMPFIRE);
        BlockPos core = context.absolutePos(CORE);
        var formed = PillFurnaceForm.match(context.getLevel(), core);
        context.assertTrue(formed.isPresent(), "转过、镜像的三阶炉没认出来");
        context.assertTrue(formed.orElseThrow().front() == Direction.EAST, "正面该朝东：" + formed.orElseThrow().front());
        context.assertTrue(formed.orElseThrow().column().contains(core.east()), "傀儡那一列不在炉心东边");
        context.succeed();
    }

    @GameTest(environment = "meridian_brewing_test:pill_keeper_form", structure = ARENA, maxTicks = 200)
    public void tierThreeTakesHeatFromHearthFires(GameTestHelper context) {
        // 炉心底下不坐火，热从炉底四口营火来：认出三阶后起得了火；火位换成魂火、阳火混着的不认火。
        ground(context);
        build(context, 0, false, Blocks.STONE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.SOUL_CAMPFIRE);
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
        context.runAfterDelay(FORM_TICKS, () -> {
            context.assertTrue(core.formed().isPresent(), "炉心一秒后还没认出三阶");
            context.assertTrue(core.formed().orElseThrow().tier() == PillFurnaceForm.THIRD_TIER, "三阶炉认成了别的阶");
            context.assertTrue(core.feed(player, new ItemStack(Items.DRIED_KELP)).accepted(), "主药没收");
            context.assertTrue(core.feed(player, new ItemStack(Items.WHEAT_SEEDS)).accepted(), "主药没收");
            core.advance(player);
            context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "三阶炉起不了火：" + state(core));
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    // ------------------------------------------------------------------ 傀儡守一炉

    @GameTest(environment = "meridian_brewing_test:pill_keeper_batch", structure = ARENA, maxTicks = BATCH_TICKS)
    public void golemKeepsWholeBatch(GameTestHelper context) {
        // 人投主药、起火；傀儡取辅药引药、爬到炉心前挂住，按时窗投药、封炉、开炉取丹，下来把丹放进丹盒。
        ground(context);
        build(context, 0, false, Blocks.STONE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.SOUL_CAMPFIRE);
        ServerLevel level = context.getLevel();
        clearStrayGolems(level, context.absolutePos(CORE));
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
        BlockPos stores = chest(context, "inputs");
        BlockPos pillBox = chest(context, "outputs");
        Container input = (Container) level.getBlockEntity(stores);
        input.setItem(0, new ItemStack(Items.GLOW_BERRIES, 2));
        input.setItem(1, new ItemStack(Items.GLOWSTONE_DUST, 2));
        CopperGolem golem = context.spawn(EntityTypes.COPPER_GOLEM, CORE.south(3).atY(1));
        List<String> trace = new ArrayList<>();
        double[] gap = {Double.NaN, Double.NaN, Double.NaN};
        context.runAfterDelay(FORM_TICKS, () -> {
            context.assertTrue(core.formed().isPresent(), "三阶炉没认出来");
            context.assertTrue(golem.getUUID().equals(core.keeper()), "傀儡没被这座炉招去");
            core.feed(player, new ItemStack(Items.DRIED_KELP));
            core.feed(player, new ItemStack(Items.WHEAT_SEEDS));
            core.advance(player);
            context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "起火后不在文火：" + state(core));
        });
        Vec3 wall = Vec3.atCenterOf(context.absolutePos(CORE)).relative(Direction.SOUTH, 0.5);
        context.onEachTick(() -> {
            var keeper = PillKeeperWorker.of(golem);
            String now = keeper.status() + "/" + (core.furnace().map(f -> f.state().name()).orElse("-"));
            if (trace.isEmpty() || !trace.getLast().endsWith(now)) {
                trace.add(context.getTick() + " " + now);
            }
            int slot = switch (keeper.action()) {
                case FEED -> 0;
                case SEAL -> 1;
                case TAKE -> 2;
                case NONE -> -1;
            };
            if (slot >= 0 && Double.isNaN(gap[slot])) {
                context.assertTrue(CopperClimb.of(golem).hanging(), "做动作时没挂在墙上：" + keeper.action());
                gap[slot] = golem.getZ() - wall.z;
            }
        });
        context.succeedWhen(() -> {
            int pills = count(level, pillBox, AlchemyRegistry.PILL);
            context.assertTrue(pills > 0, "丹盒里还没有丹；时间线 "
                    + String.join(" | ", trace.subList(Math.max(0, trace.size() - 12), trace.size())));
            var keeper = PillKeeperWorker.of(golem);
            context.assertTrue(keeper.task() == PillKeeperWorker.Task.IDLE && keeper.basket().isEmpty(),
                    "傀儡还没送完：" + keeper.status());
            context.assertTrue(golem.onGround() && !CopperClimb.of(golem).active(), "傀儡还没回到地面");
            context.assertTrue(core.furnace().isEmpty(), "炉里还留着这一炉");
            context.assertTrue(count(level, stores, Items.GLOW_BERRIES) == 1
                    && count(level, stores, Items.GLOWSTONE_DUST) == 1, "辅药、引药不是各投了一份");
            for (int i = 0; i < gap.length; i++) {
                context.assertTrue(Math.abs(gap[i] - PillKeeperWorker.WORK_GAP) < GAP_TOLERANCE,
                        "第 " + i + " 段动作离墙 " + gap[i] + "，该是 " + PillKeeperWorker.WORK_GAP);
            }
            ItemStack pill = first(level, pillBox, AlchemyRegistry.PILL);
            context.assertTrue(RECIPE.equals(pill.get(AlchemyRegistry.PILL_RECIPE)), "丹上没记丹方");
            LOGGER.info("守丹炉时间线：{}", String.join(" | ", trace));
            BrewingTestPlayers.close(player);
        });
    }

    // ------------------------------------------------------------------ 别的傀儡不碰炉子的箱子

    @GameTest(environment = "meridian_brewing_test:pill_keeper_carrier", structure = ARENA, maxTicks = CARRIER_TICKS)
    public void carrierGolemLeavesFurnaceBoxesAlone(GameTestHelper context) {
        // 炉子招了守炉傀儡以后，旁边再放一只普通搬运傀儡。丹盒（铜箱）里放丹，药箱换成铜箱放药；
        // 场边另有一只铜箱放圆石、一只木箱空着。它该把圆石搬进木箱，丹和药一样不动。
        ground(context);
        build(context, 0, false, Blocks.STONE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.SOUL_CAMPFIRE);
        ServerLevel level = context.getLevel();
        clearStrayGolems(level, context.absolutePos(CORE));
        BlockPos stores = chest(context, "inputs");
        BlockPos pillBox = chest(context, "outputs");
        context.setBlock(context.relativePos(stores), Blocks.COPPER_CHEST.weathering().unaffected());
        ((Container) level.getBlockEntity(stores)).setItem(0, new ItemStack(Items.GLOW_BERRIES, 4));
        ((Container) level.getBlockEntity(pillBox)).setItem(0, new ItemStack(AlchemyRegistry.PILL, 3));
        context.setBlock(CARRIER_SOURCE, Blocks.COPPER_CHEST.weathering().unaffected());
        context.setBlock(CARRIER_TARGET, Blocks.CHEST);
        Container source = (Container) level.getBlockEntity(context.absolutePos(CARRIER_SOURCE));
        source.setItem(0, new ItemStack(Items.COBBLESTONE, 8));
        BlockPos target = context.absolutePos(CARRIER_TARGET);
        PillFurnaceBlockEntity core = context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
        CopperGolem keeper = context.spawn(EntityTypes.COPPER_GOLEM, CORE.south(3).atY(1));
        CopperGolem[] carrier = {null};
        long[] delivered = {-1};
        context.runAfterDelay(FORM_TICKS, () -> {
            context.assertTrue(core.formed().isPresent(), "三阶炉没认出来");
            context.assertTrue(keeper.getUUID().equals(core.keeper()), "守炉傀儡没被这座炉招去");
            carrier[0] = context.spawn(EntityTypes.COPPER_GOLEM, CARRIER_SPAWN);
        });
        context.onEachTick(() -> {
            if (carrier[0] == null) {
                return;
            }
            context.assertTrue(count(level, pillBox, AlchemyRegistry.PILL) == 3, "丹盒里的丹被搬走了");
            context.assertTrue(count(level, stores, Items.GLOW_BERRIES) == 4, "药箱里的药被搬走了");
            ItemStack held = carrier[0].getMainHandItem();
            context.assertTrue(held.isEmpty() || held.is(Items.COBBLESTONE), "搬运傀儡手上拿着 " + held);
            context.assertTrue(PillKeeperWorker.of(carrier[0]).core() == null, "搬运傀儡也被招去守炉了");
            if (delivered[0] < 0 && count(level, target, Items.COBBLESTONE) > 0) {
                delivered[0] = context.getTick();
            }
        });
        context.succeedWhen(() -> {
            // 圆石到了木箱，说明它在干活；再看一段，确认干完这一趟也不回头碰丹盒、药箱。
            context.assertTrue(delivered[0] >= 0, "搬运傀儡还没把圆石送到木箱");
            context.assertTrue(context.getTick() - delivered[0] >= WATCH_AFTER_DELIVERY, "送完圆石后还要再看一会儿");
        });
    }

    // ------------------------------------------------------------------ 两座炉、玩家自己的搬运傀儡

    @GameTest(environment = "meridian_brewing_test:pill_keeper_neighbour", structure = ARENA, maxTicks = BUSY_TICKS)
    public void boundKeeperIsNotTakenByNeighbourFurnace(GameTestHelper context) {
        // 现状钉住：已经绑在 A 炉的守炉傀儡，不管闲着还是在干活，旁边新成形、缺人手的 B 炉都招不走它；
        // B 炉只招空闲（没绑任何炉）的傀儡，这里没有，就一直空着。
        ground(context);
        build(context, 0, false, Blocks.STONE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.SOUL_CAMPFIRE);
        ServerLevel level = context.getLevel();
        clearStrayGolems(level, context.absolutePos(CORE));
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity first = context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
        Container input = (Container) level.getBlockEntity(chest(context, "inputs"));
        input.setItem(0, new ItemStack(Items.GLOW_BERRIES, 2));
        input.setItem(1, new ItemStack(Items.GLOWSTONE_DUST, 2));
        CopperGolem golem = context.spawn(EntityTypes.COPPER_GOLEM, CORE.south(3).atY(1));
        PillFurnaceBlockEntity[] second = {null};
        long[] hung = {-1};
        List<String> trace = new ArrayList<>();
        context.runAfterDelay(FORM_TICKS, () -> {
            context.assertTrue(first.formed().isPresent(), "A 炉没认出来");
            context.assertTrue(golem.getUUID().equals(first.keeper()), "傀儡没被 A 炉招去");
            // A 炉还没起火、傀儡闲着的时候摆 B 炉。
            buildAt(context, SECOND_CORE, 0, false, Blocks.STONE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.CAMPFIRE);
            second[0] = context.getBlockEntity(SECOND_CORE, PillFurnaceBlockEntity.class);
        });
        context.runAfterDelay(FORM_TICKS * 3, () -> {
            context.assertTrue(second[0].formed().isPresent(), "B 炉没认出来");
            first.feed(player, new ItemStack(Items.DRIED_KELP));
            first.feed(player, new ItemStack(Items.WHEAT_SEEDS));
            first.advance(player);
            context.assertTrue(state(first) == PillFurnace.State.GENTLE_FIRE, "A 炉起不了火：" + state(first));
        });
        context.onEachTick(() -> {
            if (second[0] == null) {
                return;
            }
            var keeper = PillKeeperWorker.of(golem);
            String now = keeper.status();
            if (trace.isEmpty() || !trace.getLast().endsWith(" " + now)) {
                trace.add(context.getTick() + " " + now);
            }
            context.assertTrue(context.absolutePos(CORE).equals(keeper.core()),
                    "傀儡被 A 炉以外的炉绑走了：" + keeper.core() + "；时间线 " + String.join(" | ", trace));
            context.assertTrue(golem.getUUID().equals(first.keeper()), "A 炉的守炉登记丢了");
            context.assertTrue(second[0].keeper() == null, "B 炉招到了人：" + second[0].keeper());
            if (hung[0] < 0 && keeper.task() == PillKeeperWorker.Task.HANG) {
                hung[0] = context.getTick();
            }
        });
        context.succeedWhen(() -> {
            context.assertTrue(hung[0] >= 0, "傀儡还没给 A 炉挂上墙；时间线 " + String.join(" | ", trace));
            context.assertTrue(context.getTick() - hung[0] >= WATCH_AFTER_HANG, "挂墙后再看一会儿");
            LOGGER.info("两座炉时间线：{}", String.join(" | ", trace));
            BrewingTestPlayers.close(player);
        });
    }

    @GameTest(environment = "meridian_brewing_test:pill_keeper_hauler", structure = ARENA, maxTicks = CARRIER_TICKS)
    public void keeperlessFurnaceRecruitsHaulingGolem(GameTestHelper context) {
        // 现状钉住：玩家自己放着搬箱子的普通铜傀儡（没绑任何炉），附近成形一座缺守炉傀儡的三阶炉，会被招去守炉，
        // 招的时候手上那趟货不丢：先送到，炉上没活时照旧回去搬箱子。
        ground(context);
        ServerLevel level = context.getLevel();
        clearStrayGolems(level, context.absolutePos(CORE));
        context.setBlock(HAUL_SOURCE, Blocks.COPPER_CHEST.weathering().unaffected());
        context.setBlock(HAUL_TARGET, Blocks.CHEST);
        BlockPos source = context.absolutePos(HAUL_SOURCE);
        BlockPos target = context.absolutePos(HAUL_TARGET);
        ((Container) level.getBlockEntity(source)).setItem(0, new ItemStack(Items.COBBLESTONE, HAUL_STACK));
        CopperGolem hauler = context.spawn(EntityTypes.COPPER_GOLEM, HAUL_SPAWN);
        PillFurnaceBlockEntity[] core = {null};
        ItemStack[] heldAtBind = {null};
        context.onEachTick(() -> {
            if (core[0] == null) {
                if (hauler.getMainHandItem().is(Items.COBBLESTONE)) {
                    // 它拿着货在路上：这时候摆炉。
                    build(context, 0, false, Blocks.STONE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.CAMPFIRE);
                    core[0] = context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
                }
                return;
            }
            if (heldAtBind[0] == null && hauler.getUUID().equals(core[0].keeper())) {
                heldAtBind[0] = hauler.getMainHandItem().copy();
            }
            int total = count(level, source, Items.COBBLESTONE) + count(level, target, Items.COBBLESTONE)
                    + (hauler.getMainHandItem().is(Items.COBBLESTONE) ? hauler.getMainHandItem().getCount() : 0);
            context.assertTrue(total == HAUL_STACK, "圆石少了：一共 " + total);
        });
        context.succeedWhen(() -> {
            context.assertTrue(core[0] != null && core[0].formed().isPresent(), "炉还没摆或没认出来");
            context.assertTrue(heldAtBind[0] != null, "搬运傀儡没被招去守炉");
            context.assertTrue(heldAtBind[0].is(Items.COBBLESTONE), "招的时候它手上没货，没钉住「半路被招」：" + heldAtBind[0]);
            context.assertTrue(context.absolutePos(CORE).equals(PillKeeperWorker.of(hauler).core()), "傀儡没绑在这座炉上");
            context.assertTrue(count(level, target, Items.COBBLESTONE) == HAUL_STACK, "圆石还没全送到木箱");
        });
    }

    // ------------------------------------------------------------------ 夹具

    private static void ground(GameTestHelper context) {
        for (int x = 0; x < YARD; x++) {
            for (int z = 0; z < YARD; z++) {
                context.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
    }

    /** 按角色格临时摆一座三阶炉：炉身、炉盖用给的方块，火位用给的营火，药箱木箱、丹盒铜箱。 */
    private static void build(GameTestHelper context, int turns, boolean mirror, Block body, Block lid, Block fire) {
        buildAt(context, CORE, turns, mirror, body, lid, fire);
    }

    /** 同上，炉心摆在 {@code core}（测试内坐标）。 */
    private static void buildAt(GameTestHelper context, BlockPos core, int turns, boolean mirror, Block body, Block lid,
            Block fire) {
        Map<BlockPos, String> cells = PillFurnaceForm.fixture(PillFurnaceForm.THIRD_TIER, turns, mirror);
        // 先摆实格再摆炉心：炉心的方块实体要在火位、箱子都在的时候认。
        cells.forEach((offset, role) -> {
            BlockPos pos = core.offset(offset);
            switch (role) {
                case "body" -> context.setBlock(pos, offset.equals(BlockPos.ZERO) ? Blocks.AIR : body);
                case "lid" -> context.setBlock(pos, lid);
                case "fires" -> context.setBlock(pos, fire);
                case "inputs" -> context.setBlock(pos, Blocks.CHEST);
                case "outputs" -> context.setBlock(pos, Blocks.COPPER_CHEST.weathering().unaffected());
                case "hearth" -> context.setBlock(pos, Blocks.STONE_BRICKS);
                default -> context.setBlock(pos, Blocks.AIR);
            }
        });
        context.setBlock(core, AlchemyRegistry.PILL_FURNACE);
    }

    private static BlockPos chest(GameTestHelper context, String role) {
        return chestAt(context, CORE, role);
    }

    private static BlockPos chestAt(GameTestHelper context, BlockPos core, String role) {
        return PillFurnaceForm.fixture(PillFurnaceForm.THIRD_TIER, 0, false).entrySet().stream()
                .filter(entry -> entry.getValue().equals(role))
                .map(entry -> context.absolutePos(core.offset(entry.getKey()))).findFirst().orElseThrow();
    }

    private static int count(ServerLevel level, BlockPos pos, net.minecraft.world.item.Item item) {
        Container container = (Container) level.getBlockEntity(pos);
        int total = 0;
        for (ItemStack stack : container) {
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static ItemStack first(ServerLevel level, BlockPos pos, net.minecraft.world.item.Item item) {
        for (ItemStack stack : (Container) level.getBlockEntity(pos)) {
            if (stack.is(item)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    /** 前几批留下的铜傀儡、还登记着的三级药炉会抢傀儡：清掉招工范围里的傀儡，撤掉别的药炉登记。 */
    private static void clearStrayGolems(ServerLevel level, BlockPos core) {
        GolemYards.retireOtherPillFurnaces(level, core, core);
        GolemYards.retireOtherBrewingFurnaces(level, null);
        for (CopperGolem stray : level.getEntitiesOfClass(CopperGolem.class, new AABB(core).inflate(40, 12, 40))) {
            stray.discard();
        }
    }

    private static void learn(ServerPlayer player) {
        BrewBodyHost.Binding binding = BrewBodyHost.observe(player).found().orElseThrow();
        var activity = BodyActivity.newBuilder();
        PillKnowledge.write(activity, List.of(RECIPE));
        BrewBodyHost.activity(binding, activity.build());
    }

    private static PillFurnace.State state(PillFurnaceBlockEntity core) {
        return core.furnace().map(PillFurnace::state).orElse(null);
    }
}
