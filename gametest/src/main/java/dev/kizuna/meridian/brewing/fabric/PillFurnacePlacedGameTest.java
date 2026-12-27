package dev.kizuna.meridian.brewing.fabric;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;

import dev.kizuna.meridian.brewing.server.HeatSourceKind;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 整座放下的二阶丹炉：四个朝向放得下、拆得干净、只掉一件；放不下时不吞物品；两口火各点各的；
 * 人手炼完一炉；存档重进接着炼。旧的搭法由 {@link PillTierTwoGameTest} 管。
 */
public final class PillFurnacePlacedGameTest {
    private static final String ENVIRONMENT = "meridian_brewing_test:pill_furnace_placed";
    /** 主格放在场地正中，四边各伸两格都在石头地上。 */
    private static final BlockPos CORE = new BlockPos(10, 1, 10);
    private static final BlockPos DOOR = new BlockPos(0, 2, -1);
    private static final BlockPos SUN = PillFurnaceModel.SECOND_TIER.sunFires().getFirst();
    private static final BlockPos SOUL = PillFurnaceModel.SECOND_TIER.soulFires().getFirst();
    private static final BlockPos CORNER = new BlockPos(2, 0, 2);
    private static final int YARD = 21;
    private static final int SETTLE = 25;
    private static final int INTO_STRONG_FIRE = 60;
    private static final int STRONG_FIRE_DONE = 90;
    private static final int TEMPERING_DONE = 90;
    private static final int TIMEOUT = 500;
    private static final int WORKED_TIMEOUT = 900;
    /** 火候变了，火苗最多晚一秒跟上。 */
    private static final int FIRE_LAG = 25;
    private static final int SUPERIOR_YIELD = 3;
    private static final double AROUND = 6;
    private static final String SOUL_RECIPE = "test_quick";
    private static final String SUN_RECIPE = "yangxin";

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void standsFacingThePlayerAndComesApartWhole(GameTestHelper context) {
        // 四个朝向各放一次：每一格都到位、正面对人；敲掉炉台一角，整座收走，只掉一座炉。
        ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        for (Direction away : Direction.Plane.HORIZONTAL) {
            Direction facing = away.getOpposite();
            ItemStack stack = new ItemStack(AlchemyRegistry.PILL_FURNACE_LV2);
            InteractionResult result = put(context, player, stack, away);
            context.assertTrue(result.consumesAction(), "朝 " + facing + " 没放下：" + result);
            context.assertTrue(stack.isEmpty(), "放下以后物品没少");
            requireWhole(context, facing);
            ServerLevel level = context.getLevel();
            level.destroyBlock(cell(context, CORNER, facing), true);
            requireGone(context, facing);
            requireDrops(context, AlchemyRegistry.PILL_FURNACE_LV2.asItem(), 1);
        }
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void everyWayOfLosingACellTakesTheWholeFurnace(GameTestHelper context) {
        // 拆主格、/setblock 换掉一格、连通知都不发地换掉一格、爆炸：都不留半截，都只掉一座。
        ground(context);
        ServerLevel level = context.getLevel();
        BlockPos core = context.absolutePos(CORE);
        List<Consumer<BlockPos>> ways = List.of(
                pos -> level.destroyBlock(core, true),
                pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()),
                pos -> level.explode(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 3,
                        Level.ExplosionInteraction.BLOCK));
        for (Consumer<BlockPos> way : ways) {
            stand(context, Direction.NORTH);
            way.accept(cell(context, DOOR, Direction.NORTH));
            requireGone(context, Direction.NORTH);
            requireDrops(context, AlchemyRegistry.PILL_FURNACE_LV2.asItem(), 1);
            ground(context);
        }
        stand(context, Direction.NORTH);
        BlockPos quiet = cell(context, CORNER, Direction.NORTH);
        level.setBlock(quiet, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        context.runAfterDelay(SETTLE, () -> {
            context.assertTrue(level.getBlockState(quiet).is(Blocks.STONE), "别人换上去的方块不该被收走");
            level.setBlockAndUpdate(quiet, Blocks.AIR.defaultBlockState());
            requireGone(context, Direction.NORTH);
            requireDrops(context, AlchemyRegistry.PILL_FURNACE_LV2.asItem(), 1);
            context.succeed();
        });
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void creativeBreakingLeavesNoItem(GameTestHelper context) {
        // 创造模式敲掉边上一格：整座没了，不掉炉，炉里的药照样还给人。
        ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = stand(context, Direction.NORTH);
        context.assertTrue(core.feed(player, new ItemStack(Items.KELP)).accepted(), "主药没收");
        player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        BlockPos corner = cell(context, CORNER, Direction.NORTH);
        player.setPos(Vec3.atBottomCenterOf(corner).add(1.5, 0, 1.5));
        player.gameMode.destroyBlock(corner);
        requireGone(context, Direction.NORTH);
        requireDrops(context, AlchemyRegistry.PILL_FURNACE_LV2.asItem(), 0);
        context.assertTrue(count(context, Items.KELP) == 1, "炉里的海带没还：" + count(context, Items.KELP));
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void blockedSpotKeepsTheItem(GameTestHelper context) {
        // 炉顶那一格被挡、脚下站着人：都不放，物品还在手里，场地一格不动；挡的东西拿走就放得下，草丛不算挡。
        ground(context);
        ServerLevel level = context.getLevel();
        ServerPlayer player = BrewingTestPlayers.create(context);
        BlockPos roof = cell(context, new BlockPos(0, 5, 0), Direction.NORTH);
        level.setBlockAndUpdate(roof, Blocks.STONE.defaultBlockState());
        refuses(context, player, "炉顶挡着石头");
        context.assertTrue(level.getBlockState(roof).is(Blocks.STONE), "挡着的石头被换掉了");
        level.setBlockAndUpdate(roof, Blocks.AIR.defaultBlockState());

        var pig = context.spawn(net.minecraft.world.entity.EntityTypes.PIG, CORE);
        refuses(context, player, "里面站着猪");
        pig.discard();

        level.setBlockAndUpdate(cell(context, CORNER, Direction.NORTH), Blocks.SHORT_GRASS.defaultBlockState());
        ItemStack stack = new ItemStack(AlchemyRegistry.PILL_FURNACE_LV2);
        context.assertTrue(put(context, player, stack, Direction.SOUTH).consumesAction(), "挡的东西拿走后还放不下");
        requireWhole(context, Direction.NORTH);
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void eachHearthIsLitAndPutOutOnItsOwn(GameTestHelper context) {
        // 打火石点阳火、火焰弹点阴火，铲子灭；阳火的丹方只看阳火那一口，阴火的只看阴火。
        ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = stand(context, Direction.EAST);
        context.assertTrue(lights(context, SUN) == 0 && lights(context, SOUL) == 0, "刚放下火就着了");
        requireGlow(context, core, HeatSourceKind.NONE);
        context.runAfterDelay(SETTLE, () -> {
            refusesFire(context, core, player, Items.KELP, Items.BONE_MEAL);
            use(context, player, SUN, new ItemStack(Items.FLINT_AND_STEEL));
            context.assertTrue(lights(context, SUN) == 15 && lights(context, SOUL) == 0, "只该着阳火那口");
            requireGlow(context, core, HeatSourceKind.SUN_CAMPFIRE);
            refusesFire(context, core, player, Items.KELP, Items.BONE_MEAL);
            ignites(context, core, player, Items.GLISTERING_MELON_SLICE, Items.SWEET_BERRIES, SUN_RECIPE);

            ItemStack charge = new ItemStack(Items.FIRE_CHARGE, 2);
            use(context, player, SOUL, charge);
            context.assertTrue(lights(context, SOUL) == 10, "阴火那口没着");
            ignites(context, core, player, Items.KELP, Items.BONE_MEAL, SOUL_RECIPE);

            use(context, player, SUN, new ItemStack(Items.IRON_SHOVEL));
            context.assertTrue(lights(context, SUN) == 0 && lights(context, SOUL) == 10, "铲子只该灭阳火那口");
            requireGlow(context, core, HeatSourceKind.SOUL_CAMPFIRE);
            refusesFire(context, core, player, Items.GLISTERING_MELON_SLICE, Items.SWEET_BERRIES);
            context.assertTrue(core.formed().orElseThrow().tier() == PillFurnaceForm.SECOND_TIER, "灭了火就不算二阶了");
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = TIMEOUT)
    public void handWorkedBatchSurvivesReload(GameTestHelper context) {
        // 从起火炼到取丹；武火段把方块实体存一次再读回来，接着炼，仍得极品丹三颗，丹落在炉门外。
        ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        stand(context, Direction.WEST);
        use(context, player, SOUL, new ItemStack(Items.FLINT_AND_STEEL));
        context.runAfterDelay(SETTLE, () -> {
            PillFurnaceBlockEntity core = core(context);
            context.assertTrue(core.feed(player, new ItemStack(Items.KELP)).accepted(), "主药没收");
            context.assertTrue(core.feed(player, new ItemStack(Items.BONE_MEAL)).accepted(), "主药没收");
            core.advance(player);
            context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "起火后不在文火：" + state(core));
        });
        context.runAfterDelay(SETTLE + INTO_STRONG_FIRE, () -> {
            PillFurnaceBlockEntity core = core(context);
            context.assertTrue(state(core) == PillFurnace.State.STRONG_FIRE, "该进武火了：" + state(core));
            context.assertTrue(core.lit(), "正炼着，炉子却不显示在烧");
            context.assertTrue(core.feed(player, new ItemStack(Items.GLOW_BERRIES)).accepted(), "辅药没收");
            reload(context, core);
        });
        context.runAfterDelay(SETTLE + INTO_STRONG_FIRE + 1, () -> {
            PillFurnaceBlockEntity core = core(context);
            context.assertTrue(state(core) == PillFurnace.State.STRONG_FIRE, "读回来不在武火：" + state(core));
            context.assertTrue(core.feed(player, new ItemStack(Items.GLOWSTONE_DUST)).accepted(), "引药没收");
        });
        context.runAfterDelay(SETTLE + INTO_STRONG_FIRE + STRONG_FIRE_DONE, () -> {
            PillFurnaceBlockEntity core = core(context);
            context.assertTrue(state(core) == PillFurnace.State.AWAITING_SEAL, "武火走完该等封炉：" + state(core));
            core.advance(player);
        });
        context.runAfterDelay(SETTLE + INTO_STRONG_FIRE + STRONG_FIRE_DONE + TEMPERING_DONE, () -> {
            PillFurnaceBlockEntity core = core(context);
            context.assertTrue(state(core) == PillFurnace.State.READY, "温养走完该能开炉：" + state(core));
            core.advance(player);
            BlockPos outside = cell(context, DOOR, Direction.WEST).relative(Direction.WEST);
            int pills = context.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(outside).inflate(1)).stream()
                    .map(ItemEntity::getItem).filter(stack -> stack.is(AlchemyRegistry.PILL))
                    .mapToInt(ItemStack::getCount).sum();
            context.assertTrue(pills == SUPERIOR_YIELD, "炉门外该有三颗极品丹：" + pills);
            requireWhole(context, Direction.WEST);
            BrewingTestPlayers.close(player);
            context.succeed();
        });
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = WORKED_TIMEOUT)
    public void handsGuideTheLidAndTheFireShowsTheHeat(GameTestHelper context) {
        // 站在炉门前空手炼一炉，两口火都点着：碰盖的几段播隔空托引的剪辑；武火时只有丹方要的阴火烧旺，封了炉又小下去。
        ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = stand(context, Direction.NORTH);
        use(context, player, SUN, new ItemStack(Items.FLINT_AND_STEEL));
        use(context, player, SOUL, new ItemStack(Items.FLINT_AND_STEEL));
        var seen = new Object() {
            PillFurnace.State state;
            long since;
            boolean bone;
            boolean herbs;
            boolean flared;
            boolean taken;
            boolean spoiled;
        };
        context.runAfterDelay(SETTLE, () -> {
            player.setPos(Vec3.atBottomCenterOf(core.getBlockPos()).add(0, 1, -2.1));
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.KELP));
            core.useItem(player, InteractionHand.MAIN_HAND);
            context.assertTrue(core.motion() != null, "站在炉门前投不进药");
        });
        context.onEachTick(() -> {
            long now = context.getTick();
            if (now <= SETTLE + 2) {
                return;
            }
            PillFurnace.State state = state(core);
            if (state != seen.state) {
                seen.state = state;
                seen.since = now;
            }
            boolean strong = state == PillFurnace.State.STRONG_FIRE || state == PillFurnace.State.AWAITING_SEAL;
            if (now - seen.since > FIRE_LAG) {
                requireFlames(context, core, strong, state);
                seen.flared |= strong;
            }
            if (state == PillFurnace.State.STRONG_FIRE && !seen.herbs) {
                context.assertTrue(core.feed(player, new ItemStack(Items.GLOW_BERRIES)).accepted(), "武火里辅药没收");
                context.assertTrue(core.feed(player, new ItemStack(Items.GLOWSTONE_DUST)).accepted(), "武火里引药没收");
                seen.herbs = true;
            }
            if (core.motion() != null) {
                return;
            }
            if (!seen.bone) {
                context.assertTrue(core.feed(player, new ItemStack(Items.BONE_MEAL)).accepted(), "第二味主药没收");
                seen.bone = true;
                core.useEmptyHand(player);
            } else if (state == PillFurnace.State.AWAITING_SEAL && now - seen.since > FIRE_LAG + 1) {
                core.useEmptyHand(player);
            } else if (state == PillFurnace.State.READY) {
                core.useEmptyHand(player);
                seen.taken = true;
            } else if (seen.taken && !seen.spoiled && state == null) {
                // 再起一炉，盖着时潜行强开。
                core.feed(player, new ItemStack(Items.KELP));
                core.feed(player, new ItemStack(Items.BONE_MEAL));
                core.advance(player);
                player.setShiftKeyDown(true);
                core.useEmptyHand(player);
                player.setShiftKeyDown(false);
                seen.spoiled = true;
            } else if (seen.spoiled) {
                List<String> plays = BrewingTestPlayers.animations(player).stream()
                        .filter(sent -> sent.play() && sent.animationId().startsWith("alchemy_"))
                        .map(BrewingTestPlayers.AnimationSent::animationId).toList();
                context.assertTrue(plays.equals(List.of("alchemy_lid_raise", "alchemy_feed", "alchemy_fire_seal_wen",
                        "alchemy_fire_seal_wu", "alchemy_lid_lower", "alchemy_ding_take", "alchemy_ding_fail")),
                        "播的段不对：" + plays);
                context.assertTrue(seen.flared, "武火没烧旺过");
                BrewingTestPlayers.close(player);
                context.succeed();
            }
        });
        for (PillFurnaceMotions.Step step : PillFurnaceMotions.Step.values()) {
            context.assertTrue(step.clip(true).naturalDurationTicks() == step.length(), step + " 两条剪辑不一样长");
        }
    }

    /** 炉门、雷纹、盖孔透的光跟着燃着的火走，冷炉不亮。 */
    private static void requireGlow(GameTestHelper context, PillFurnaceBlockEntity core, HeatSourceKind wanted) {
        HeatSourceKind glow = PillFurnaceLook.of(core, 0).orElseThrow().glow();
        context.assertTrue(glow == wanted, "炉子透的光该是 " + wanted + "，实际 " + glow);
    }

    /** 两口火都燃着，阴火（这张丹方用的）大小照 {@code strong}，阳火一直是小火。 */
    private static void requireFlames(GameTestHelper context, PillFurnaceBlockEntity core, boolean strong,
                                      PillFurnace.State state) {
        var flames = PillFurnaceLook.of(core, 0).orElseThrow().flames();
        context.assertTrue(flames.size() == 2, "该有两口火：" + flames);
        for (PillFurnaceLook.Flame flame : flames) {
            context.assertTrue(flame.big() == (strong && flame.soul()), state + " 时火的大小不对：" + flame);
        }
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void theDoorIsWhereHerbsGoIn(GameTestHelper context) {
        // 站在炉背后右键，药还在手里、盖不动；绕到炉门前再点，盖移开、药投进去。
        ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = stand(context, Direction.NORTH);
        context.runAfterDelay(SETTLE, () -> {
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.KELP));
            Vec3 middle = Vec3.atBottomCenterOf(core.getBlockPos());
            player.setPos(middle.add(0, 1, 2.1));
            core.useItem(player, InteractionHand.MAIN_HAND);
            context.assertTrue(core.motion() == null, "站在背后也投得进药");
            player.setPos(middle.add(0, 1, -2.1));
            core.useItem(player, InteractionHand.MAIN_HAND);
            context.assertTrue(core.motion() != null, "站在炉门前投不进药");
        });
        context.succeedWhen(() -> {
            context.assertTrue(core.motion() == null && core.lid().mouthOpen(), "掀盖投药还没做完");
            context.assertFalse(core.feed(player, new ItemStack(Items.KELP)).accepted(), "海带没投进去");
            BrewingTestPlayers.close(player);
        });
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void eachTierIsCraftedFromTheOneBelow(GameTestHelper context) {
        // 炉心合成二阶，二阶合成三阶，料都是生存里拿得到的；合出来的那件当场放得下。
        Map<Character, Item> key = new HashMap<>(Map.of('C', CraftingBench.vanilla("copper_block"), 'F', Items.CAMPFIRE,
                'S', Items.SOUL_CAMPFIRE, 'D', Items.DEEPSLATE_BRICKS));
        key.put('P', AlchemyRegistry.PILL_FURNACE.asItem());
        ItemStack second = CraftingBench.craft(context, AlchemyRegistry.PILL_FURNACE_LV2.asItem(),
                List.of("CCC", "FPS", "DCD"), key);
        key.put('P', second.getItem());
        CraftingBench.craft(context, AlchemyRegistry.PILL_FURNACE_LV3.asItem(), List.of("CCC", "FPF", "FDF"), key);
        ground(context);
        ServerPlayer player = BrewingTestPlayers.create(context);
        context.assertTrue(put(context, player, second, Direction.SOUTH).consumesAction(), "合出来的二阶炉放不下");
        requireWhole(context, Direction.NORTH);
        BrewingTestPlayers.close(player);
        context.succeed();
    }

    @GameTest(environment = ENVIRONMENT, structure = ARENA, maxTicks = 200)
    public void theOldCoreDropsItself(GameTestHelper context) {
        // 旧炉心以前挖掉什么都不掉，拆下来没法拿去合成新炉。
        ground(context);
        context.setBlock(CORE, AlchemyRegistry.PILL_FURNACE);
        context.getLevel().destroyBlock(context.absolutePos(CORE), true);
        requireDrops(context, AlchemyRegistry.PILL_FURNACE.asItem(), 1);
        context.succeed();
    }

    // ------------------------------------------------------------------ 摆放

    /** 人站在 {@code away} 的反方向，点炉台正面中间那一格的地面。 */
    private static InteractionResult put(GameTestHelper context, ServerPlayer player, ItemStack stack,
                                         Direction away) {
        BlockPos clicked = context.absolutePos(CORE).relative(away.getOpposite(),
                PillFurnaceModel.SECOND_TIER.radius());
        player.setPos(Vec3.atBottomCenterOf(clicked.relative(away.getOpposite(), 2)));
        player.setYRot(away.toYRot());
        player.setXRot(30);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        // 假玩家是创造模式，放下不扣物品；按生存算才看得出扣没扣。
        player.getAbilities().instabuild = false;
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(clicked), Direction.UP, clicked.below(), false);
        return ((PlacedFurnaceItem) AlchemyRegistry.PILL_FURNACE_LV2.asItem()).place(
                new BlockPlaceContext(player, InteractionHand.MAIN_HAND, stack, hit));
    }

    private static void refuses(GameTestHelper context, ServerPlayer player, String why) {
        ItemStack stack = new ItemStack(AlchemyRegistry.PILL_FURNACE_LV2);
        InteractionResult result = put(context, player, stack, Direction.SOUTH);
        context.assertFalse(result.consumesAction(), why + "，还是放下了");
        context.assertTrue(stack.getCount() == 1, why + "，物品被吞了");
        requireGone(context, Direction.NORTH);
    }

    /** 不经过人，直接立一座。 */
    private static PillFurnaceBlockEntity stand(GameTestHelper context, Direction facing) {
        BlockState state = AlchemyRegistry.PILL_FURNACE_LV2.defaultBlockState()
                .setValue(PillFurnaceModelBlock.FACING, facing);
        BlockPos core = context.absolutePos(CORE);
        context.getLevel().setBlockAndUpdate(core, state);
        AlchemyRegistry.PILL_FURNACE_LV2.placeParts(context.getLevel(), core, state);
        requireWhole(context, facing);
        return core(context);
    }

    /** 像区块卸载又读回来那样，换一个读了同一份存档的方块实体。 */
    private static void reload(GameTestHelper context, PillFurnaceBlockEntity core) {
        ServerLevel level = context.getLevel();
        BlockPos pos = core.getBlockPos();
        var saved = core.saveWithFullMetadata(level.registryAccess());
        BlockEntity fresh = BlockEntity.loadStatic(pos, level.getBlockState(pos), saved, level.registryAccess());
        context.assertTrue(fresh instanceof PillFurnaceBlockEntity, "存档读不回丹炉");
        level.removeBlockEntity(pos);
        level.setBlockEntity(fresh);
    }

    private static PillFurnaceBlockEntity core(GameTestHelper context) {
        return context.getBlockEntity(CORE, PillFurnaceBlockEntity.class);
    }

    private static BlockPos cell(GameTestHelper context, BlockPos cell, Direction facing) {
        return PlacedShape.world(context.absolutePos(CORE), cell, facing);
    }

    private static BlockPos cell(GameTestHelper context, BlockPos cell) {
        return cell(context, cell, context.getBlockState(CORE).getValue(PillFurnaceModelBlock.FACING));
    }

    private static int lights(GameTestHelper context, BlockPos mouth) {
        return context.getLevel().getBlockState(cell(context, mouth)).getLightEmission();
    }

    // ------------------------------------------------------------------ 核对

    private static void requireWhole(GameTestHelper context, Direction facing) {
        ServerLevel level = context.getLevel();
        BlockPos core = context.absolutePos(CORE);
        BlockState state = level.getBlockState(core);
        context.assertTrue(AlchemyRegistry.PILL_FURNACE_LV2.standsAt(level, core, facing), "主格不对：" + state);
        context.assertTrue(AlchemyRegistry.PILL_FURNACE_LV2.intact(level, core, state), "朝 " + facing + " 占位格不齐");
        BlockPos front = PlacedShape.world(core, DOOR, facing);
        context.assertTrue(front.equals(core.above(2).relative(facing)), "炉门没朝正面：" + front);
    }

    private static void requireGone(GameTestHelper context, Direction facing) {
        for (BlockPos cell : PillFurnaceModel.SECOND_TIER.shape().cells().keySet()) {
            Block there = context.getLevel().getBlockState(cell(context, cell, facing)).getBlock();
            context.assertFalse(there instanceof PillFurnaceModelBlock || there instanceof PillFurnacePartBlock,
                    "朝 " + facing + " 还留着一格：" + cell.toShortString());
        }
    }

    private static void requireDrops(GameTestHelper context, Item item, int wanted) {
        // 核对完清掉，下一种拆法重新数。
        int found = count(context, item);
        context.assertTrue(found == wanted, "该掉 " + wanted + " 件 " + item + "，掉了 " + found);
        drops(context).stream().filter(drop -> drop.getItem().is(item)).forEach(ItemEntity::discard);
    }

    private static int count(GameTestHelper context, Item item) {
        return drops(context).stream().map(ItemEntity::getItem).filter(stack -> stack.is(item))
                .mapToInt(ItemStack::getCount).sum();
    }

    private static List<ItemEntity> drops(GameTestHelper context) {
        return context.getLevel().getEntitiesOfClass(ItemEntity.class,
                new AABB(context.absolutePos(CORE)).inflate(AROUND));
    }

    // ------------------------------------------------------------------ 炼丹

    private static void use(GameTestHelper context, ServerPlayer player, BlockPos mouth, ItemStack stack) {
        // 走玩家右键那条路：先方块后物品。
        BlockPos pos = cell(context, mouth);
        player.setPos(Vec3.atBottomCenterOf(pos).add(2.5, 0, 2.5));
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        InteractionResult result = player.gameMode.useItemOn(player, context.getLevel(), stack,
                InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        context.assertTrue(result.consumesAction(), "右键火口没反应：" + stack + " " + result);
    }

    private static void ignites(GameTestHelper context, PillFurnaceBlockEntity core, ServerPlayer player, Item first,
                                Item second, String recipe) {
        context.assertTrue(core.feed(player, new ItemStack(first)).accepted(), recipe + " 第一味主药没收");
        context.assertTrue(core.feed(player, new ItemStack(second)).accepted(), recipe + " 第二味主药没收");
        String said = core.advance(player).toString();
        context.assertTrue(core.furnace().map(batch -> batch.recipe().id().equals(recipe)).orElse(false),
                recipe + " 起不了火：" + said);
        core.forceOpen(player);
    }

    private static void refusesFire(GameTestHelper context, PillFurnaceBlockEntity core, ServerPlayer player,
                                    Item first, Item second) {
        core.feed(player, new ItemStack(first));
        core.feed(player, new ItemStack(second));
        core.advance(player);
        context.assertTrue(core.furnace().isEmpty(), "要的那口火没着，却起了火");
        core.forceOpen(player);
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

    private static void ground(GameTestHelper context) {
        for (int x = 0; x < YARD; x++) {
            for (int z = 0; z < YARD; z++) {
                context.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
    }
}
