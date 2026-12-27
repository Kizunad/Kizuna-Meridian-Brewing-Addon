package dev.kizuna.meridian.brewing.fabric;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;

import dev.kizuna.meridian.brewing.fabric.climb.CopperClimb;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * 三阶丹炉（角色格 pill-v1-lv3-auto）：认炉只看功能格和傀儡爬的墙面，外墙换什么方块都认；一只铜傀儡守完一整炉。
 * 炉体用测试夹具按角色格临时摆方块（不是 Agent 搭的样子，只为验规则），不进任何结构文件。
 * 每个用例单独一个测试环境：成形的炉按 32 格搜箱盒招工，同批的场地会互相抢傀儡。
 */
public final class PillKeeperGameTest extends PillKeeperCases {
    /** 7×7×7 的炉体从 (4,1,4) 摆到 (10,7,10)。 */
    private static final BlockPos CORE = new BlockPos(7, 4, 9);
    /** 炉体 (13,1,4)–(19,7,10)，和第一座相隔两格。 */
    private static final BlockPos SECOND_CORE = new BlockPos(16, 4, 9);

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

    // ------------------------------------------------------------------ 傀儡守炉，见 PillKeeperCases

    @Override
    @GameTest(environment = "meridian_brewing_test:pill_keeper_batch", structure = ARENA, maxTicks = BATCH_TICKS)
    public void golemKeepsWholeBatch(GameTestHelper context) {
        super.golemKeepsWholeBatch(context);
    }

    @Override
    @GameTest(environment = "meridian_brewing_test:pill_keeper_carrier", structure = ARENA, maxTicks = CARRIER_TICKS)
    public void carrierGolemLeavesFurnaceBoxesAlone(GameTestHelper context) {
        super.carrierGolemLeavesFurnaceBoxesAlone(context);
    }

    @Override
    @GameTest(environment = "meridian_brewing_test:pill_keeper_neighbour", structure = ARENA, maxTicks = BUSY_TICKS)
    public void boundKeeperIsNotTakenByNeighbourFurnace(GameTestHelper context) {
        super.boundKeeperIsNotTakenByNeighbourFurnace(context);
    }

    @Override
    @GameTest(environment = "meridian_brewing_test:pill_keeper_hauler", structure = ARENA, maxTicks = CARRIER_TICKS)
    public void keeperlessFurnaceRecruitsHaulingGolem(GameTestHelper context) {
        super.keeperlessFurnaceRecruitsHaulingGolem(context);
    }

    @Override
    BlockPos core() {
        return CORE;
    }

    @Override
    BlockPos second() {
        return SECOND_CORE;
    }

    @Override
    BlockPos spawn() {
        return CORE.south(3).atY(1);
    }

    @Override
    void stand(GameTestHelper context, BlockPos core, boolean soul) {
        buildAt(context, core, 0, false, Blocks.STONE_BRICKS, Blocks.DEEPSLATE_TILES,
                soul ? Blocks.SOUL_CAMPFIRE : Blocks.CAMPFIRE);
    }

    @Override
    BlockPos box(GameTestHelper context, boolean input) {
        return PillFurnaceForm.fixture(PillFurnaceForm.THIRD_TIER, 0, false).entrySet().stream()
                .filter(entry -> entry.getValue().equals(input ? "inputs" : "outputs"))
                .map(entry -> context.absolutePos(CORE.offset(entry.getKey()))).findFirst().orElseThrow();
    }

    @Override
    double astray(GameTestHelper context, CopperGolem golem, PillKeeperWorker.Action action) {
        // 挂在炉心前面那堵墙上，离墙的距离是剪辑量好的那个数。
        context.assertTrue(CopperClimb.of(golem).hanging(), "做动作时没挂在墙上：" + action);
        Vec3 wall = Vec3.atCenterOf(context.absolutePos(CORE)).relative(Direction.SOUTH, 0.5);
        return Math.abs(golem.getZ() - wall.z - PillKeeperWorker.WORK_GAP);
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
}
