package dev.kizuna.meridian.brewing.fabric;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;

import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 整座放下的三阶丹炉自己的规矩：四个朝向放得下、拆得干净；箱子要另外放，缺一只就不开工；四口火种要一样。
 * 铜傀儡守炉见 {@link PillGreatKeeperGameTest}。
 */
public final class PillGreatPlacedGameTest {
    private static final String ENVIRONMENT = "meridian_brewing_test:pill_great_placed";
    private static final BlockPos CORE = new BlockPos(10, 1, 10);
    private static final PillFurnaceModel MODEL = PillFurnaceModel.THIRD_TIER;
    private static final int YARD = 21;
    private static final int SETTLE = 25;
    private static final double AROUND = 9;
    private static final String SOUL_RECIPE = "test_quick";
    private static final String SUN_RECIPE = "yangxin";

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void standsFacingThePlayerAndComesApartWhole(GameTestHelper context) {
        // 四个朝向各放一次：每一格都到位、正面对人、箱位空着；敲掉最高那一格，整座收走，只掉一座炉。
        ground(context);
        ServerLevel level = context.getLevel();
        ServerPlayer player = BrewingTestPlayers.create(context);
        BlockPos core = context.absolutePos(CORE);
        BlockPos top = MODEL.shape().cells().keySet().stream()
                .max(java.util.Comparator.comparingInt(BlockPos::getY)).orElseThrow();
        for (Direction away : Direction.Plane.HORIZONTAL) {
            Direction facing = away.getOpposite();
            ItemStack stack = new ItemStack(AlchemyRegistry.PILL_FURNACE_LV3);
            context.assertTrue(put(context, player, stack, away).consumesAction(), "朝 " + facing + " 没放下");
            context.assertTrue(stack.isEmpty(), "放下以后物品没少");
            context.assertTrue(AlchemyRegistry.PILL_FURNACE_LV3.standsAt(level, core, facing)
                    && AlchemyRegistry.PILL_FURNACE_LV3.intact(level, core, level.getBlockState(core)),
                    "朝 " + facing + " 占位格不齐");
            var formed = MODEL.formed(core, facing);
            for (List<BlockPos> boxes : List.of(formed.inputs(), formed.outputs())) {
                boxes.forEach(box -> context.assertTrue(level.getBlockState(box).isAir(), "箱位被占了：" + box));
            }
            level.destroyBlock(PlacedShape.world(core, top, facing), true);
            for (BlockPos cell : MODEL.shape().cells().keySet()) {
                Block there = level.getBlockState(PlacedShape.world(core, cell, facing)).getBlock();
                context.assertFalse(there instanceof PlacedFurnaceBlock || there instanceof PlacedFurnacePart,
                        "朝 " + facing + " 还留着一格：" + cell.toShortString());
            }
            requireDrops(context, AlchemyRegistry.PILL_FURNACE_LV3.asItem(), 1);
        }
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void bothBoxesMustBeThere(GameTestHelper context) {
        // 药箱、丹盒缺一只都算没摆好，起不了火；补上就行，漏斗、木箱、铜箱谁装在哪一格不挑种类。
        ground(context);
        ServerLevel level = context.getLevel();
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillGreatKeeperGameTest.place(level, context.absolutePos(CORE), Direction.WEST, true, false);
        PillFurnaceBlockEntity core = core(context);
        BlockPos box = MODEL.formed(core.getBlockPos(), Direction.WEST).outputs().getFirst();
        level.removeBlock(box, false);
        context.runAfterDelay(SETTLE, () -> {
            context.assertTrue(core.formed().isEmpty(), "丹盒没放也认成三阶炉了");
            ignites(context, core, player, false, "丹盒没放");
            level.setBlockAndUpdate(box, Blocks.BARREL.defaultBlockState());
        });
        context.runAfterDelay(2 * SETTLE, () -> {
            context.assertTrue(core.formed().map(PillFurnaceForm.Formed::tier).orElse(0)
                    == PillFurnaceForm.THIRD_TIER, "补上丹盒还没认出三阶炉");
            ignites(context, core, player, true, "两只箱都在");
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void theFourFiresMustBeOneKind(GameTestHelper context) {
        // 刚放下是灭着的阳火；拿灵魂沙点一口，那口换成阴火，阴阳混着起不了火；四口都换过来只认阴火的丹方；沙子换回去。
        ground(context);
        ServerLevel level = context.getLevel();
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillGreatKeeperGameTest.place(level, context.absolutePos(CORE), Direction.NORTH, true, false);
        PillFurnaceBlockEntity core = core(context);
        List<BlockPos> fires = MODEL.formed(core.getBlockPos(), Direction.NORTH).fires();
        for (BlockPos fire : fires) {
            use(context, player, fire, new ItemStack(Items.IRON_SHOVEL));
            context.assertTrue(level.getBlockState(fire).getLightEmission() == 0, "铲子没灭掉火口");
        }
        context.runAfterDelay(SETTLE, () -> {
            ignites(context, core, player, false, "四口都灭着");
            // 一口就够，和用营火搭的旧炉一样。
            use(context, player, fires.get(0), new ItemStack(Items.FLINT_AND_STEEL));
            ignites(context, core, player, true, "点着一口阳火");
            ItemStack sand = new ItemStack(Items.SOUL_SAND, 5);
            player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            player.getAbilities().instabuild = false;
            use(context, player, fires.get(1), sand);
            context.assertTrue(sand.getCount() == 4, "换火种该用掉一份灵魂沙，还剩 " + sand.getCount());
            use(context, player, fires.get(1), new ItemStack(Items.FLINT_AND_STEEL));
            ignites(context, core, player, false, "一口阳火一口阴火");
            for (BlockPos fire : List.of(fires.get(0), fires.get(2), fires.get(3))) {
                use(context, player, fire, sand);
            }
            context.assertTrue(sand.getCount() == 1, "四口该用掉四份灵魂沙，还剩 " + sand.getCount());
            ignites(context, core, player, false, "全是阴火，炼的是阳火的丹");
            context.assertTrue(core.feed(player, new ItemStack(Items.KELP)).accepted(), "主药没收");
            context.assertTrue(core.feed(player, new ItemStack(Items.BONE_MEAL)).accepted(), "主药没收");
            core.advance(player);
            context.assertTrue(core.furnace().map(batch -> batch.recipe().id().equals(SOUL_RECIPE)).orElse(false),
                    "全是阴火，阴火的丹方却起不了火");
            core.forceOpen(player);
            for (BlockPos fire : fires) {
                use(context, player, fire, new ItemStack(Items.SAND));
            }
            ignites(context, core, player, true, "用沙子换回阳火");
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    // ------------------------------------------------------------------ 夹具

    /** 人站在 {@code away} 的反方向，点正面中间那一格的地面。 */
    private static InteractionResult put(GameTestHelper context, ServerPlayer player, ItemStack stack,
                                         Direction away) {
        BlockPos clicked = context.absolutePos(CORE).relative(away.getOpposite(), MODEL.radius());
        player.setPos(Vec3.atBottomCenterOf(clicked.relative(away.getOpposite(), 2)));
        player.setYRot(away.toYRot());
        player.setXRot(30);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        // 假玩家是创造模式，放下不扣物品；按生存算才看得出扣没扣。
        player.getAbilities().instabuild = false;
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(clicked), Direction.UP, clicked.below(), false);
        return ((PlacedFurnaceItem) AlchemyRegistry.PILL_FURNACE_LV3.asItem()).place(
                new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit));
    }

    private static PillFurnaceBlockEntity core(GameTestHelper context) {
        return context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
    }

    private static void use(GameTestHelper context, ServerPlayer player, BlockPos pos, ItemStack stack) {
        // 走玩家右键那条路：先方块后物品。
        player.setPos(Vec3.atBottomCenterOf(pos).add(2.5, 0, 2.5));
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        InteractionResult result = player.gameMode.useItemOn(player, context.getLevel(), stack,
                InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        context.assertTrue(result.consumesAction(), "右键火口没反应：" + stack + " " + result);
    }

    /** 投阳火丹方的两味主药再起火，看成不成；成了就开炉清掉，没成把药退出来。 */
    private static void ignites(GameTestHelper context, PillFurnaceBlockEntity core, ServerPlayer player,
                                boolean wanted, String when) {
        core.feed(player, new ItemStack(Items.GLISTERING_MELON_SLICE));
        core.feed(player, new ItemStack(Items.SWEET_BERRIES));
        String said = core.advance(player).toString();
        boolean burning = core.furnace().map(batch -> batch.recipe().id().equals(SUN_RECIPE)).orElse(false);
        context.assertTrue(burning == wanted, when + (wanted ? "，却起不了火：" : "，却起了火：") + said);
        core.forceOpen(player);
    }

    private static void learn(ServerPlayer player) {
        BrewBodyHost.Binding binding = BrewBodyHost.observe(player).found().orElseThrow();
        var activity = BodyActivity.newBuilder();
        PillKnowledge.write(activity, List.of(SOUL_RECIPE, SUN_RECIPE));
        BrewBodyHost.activity(binding, activity.build());
    }

    private static void requireDrops(GameTestHelper context, Item item, int wanted) {
        // 核对完清掉，下一个朝向重新数。
        int found = 0;
        for (ItemEntity drop : context.getLevel().getEntitiesOfClass(ItemEntity.class,
                new AABB(context.absolutePos(CORE)).inflate(AROUND))) {
            if (drop.getItem().is(item)) {
                found += drop.getItem().getCount();
                drop.discard();
            }
        }
        context.assertTrue(found == wanted, "该掉 " + wanted + " 件 " + item + "，掉了 " + found);
    }

    private static void ground(GameTestHelper context) {
        for (int x = 0; x < YARD; x++) {
            for (int z = 0; z < YARD; z++) {
                context.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
    }
}
