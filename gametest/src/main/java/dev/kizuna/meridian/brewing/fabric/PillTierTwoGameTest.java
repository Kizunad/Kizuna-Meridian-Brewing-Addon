package dev.kizuna.meridian.brewing.fabric;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;

import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 二阶丹炉（角色格 pill-v1-lv2）：摆出仓里的结构模板 {@code pill-v1-lv2}，转、镜像都认得出；功能格缺一处就认不出；
 * 两口火一阴一阳时两种丹方都起得了火；人手炼完一炉，不招铜傀儡。
 */
public final class PillTierTwoGameTest {
    private static final String ENVIRONMENT = "meridian_brewing_test:pill_tier_two";
    private static final Identifier TEMPLATE = Identifier.parse("meridian_brewing:pill-v1-lv2");
    /** 模板里几处功能格的坐标：炉心、阳火位、阴火位、炉膛、出气孔、两口火之间的炉膛格。 */
    private static final BlockPos CORE = new BlockPos(2, 2, 3);
    private static final BlockPos SUN_FIRE = new BlockPos(1, 0, 2);
    private static final BlockPos SOUL_FIRE = new BlockPos(3, 0, 2);
    private static final BlockPos CHAMBER = new BlockPos(2, 2, 2);
    private static final BlockPos VENT = new BlockPos(2, 4, 2);
    private static final BlockPos BETWEEN_FIRES = new BlockPos(2, 0, 2);
    private static final BlockPos CORNER = new BlockPos(8, 1, 8);
    private static final int YARD = 21;
    private static final int FORM_TICKS = 25;
    private static final int INTO_STRONG_FIRE = 60;
    private static final int STRONG_FIRE_DONE = 90;
    private static final int TEMPERING_DONE = 90;
    private static final int TIMEOUT = 500;
    private static final int SUPERIOR_YIELD = 3;
    /** 人站在炉心正前方多远（格）：在动作够得着的范围里，又不卡在炉身里。 */
    private static final double STAND_OFF = 2.5;
    /** 阴火的速成丹方（只在测试数据包里）和阳火的正式丹方养心丹。 */
    private static final String SOUL_RECIPE = "test_quick";
    private static final String SUN_RECIPE = "yangxin";

    /** 摆好的一座炉：模板坐标能换成世界坐标。 */
    private record Placed(BlockPos origin, Mirror mirror, Rotation rotation) {
        BlockPos world(BlockPos cell) {
            // 和模板落地用同一套变换。
            return origin.offset(StructureTemplate.transform(cell, mirror, rotation, BlockPos.ZERO));
        }

        BlockPos core() {
            return world(CORE);
        }
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void templateFormsInEveryOrientation(GameTestHelper context) {
        // 南北翻过来（LEFT_RIGHT、不转）就是丹房里那座的摆法。
        ground(context);
        ServerLevel level = context.getLevel();
        for (Mirror mirror : List.of(Mirror.NONE, Mirror.FRONT_BACK, Mirror.LEFT_RIGHT)) {
            for (Rotation rotation : Rotation.values()) {
                Placed placed = place(context, mirror, rotation);
                var formed = PillFurnaceForm.match(level, placed.core());
                context.assertTrue(formed.isPresent(), "这种摆法没认出来 " + mirror + " " + rotation);
                context.assertTrue(formed.orElseThrow().tier() == PillFurnaceForm.SECOND_TIER,
                        "该认成二阶：" + formed.orElseThrow().tier());
                BlockPos behind = placed.core().relative(formed.orElseThrow().front().getOpposite());
                context.assertTrue(behind.equals(placed.world(CHAMBER)),
                        "正面认反了 " + mirror + " " + rotation + " " + formed.orElseThrow().front());
                context.assertTrue(formed.orElseThrow().vents().equals(List.of(placed.world(VENT))),
                        "冒烟的出气孔认错了 " + mirror + " " + rotation + " " + formed.orElseThrow().vents());
                clear(context);
            }
        }
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void theCoreInsideKeepsItsOldLook(GameTestHelper context) {
        // 嵌在用方块搭的炉里还是小铜炉，不由渲染器画；炉子拆散了、剩下的炉心就是一只小泥炉。
        ground(context);
        Placed placed = place(context, Mirror.NONE, Rotation.NONE);
        PillFurnaceBlockEntity core = core(context, placed);
        context.startSequence()
                .thenExecuteAfter(FORM_TICKS, () -> {
                    context.assertTrue(core.formed().isPresent(), "炉心一秒后还没认出二阶");
                    context.assertFalse(core.clay(), "嵌在旧炉里的炉心变成小泥炉了");
                    context.assertTrue(PillFurnaceLook.of(core, 0).isEmpty(), "嵌在旧炉里的炉心又画了一遍");
                })
                .thenExecute(() -> context.getLevel().setBlockAndUpdate(placed.world(VENT),
                        Blocks.STONE.defaultBlockState()))
                .thenExecuteAfter(FORM_TICKS, () -> {
                    context.assertTrue(core.clay(), "炉子拆散了，炉心没变回小泥炉");
                    context.assertTrue(PillFurnaceLook.of(core, 0).orElseThrow().tier() == PillFurnaceForm.FIRST_TIER,
                            "画的不是一阶");
                })
                .thenSucceed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void oneWrongCellIsNotAFurnace(GameTestHelper context) {
        ground(context);
        ServerLevel level = context.getLevel();
        Placed placed = place(context, Mirror.NONE, Rotation.NONE);
        requireTierTwo(context, placed);
        // 缺一口火、炉膛堵了、出气孔堵了、炉膛里多塞一口火：都认不出；改回来又认得。
        refuses(context, placed, SUN_FIRE, Blocks.AIR);
        refuses(context, placed, SOUL_FIRE, Blocks.STONE);
        refuses(context, placed, CHAMBER, Blocks.STONE);
        refuses(context, placed, VENT, Blocks.STONE);
        refuses(context, placed, BETWEEN_FIRES, Blocks.CAMPFIRE);
        // 炉身、炉盖换成别的方块：照样认。
        PillFurnaceForm.fixture(PillFurnaceForm.SECOND_TIER, 0, false).forEach((offset, role) -> {
            if (role.equals("lid") || role.equals("body") && !offset.equals(BlockPos.ZERO)) {
                level.setBlockAndUpdate(placed.core().offset(offset), Blocks.MOSSY_COBBLESTONE.defaultBlockState());
            }
        });
        requireTierTwo(context, placed);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void eachRecipeFindsItsOwnFire(GameTestHelper context) {
        // 一口营火一口魂火都点着：阳火、阴火的丹方都起得了火；丹方要的那一口灭了就起不了。
        ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        Placed placed = place(context, Mirror.NONE, Rotation.NONE);
        PillFurnaceBlockEntity core = core(context, placed);
        context.runAfterDelay(FORM_TICKS, () -> {
            context.assertTrue(core.formed().isPresent(), "炉心一秒后还没认出二阶");
            ignites(context, core, player, Items.GLISTERING_MELON_SLICE, Items.SWEET_BERRIES, SUN_RECIPE);
            ignites(context, core, player, Items.KELP, Items.BONE_MEAL, SOUL_RECIPE);

            BlockPos sun = placed.world(SUN_FIRE);
            BlockState lit = context.getLevel().getBlockState(sun);
            context.getLevel().setBlockAndUpdate(sun, lit.setValue(CampfireBlock.LIT, false));
            core.feed(player, new ItemStack(Items.GLISTERING_MELON_SLICE));
            core.feed(player, new ItemStack(Items.SWEET_BERRIES));
            core.advance(player);
            context.assertTrue(core.furnace().isEmpty(), "营火灭了，阳火丹方还起得了火");
            context.assertTrue(core.formed().isPresent(), "只是灭了火，炉子该还认得");
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = TIMEOUT)
    public void handWorkedBatchGivesPillsWithoutGolem(GameTestHelper context) {
        // 南北翻过来摆（和丹房里那座一样）。人投主药、起火、投辅药引药、封炉、开炉，得极品丹三颗；旁边的铜傀儡不被招去。
        ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        Placed placed = place(context, Mirror.LEFT_RIGHT, Rotation.NONE);
        PillFurnaceBlockEntity core = core(context, placed);
        context.spawn(EntityTypes.COPPER_GOLEM, new BlockPos(5, 1, 5));
        context.runAfterDelay(FORM_TICKS, () -> {
            context.assertTrue(core.formed().isPresent(), "炉心一秒后还没认出二阶");
            context.assertTrue(core.feed(player, new ItemStack(Items.KELP)).accepted(), "主药没收");
            context.assertTrue(core.feed(player, new ItemStack(Items.BONE_MEAL)).accepted(), "主药没收");
            core.advance(player);
            context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "起火后不在文火：" + state(core));
        });
        context.runAfterDelay(FORM_TICKS + INTO_STRONG_FIRE, () -> {
            context.assertTrue(state(core) == PillFurnace.State.STRONG_FIRE, "该进武火了：" + state(core));
            context.assertTrue(core.lit(), "正炼着，炉子却不显示在烧");
            context.assertTrue(core.feed(player, new ItemStack(Items.GLOW_BERRIES)).accepted(), "辅药没收");
            context.assertTrue(core.feed(player, new ItemStack(Items.GLOWSTONE_DUST)).accepted(), "引药没收");
        });
        context.runAfterDelay(FORM_TICKS + INTO_STRONG_FIRE + STRONG_FIRE_DONE, () -> {
            context.assertTrue(state(core) == PillFurnace.State.AWAITING_SEAL, "武火走完该等封炉：" + state(core));
            core.advance(player);
        });
        context.runAfterDelay(FORM_TICKS + INTO_STRONG_FIRE + STRONG_FIRE_DONE + TEMPERING_DONE, () -> {
            context.assertTrue(state(core) == PillFurnace.State.READY, "温养走完该能开炉：" + state(core));
            context.assertTrue(core.keeper() == null, "二阶是人手炼，不该招铜傀儡");
            core.advance(player);
            int pills = context.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(placed.core()).inflate(4))
                    .stream().map(ItemEntity::getItem).filter(stack -> stack.is(AlchemyRegistry.PILL))
                    .mapToInt(ItemStack::getCount).sum();
            context.assertTrue(pills == SUPERIOR_YIELD, "极品该出三颗：" + pills);
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = TIMEOUT)
    public void lidMovesAsideUnderTheShoulder(GameTestHelper context) {
        // 炉心顶上是炉肩：开炉取丹时盖只离开炉口一点，移到人的左手边再放回，不许升进上面的铜块。
        ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        Placed placed = place(context, Mirror.NONE, Rotation.NONE);
        PillFurnaceBlockEntity core = core(context, placed);
        player.setPos(Vec3.atBottomCenterOf(placed.core()).add(0, 0, STAND_OFF));
        player.setNoGravity(true);
        context.assertTrue(core.roofed(), "炉心顶上是炉肩，却没当成被盖住");
        context.runAfterDelay(FORM_TICKS, () -> {
            context.assertTrue(core.feed(player, new ItemStack(Items.KELP)).accepted(), "主药没收");
            context.assertTrue(core.feed(player, new ItemStack(Items.BONE_MEAL)).accepted(), "主药没收");
            core.advance(player);
            context.assertTrue(context.getLevel().getBlockState(placed.core()).getLightEmission()
                    == PillFurnaceBlock.LIT_LIGHT, "炼着时炉心没发光");
        });
        context.runAfterDelay(FORM_TICKS + INTO_STRONG_FIRE, () -> {
            context.assertTrue(core.feed(player, new ItemStack(Items.GLOW_BERRIES)).accepted(), "辅药没收");
            context.assertTrue(core.feed(player, new ItemStack(Items.GLOWSTONE_DUST)).accepted(), "引药没收");
        });
        context.runAfterDelay(FORM_TICKS + INTO_STRONG_FIRE + STRONG_FIRE_DONE, () -> core.advance(player));
        PillFurnaceBlock.Lid aside = PillFurnaceBlock.Lid.aside(player.getDirection().getCounterClockWise());
        List<PillFurnaceBlock.Lid> seen = new ArrayList<>();
        context.runAfterDelay(FORM_TICKS + INTO_STRONG_FIRE + STRONG_FIRE_DONE + TEMPERING_DONE, () -> {
            context.assertTrue(state(core) == PillFurnace.State.READY, "温养走完该能开炉：" + state(core));
            core.useEmptyHand(player);
            context.assertTrue(core.motion() != null, "空手右键没起播取丹");
            seen.add(core.lid());
        });
        context.onEachTick(() -> {
            if (seen.isEmpty()) {
                return;
            }
            if (seen.getLast() != core.lid()) {
                seen.add(core.lid());
            }
            if (core.motion() != null) {
                return;
            }
            context.assertTrue(seen.equals(List.of(PillFurnaceBlock.Lid.CLOSED, PillFurnaceBlock.Lid.RAISED, aside,
                    PillFurnaceBlock.Lid.RAISED, PillFurnaceBlock.Lid.CLOSED)), "盖走过的位置不对：" + seen);
            context.assertTrue(core.furnace().isEmpty(), "取丹那段放完了炉里还留着这一炉");
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    /** 投两味主药起火，核对开的是哪张丹方，再强行开炉清空。 */
    private static void ignites(GameTestHelper context, PillFurnaceBlockEntity core, ServerPlayer player, Item first,
                                Item second, String recipe) {
        context.assertTrue(core.feed(player, new ItemStack(first)).accepted(), recipe + " 第一味主药没收");
        context.assertTrue(core.feed(player, new ItemStack(second)).accepted(), recipe + " 第二味主药没收");
        String said = core.advance(player).toString();
        context.assertTrue(core.furnace().map(batch -> batch.recipe().id().equals(recipe)).orElse(false),
                recipe + " 起不了火：" + said);
        core.forceOpen(player);
    }

    /** 把一格换成别的方块，确认认不出，再换回去。 */
    private static void refuses(GameTestHelper context, Placed placed, BlockPos cell, Block wrong) {
        ServerLevel level = context.getLevel();
        BlockPos pos = placed.world(cell);
        BlockState original = level.getBlockState(pos);
        level.setBlockAndUpdate(pos, wrong.defaultBlockState());
        context.assertFalse(PillFurnaceForm.match(level, placed.core()).isPresent(),
                "模板里 " + cell + " 换成 " + wrong + " 还认");
        level.setBlockAndUpdate(pos, original);
        requireTierTwo(context, placed);
    }

    private static void requireTierTwo(GameTestHelper context, Placed placed) {
        var formed = PillFurnaceForm.match(context.getLevel(), placed.core());
        context.assertTrue(formed.isPresent() && formed.orElseThrow().tier() == PillFurnaceForm.SECOND_TIER,
                "二阶炉没认出来：" + PillFurnaceForm.firstProblem(PillFurnaceForm.SECOND_TIER, context.getLevel(),
                        placed.core(), Direction.SOUTH));
    }

    private static Placed place(GameTestHelper context, Mirror mirror, Rotation rotation) {
        // 摆好以后结构的最小角总落在 CORNER。
        ServerLevel level = context.getLevel();
        var template = level.getStructureManager().get(TEMPLATE).orElseThrow();
        var box = template.getBoundingBox(BlockPos.ZERO, rotation, BlockPos.ZERO, mirror);
        BlockPos origin = context.absolutePos(CORNER).offset(-box.minX(), -box.minY(), -box.minZ());
        var settings = new StructurePlaceSettings().setMirror(mirror).setRotation(rotation);
        template.placeInWorld(level, origin, origin, settings, level.getRandom(), Block.UPDATE_ALL);
        return new Placed(origin, mirror, rotation);
    }

    private static PillFurnaceBlockEntity core(GameTestHelper context, Placed placed) {
        return (PillFurnaceBlockEntity) context.getLevel().getBlockEntity(placed.core());
    }

    private static void ground(GameTestHelper context) {
        for (int x = 0; x < YARD; x++) {
            for (int z = 0; z < YARD; z++) {
                context.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
    }

    private static void clear(GameTestHelper context) {
        // 换下一种摆法前把上一座拆干净：炉体最宽 5 格、高 6 格。
        for (BlockPos pos : BlockPos.betweenClosed(CORNER, CORNER.offset(4, 5, 4))) {
            context.setBlock(pos, Blocks.AIR);
        }
    }

    private static void learn(ServerPlayer player) {
        BrewBodyHost.Binding binding = BrewBodyHost.observe(player).found().orElseThrow();
        var activity = BodyActivity.newBuilder();
        PillKnowledge.write(activity, List.of(SOUL_RECIPE, SUN_RECIPE));
        BrewBodyHost.activity(binding, activity.build());
    }

    private static PillFurnace.State state(PillFurnaceBlockEntity core) {
        return core.furnace().map(PillFurnace::state).orElse(null);
    }
}
