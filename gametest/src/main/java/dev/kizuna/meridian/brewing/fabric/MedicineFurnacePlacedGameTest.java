package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Role;
import dev.kizuna.meridian.brewing.server.BrewFireState;
import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewRecipes;
import dev.kizuna.meridian.brewing.server.BrewSteps;
import dev.kizuna.meridian.brewing.server.FireKind;
import dev.kizuna.meridian.brewing.server.IngredientSlot;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;
import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.first;

/** 整座放下的药炉自己的规矩：放下、拆掉、点火灭火、锅口接东西。熬药照旧炉的用例跑，见同名的另外三个类。 */
public final class MedicineFurnacePlacedGameTest {
    private static final String ENVIRONMENT = "meridian_brewing_test:medicine_furnace_placed";
    private static final BlockPos CORE = new BlockPos(9, 1, 9);
    private static final int YARD = 19;
    private static final int TIERS = 3;
    private static final int REACH = 6;
    /** 并排立几座二阶药炉时，一排几座、隔几格。 */
    private static final int ROW = 4;
    private static final int SPACING = 4;
    private static final int BUCKET_UNITS = 3;
    private static final int COAL_SECONDS = 60;

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void goesDownWholeAndComesApartWhole(GameTestHelper context) {
        // 三阶、四个朝向各放一次：每一格都到位、放下就认得；敲掉锅沿一格，整座收走，只掉一座炉。
        ServerLevel level = ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        for (int tier = 1; tier <= TIERS; tier++) {
            MedicineFurnaceBlock furnace = MedicineFurnaces.block(tier);
            for (Direction away : Direction.Plane.HORIZONTAL) {
                Direction facing = away.getOpposite();
                String what = tier + " 阶朝 " + facing;
                ItemStack stack = new ItemStack(furnace);
                context.assertTrue(put(context, player, furnace, stack, away).consumesAction(), what + " 没放下");
                context.assertTrue(stack.isEmpty(), what + " 放下以后物品没少");
                BlockPos core = context.absolutePos(CORE);
                context.assertTrue(furnace.standsAt(level, core, facing)
                        && furnace.intact(level, core, level.getBlockState(core)), what + " 缺格");
                FurnaceLayout layout = furnace.layout(core, facing);
                context.assertTrue(FurnaceRegister.of(level).sites().stream()
                        .anyMatch(site -> site.anchor().equals(core)), what + " 放下以后没登记");
                level.destroyBlock(first(layout, Role.RIM), true);
                requireGone(context, layout, what);
                requireDrops(context, furnace, 1, what);
            }
        }
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void eachTierIsCraftedFromTheOneBelow(GameTestHelper context) {
        // 铜锭打铜锅，铜锅合一阶，一阶合二阶，二阶合三阶，每件都在手里放得下。
        ServerLevel level = ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        ItemStack pot = CraftingBench.craft(context, BrewingBlocks.COPPER_CAULDRON.asItem(),
                List.of("C C", "C C", "CCC"), Map.of('C', Items.COPPER_INGOT));
        ItemStack first = CraftingBench.craft(context, MedicineFurnaces.block(1).asItem(),
                List.of("CKC", "CDC", "FDF"), Map.of('C', CraftingBench.vanilla("copper_block"),
                        'K', pot.getItem(), 'D', Items.DEEPSLATE_BRICKS, 'F', Items.CAMPFIRE));
        ItemStack second = CraftingBench.craft(context, MedicineFurnaces.block(2).asItem(),
                List.of("CKC", "CSC", "SSS"), Map.of('C', CraftingBench.vanilla("weathered_copper"),
                        'K', first.getItem(), 'S', Items.SOUL_CAMPFIRE));
        ItemStack third = CraftingBench.craft(context, MedicineFurnaces.block(TIERS).asItem(),
                List.of("BKB", "BFB", "FFF"), Map.of('B', Items.POLISHED_BLACKSTONE, 'K', second.getItem(),
                        'F', Items.CAMPFIRE));
        int tier = 1;
        for (ItemStack made : List.of(first, second, third)) {
            MedicineFurnaceBlock furnace = MedicineFurnaces.block(tier);
            context.assertTrue(put(context, player, furnace, made, Direction.SOUTH).consumesAction(),
                    tier + " 阶合出来放不下");
            level.destroyBlock(context.absolutePos(CORE), false);
            tier++;
        }
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void anObstacleKeepsTheItemInHand(GameTestHelper context) {
        // 锅沿那一层有一格石头，整座不放，物品留在手里，石头也不动。
        ServerLevel level = ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        MedicineFurnaceBlock furnace = MedicineFurnaces.block(2);
        FurnaceLayout layout = furnace.layout(context.absolutePos(CORE), Direction.NORTH);
        BlockPos rim = first(layout, Role.RIM);
        level.setBlockAndUpdate(rim, Blocks.STONE.defaultBlockState());
        ItemStack stack = new ItemStack(furnace);
        context.assertFalse(put(context, player, furnace, stack, Direction.SOUTH).consumesAction(), "有石头还是放下了");
        context.assertTrue(stack.getCount() == 1 && level.getBlockState(rim).is(Blocks.STONE), "物品或石头没了");
        level.removeBlock(rim, false);
        requireGone(context, layout, "没放成");
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void eachMouthIsOneCampfire(GameTestHelper context) {
        // 打火石点一口是小火，两口是大火；铲子点火口是灭火，点炉底是把整座炉降一档。火口数和旧炉一样。
        ServerLevel level = ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        List<Integer> mouths = List.of(2, 4, 4);
        for (int tier = 1; tier <= TIERS; tier++) {
            FurnaceLayout layout = MedicineFurnaceYards.stand(level, tier, context.absolutePos(CORE), Direction.WEST);
            FurnacePorts ports = FurnacePorts.of(level, layout);
            var fires = layout.pattern().fires();
            context.assertTrue(fires.size() == mouths.get(tier - 1), tier + " 阶火口数 " + fires.size());
            click(player, layout.anchor(), new ItemStack(Items.COAL));
            context.assertTrue(ports.batch().fuelSeconds() > 0 && ports.grade() == 0, tier + " 阶没点火就有火档");
            click(player, layout.world(fires.get(0)), new ItemStack(Items.FLINT_AND_STEEL));
            context.assertTrue(ports.grade() == 1, tier + " 阶点一口不是小火：" + ports.grade());
            click(player, layout.world(fires.get(1)), new ItemStack(Items.FLINT_AND_STEEL));
            context.assertTrue(ports.grade() == BrewFireState.MAX_LEVEL, tier + " 阶点两口不是大火：" + ports.grade());
            click(player, layout.anchor(), new ItemStack(Items.IRON_SHOVEL));
            context.assertTrue(ports.batch().fireLimit == BrewFireState.MAX_LEVEL - 1, tier + " 阶炉底没降档");
            click(player, layout.world(fires.get(1)), new ItemStack(Items.IRON_SHOVEL));
            context.assertTrue(ports.grade() == 1, tier + " 阶灭一口以后不是小火：" + ports.grade());
            click(player, layout.world(fires.get(0)), new ItemStack(Items.COAL));
            context.assertTrue(ports.batch().fuelSeconds() >= 2L * COAL_SECONDS, tier + " 阶火口没收煤");
            level.destroyBlock(layout.anchor(), false);
        }
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void everyFuelAndTinder(GameTestHelper context) {
        // 煤、木炭、原木一件顶一份，煤块顶九份，一份多少燃秒看阶数；灵魂沙、灵魂土换阴火，沙子换回阳火。
        ServerLevel level = ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        List<Integer> seconds = List.of(60, 75, 90);
        for (int tier = 1; tier <= TIERS; tier++) {
            FurnaceLayout layout = MedicineFurnaceYards.stand(level, tier, context.absolutePos(CORE), Direction.EAST);
            FurnacePorts ports = FurnacePorts.of(level, layout);
            BlockPos hearth = layout.anchor();
            BlockPos mouth = layout.world(layout.pattern().fires().getFirst());
            long before = ports.batch().fuelSeconds();
            int portions = 0;
            for (var fuel : List.of(Items.COAL, Items.CHARCOAL, Items.OAK_LOG, Items.COAL_BLOCK)) {
                click(player, fuel == Items.CHARCOAL ? mouth : hearth, new ItemStack(fuel));
                portions += fuel == Items.COAL_BLOCK ? 9 : 1;
                long burns = ports.batch().fuelSeconds() - before;
                context.assertTrue(burns == (long) portions * seconds.get(tier - 1),
                        tier + " 阶添了 " + fuel + " 以后是 " + burns + " 燃秒");
            }
            for (var tinder : List.of(Items.SOUL_SAND, Items.SAND, Items.SOUL_SOIL, Items.SAND)) {
                click(player, hearth, new ItemStack(tinder));
                boolean soul = ports.batch().fire == FireKind.SOUL_FIRE;
                context.assertTrue(soul == (tinder != Items.SAND), tier + " 阶拿 " + tinder + " 点灶台，火种不对");
            }
            level.destroyBlock(hearth, false);
        }
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void theSoupItselfTakesWater(GameTestHelper context) {
        // 对着锅里的汤点也算点锅沿；从锅口上方扔进去的水桶真的落进锅里被收走，空桶还回来。
        ServerLevel level = ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        FurnaceLayout layout = MedicineFurnaceYards.stand(level, 2, context.absolutePos(CORE), Direction.NORTH);
        FurnacePorts ports = FurnacePorts.of(level, layout);
        BlockPos soup = first(layout, Role.LIQUID);
        click(player, soup, new ItemStack(Items.WATER_BUCKET));
        context.assertTrue(ports.batch().cauldron.waterUnits() == BUCKET_UNITS, "点锅里的汤没添上水");
        // 点完人还站在锅口上方，不挪开的话水桶一落下就被他自己捡走。
        player.setPos(Vec3.atBottomCenterOf(context.absolutePos(new BlockPos(1, 1, 1))));
        Vec3 above = Vec3.atBottomCenterOf(soup).add(0, 1.5, 0);
        var bucket = new ItemEntity(level, above.x, above.y, above.z, new ItemStack(Items.WATER_BUCKET), 0, 0, 0);
        bucket.setThrower(player);
        level.addFreshEntity(bucket);
        context.succeedWhen(() -> {
            context.assertTrue(ports.batch().cauldron.waterUnits() == 2 * BUCKET_UNITS, "扔进锅口的水桶还没收");
            BrewingTestPlayers.close(player);
        });
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void everyMedicineColoursTheSoup(GameTestHelper context) {
        // 每种药各立一座炉下主料，汤都变成那种药的颜色；轻身散的颜色归轻功附属，也要取得到。
        ServerLevel level = ground(context);
        for (BrewKind kind : BrewKind.values()) {
            int place = kind.ordinal();
            BlockPos core = context.absolutePos(new BlockPos(
                    2 + SPACING * (place % ROW), 1, 2 + SPACING * (place / ROW)));
            FurnacePorts ports = FurnacePorts.of(level, MedicineFurnaceYards.stand(level, 2, core, Direction.NORTH));
            var batch = ports.batch();
            batch.cauldron.addWater(batch.vessel.waterCapacity());
            String primary = BrewSteps.itemId(BrewRecipes.require(kind), IngredientSlot.PRIMARY);
            var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(primary));
            context.assertTrue(item != Items.AIR, kind + " 的主料不是真有的物品：" + primary);
            context.assertTrue(batch.addIngredient(new ItemStack(item), 0) == 1, kind + " 的主料没进锅");
            MedicineFurnaceBlockEntity.show(ports);
            int colour = ((MedicineFurnaceBlockEntity) level.getBlockEntity(core)).look().colour();
            context.assertTrue(colour == BrewCastParticles.rgb(kind), kind + " 的汤色不对：" + Integer.toHexString(colour));
        }
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void mirroredFurnacesStayWhole(GameTestHelper context) {
        // 用结构方块镜像摆出来也不缺格；一阶占地双数、主格不在正中，最容易出错。
        ServerLevel level = ground(context);
        BlockPos core = context.absolutePos(CORE);
        for (int tier = 1; tier <= TIERS; tier++) {
            MedicineFurnaceBlock furnace = MedicineFurnaces.block(tier);
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                for (Mirror mirror : List.of(Mirror.LEFT_RIGHT, Mirror.FRONT_BACK)) {
                    mirror(level, furnace, core, facing, mirror);
                    BlockState state = level.getBlockState(core);
                    context.assertTrue(state.is(furnace) && furnace.intact(level, core, state),
                            tier + " 阶朝 " + facing + " 镜像 " + mirror + " 缺格");
                    level.destroyBlock(core, false);
                }
            }
        }
        context.succeed();
    }

    private static void mirror(ServerLevel level, MedicineFurnaceBlock furnace, BlockPos core, Direction facing,
                               Mirror mirror) {
        // 和结构模板一样，一格一格换到镜像后的位置，先不通知四周。
        int quiet = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (BlockPos cell : furnace.shape().cells().keySet()) {
            BlockState state = cell.equals(BlockPos.ZERO)
                    ? furnace.defaultBlockState().setValue(PlacedFurnaceBlock.FACING, facing)
                    : furnace.part(cell).at(cell, facing);
            BlockPos offset = PlacedShape.world(BlockPos.ZERO, cell, facing);
            BlockPos there = StructureTemplate.transform(offset, mirror, Rotation.NONE, BlockPos.ZERO);
            level.setBlock(core.offset(there), state.mirror(mirror), quiet);
        }
    }

    // ------------------------------------------------------------------ 场地

    private static ServerLevel ground(GameTestHelper context) {
        // 铺一层石头当地面，清掉上一条用例的掉落物。
        for (int x = 0; x < YARD; x++) {
            for (int z = 0; z < YARD; z++) {
                context.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
        return context.getLevel();
    }

    /** 人朝 {@code away} 看，点正面那一排中间那一格的地面。 */
    private static InteractionResult put(GameTestHelper context, ServerPlayer player, MedicineFurnaceBlock furnace,
                                         ItemStack stack, Direction away) {
        BlockPos clicked = PlacedShape.world(context.absolutePos(CORE), furnace.front(), away.getOpposite());
        player.setPos(Vec3.atBottomCenterOf(clicked.relative(away.getOpposite(), 2)));
        player.setYRot(away.toYRot());
        player.setXRot(30);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        // 假玩家是创造模式，放下不扣物品；按生存算才看得出扣没扣。
        player.getAbilities().instabuild = false;
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(clicked), Direction.UP, clicked.below(), false);
        return ((PlacedFurnaceItem) furnace.asItem()).place(
                new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit));
    }

    private static void click(ServerPlayer player, BlockPos pos, ItemStack stack) {
        FurnacePortsGameTest.use(player, pos, stack);
    }

    private static void requireGone(GameTestHelper context, FurnaceLayout layout, String what) {
        for (var cell : layout.pattern().cells()) {
            Block there = context.getLevel().getBlockState(layout.world(cell)).getBlock();
            context.assertFalse(there instanceof PlacedFurnaceBlock || there instanceof PlacedFurnacePart,
                    what + " 还留着一格：" + cell.offset().toShortString());
        }
    }

    private static void requireDrops(GameTestHelper context, Block furnace, int wanted, String what) {
        // 数完清掉，下一座重新数。
        var area = new AABB(context.absolutePos(CORE)).inflate(REACH);
        int found = 0;
        for (ItemEntity drop : context.getLevel().getEntitiesOfClass(ItemEntity.class, area)) {
            found += drop.getItem().is(furnace.asItem()) ? drop.getItem().getCount() : 0;
            drop.discard();
        }
        context.assertTrue(found == wanted, what + " 掉了 " + found + " 座炉");
    }
}
