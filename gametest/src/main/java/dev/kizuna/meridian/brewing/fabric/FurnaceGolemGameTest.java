package dev.kizuna.meridian.brewing.fabric;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;
import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.place;

import com.mojang.logging.LogUtils;
import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Role;
import dev.kizuna.meridian.brewing.fabric.climb.CopperClimb;
import dev.kizuna.meridian.brewing.server.BrewCauldronState;
import dev.kizuna.meridian.brewing.server.BrewForm;
import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewRecipes;
import dev.kizuna.meridian.brewing.server.IngredientSlot;
import dev.kizuna.meridian.brewing.server.BrewCauldron;
import dev.kizuna.meridian.brewing.server.VesselKind;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.BodyProtobuf;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.RegistryOps;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/**
 * 第 5 包：一只铜傀儡把三级炉做完一整锅。全程用真实实体、真实箱子和真实炉钟，不直接改炉内数量。
 * 场地在炼药场地下铺一层石头当地面；料按苦黄膏（干苔、萤石粉、蜂蜜瓶、蛛网）放进两只输入木箱。
 * 每个用例单独一个测试环境，也就单独一批跑：同批用例相隔不到 32 格，成形的三级炉会把邻场的铜傀儡招走。
 */
public final class FurnaceGolemGameTest {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final BlockPos LARGE = new BlockPos(8, 0, 8);
    private static final int YARD = 21;
    private static final BrewKind BITTER = BrewKind.BITTER_YELLOW;
    private static final UUID SELECTOR = UUID.fromString("00000000-0000-0000-0000-00000000b17e");
    /** 平地不补真元：一锅先蓄元约 3.3–3.9 分钟（同区域几座炉同时蓄会更慢），加上搬运和熬制。 */
    private static final int ONE_BATCH_TICKS = 18_000;
    private static final int TWO_BATCH_TICKS = 36_000;
    private static final int SETS = 4;
    private static final int BOTTLES = 16;
    private static final int COAL = 16;
    private static final long PREPARED_DAY = 0;
    private static final int STILL_TICKS = 80;
    private static final double STILL_DISTANCE = 0.05;
    private static final int CHEST_SLOTS = 27;

    // ------------------------------------------------------------------ 场地

    private record Site(GameTestHelper context, FurnaceLayout layout, FurnacePorts ports, BlockPos west,
                        BlockPos east, List<BlockPos> outputs) {
        FurnaceBatch batch() {
            return ports.batch();
        }

        Container chest(BlockPos pos) {
            return (Container) context.getLevel().getBlockEntity(pos);
        }

        int count(List<BlockPos> chests, net.minecraft.world.item.Item item) {
            int total = 0;
            for (BlockPos pos : chests) {
                Container container = chest(pos);
                for (int slot = 0; slot < container.getContainerSize(); slot++) {
                    if (container.getItem(slot).is(item)) {
                        total += container.getItem(slot).getCount();
                    }
                }
            }
            return total;
        }

        int potions() {
            return count(outputs, Items.POTION);
        }
    }

    /** 不往区域补真元：自动炉照这片平地本来的环境蓄元，慢慢熬。 */
    private static Site site(GameTestHelper context) {
        var level = context.getLevel();
        for (int x = 0; x < YARD; x++) {
            for (int z = 0; z < YARD; z++) {
                context.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
        var layout = place(context, "lv3-auto", LARGE, Mirror.NONE, Rotation.NONE);
        var found = BrewingFurnaces.inspect(level, layout.anchor());
        context.assertTrue(found != null && found.check().status() == FurnaceLayout.Status.FORMED, "三级炉未成形");
        FurnaceWorkers.formed(level, layout, true);
        clearStrayGolems(level, layout);
        var inputs = FurnaceWorkers.inputs(layout);
        var outputs = FurnaceWorkers.outputs(layout);
        BlockPos west = inputs.stream().min((a, b) -> Integer.compare(a.getX(), b.getX())).orElseThrow();
        BlockPos east = inputs.stream().max((a, b) -> Integer.compare(a.getX(), b.getX())).orElseThrow();
        return new Site(context, layout, FurnacePorts.of(level, layout), west, east, outputs);
    }

    private static void stock(Site site, int batches) {
        Container west = site.chest(site.west());
        west.setItem(0, new ItemStack(Items.COAL, COAL));
        ItemStack moss = new ItemStack(BrewingItems.item("dry_moss"), SETS * batches);
        moss.set(BrewingComponents.PREPARED_DAY, PREPARED_DAY);
        west.setItem(1, moss);
        west.setItem(2, new ItemStack(Items.GLOWSTONE_DUST, SETS * batches));
        Container east = site.chest(site.east());
        east.setItem(0, new ItemStack(Items.HONEY_BOTTLE, SETS * batches));
        east.setItem(1, new ItemStack(Items.COBWEB, SETS * batches));
        for (int batch = 0; batch < batches; batch++) {
            east.setItem(2 + batch, new ItemStack(Items.GLASS_BOTTLE, BOTTLES));
        }
    }

    private static void order(Site site) {
        site.batch().next = new FurnaceOrder(BITTER, BrewForm.DRINK, SELECTOR);
        site.batch().version++;
    }

    private static CopperGolem golem(Site site) {
        // 西侧输入箱东边一格、炉底板上，离两只输入箱都在原版搜箱范围内。
        BlockPos stand = site.west().east();
        return site.context().spawn(EntityTypes.COPPER_GOLEM, inTest(site.context(), stand));
    }

    /**
     * 前几批留下的铜傀儡（掉出场地、挂在别处没被清掉的）会被这座炉按搜箱盒招走，先清掉炉招工范围里所有铜傀儡，
     * 用例自己的傀儡在这之后才生成。第五轮「无工人」用例被点火、「玩家先放料」用例自己的傀儡始终没被招，都对得上这条。
     */
    static void clearStrayGolems(net.minecraft.server.level.ServerLevel level, FurnaceLayout layout) {
        retireOtherFurnaces(level, layout);
        var area = FurnacePorts.of(level, layout).bounds().inflate(33, 9, 33);
        for (CopperGolem stray : level.getEntitiesOfClass(CopperGolem.class, area)) {
            stray.discard();
        }
        FurnacePorts.of(level, layout).batch().worker = null;
    }

    /**
     * 前几批用例的炉跑完后结构还立着、仍在登记表里，每秒照常复核成形、按搜箱盒招工：第六轮整锅、拆炉用例的傀儡
     * 第 19 刻就被旧炉招走，往旧炉的锅沿爬（一直 NO_PATH），本炉一直等工人、不注水；满箱用例的傀儡也是这样没被招。
     * 这里把本炉以外的登记都撤掉（只撤登记，不动方块，免得碰到和本场地重叠的旧结构）。
     */
    static void retireOtherFurnaces(net.minecraft.server.level.ServerLevel level, FurnaceLayout layout) {
        var register = FurnaceRegister.of(level);
        var patterns = FurnacePatterns.all(level.getServer());
        for (var other : register.sites()) {
            if (other.anchor().equals(layout.anchor())) {
                continue;
            }
            register.forget(other.anchor());
            patterns.stream().filter(pattern -> pattern.id().equals(other.definition())
                            && pattern.version() == other.version() && pattern.tier() == other.tier())
                    .findFirst()
                    .ifPresent(pattern -> FurnaceWorkers.formed(level,
                            new FurnaceLayout(pattern, other.anchor(), other.mirror(), other.rotation()), false));
        }
    }

    /** 本炉所在区域此刻的库存和剩余速率，炉等 qi 时用来分辨是库存空了还是速率被占满。 */
    static String regionQi(GameTestHelper context, FurnaceLayout layout) {
        return BrewEnvironment.region(context.getLevel(), layout.anchor())
                .map(view -> String.format(java.util.Locale.ROOT, "库存 %.2f，剩余速率 %.3f/秒，一锅要 %.1f",
                        BodyProtobuf.fromInventory(view.getInventory()).totalQi(),
                        view.getSpareAbsorptionPerSecond(), BrewQiPayment.furnaceCost()))
                .orElse("无区域");
    }

    /**
     * 世界坐标换回测试相对坐标。原版 26.2 的 {@code relativePos} 在不转的测试里多转 180°，和 {@code absolutePos}
     * 不互逆（第四轮铜傀儡全生在场地外就是这个），这里直接减测试原点。
     */
    static BlockPos inTest(GameTestHelper context, BlockPos absolute) {
        return absolute.subtract(context.absolutePos(BlockPos.ZERO));
    }

    /** 每刻记下工序变化，交付里贴的时间线就是这里打的日志。 */
    private static final class Trace {
        private final List<String> lines = new ArrayList<>();
        private String last = "";
        private boolean windowsChecked;
        /** 每批熬成时锅里能出的瓶数（扣掉蒸发后的实际值），累计。 */
        private int produced;
        private boolean brewed;
        /** 用例的刻数上限：到了还没成功就把时间线和当前工序打出来再判失败，免得超时什么都看不到。 */
        private final int limit;

        Trace(int limit) {
            this.limit = limit;
        }

        void observe(Site site, CopperGolem golem) {
            var worker = FurnaceWorker.of(golem);
            var pot = site.batch().cauldron;
            String now = worker.status() + " | 手 " + golem.getMainHandItem() + " | 锅 " + pot.state()
                    + " | 备料 " + site.batch().rimStock + " | 炉底 " + site.batch().hearthStock
                    + " | 爬 " + CopperClimb.of(golem).status() + " | 炉等 " + site.batch().waiting
                    + " | 血 " + Math.round(golem.getHealth()) + (golem.isAlive() ? "" : " 死/移除 " + golem.getRemovalReason());
            if (!now.equals(last)) {
                lines.add(site.context().getTick() + " " + now + " @ " + site.context().relativeVec(golem.position()));
                last = now;
            }
            if (site.context().getTick() >= limit - 2) {
                log("超时");
                var hurt = golem.getLastDamageSource();
                site.context().fail("超时，最后工序：" + lines.getLast() + "，现在 @ "
                        + site.context().relativeVec(golem.position()) + "，活着 " + golem.isAlive()
                        + "，最后受伤 " + (hurt == null ? "无" : hurt.getMsgId()) + "，眼处方块 "
                        + golem.level().getBlockState(BlockPos.containing(golem.getEyePosition()))
                        + "，区域真元 " + regionQi(site.context(), site.layout()));
            }
            if (pot.state() == BrewCauldronState.BREWED && !brewed) {
                produced += pot.remainingBottles();
                brewed = true;
                lines.add(site.context().getTick() + " 熬成，可出 " + pot.remainingBottles() + " 瓶");
            } else if (pot.state() != BrewCauldronState.BREWED) {
                brewed = false;
            }
            if (pot.state() == BrewCauldronState.BREWING) {
                var recipe = BrewRecipes.require(BITTER);
                for (IngredientSlot slot : List.of(IngredientSlot.ACCESSORY, IngredientSlot.CATALYST)) {
                    var window = recipe.ingredients().window(slot).orElseThrow();
                    if (pot.brewElapsedSeconds() > window.endSeconds()) {
                        if (pot.needed(slot) != 0) {
                            log("时窗");
                        }
                        site.context().assertTrue(pot.needed(slot) == 0,
                                "时窗过了还没投 " + slot + "，第 " + pot.brewElapsedSeconds() + " 秒，最后工序："
                                        + lines.getLast());
                        windowsChecked = true;
                    }
                }
            }
        }

        void log(String name) {
            LOGGER.info("[{}] 工人时间线：\n{}", name, String.join("\n", lines));
        }
    }

    // ------------------------------------------------------------------ 贴外壁上锅沿再下来

    @GameTest(environment = "meridian_brewing_test:golem_furnace_climb", structure = ARENA, maxTicks = 2400)
    public void golemClimbsCleanBoilerToRimAndBack(GameTestHelper context) {
        // 发布净图摆的三级炉：从输入箱旁的炉底板贴外壁爬到最近的锅沿格、停一秒、再下来；手里拿着一组料。
        Site site = site(context);
        CopperGolem golem = golem(site);
        golem.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBWEB, SETS));
        BlockPos rim = FurnaceWorkers.rims(site.layout()).stream()
                .flatMap(cell -> java.util.stream.Stream.of(cell, cell.above()))
                .filter(cell -> CopperClimb.standable(golem, cell))
                .min(java.util.Comparator.comparingDouble(cell -> cell.distToCenterSqr(golem.position())))
                .orElseThrow();
        var climb = CopperClimb.of(golem);
        // 刚生成的铜傀儡先落稳再起爬：起爬要求脚下有真实顶面。
        boolean[] started = {false};
        boolean[] reached = {false};
        double[] top = {0};
        context.onEachTick(() -> {
            if (!started[0]) {
                if (!golem.onGround()) {
                    context.assertTrue(context.getTick() < 2398, "一直没落地，没起爬 @ "
                            + context.relativeVec(golem.position()));
                    return;
                }
                var start = climb.roundTrip(golem, rim);
                context.assertTrue(!start.failed(), "起爬失败 " + start + " @ " + context.relativeVec(golem.position()));
                started[0] = true;
                top[0] = golem.getY();
                return;
            }
            context.assertTrue(context.getTick() < 2398, "净图往返超时：爬 " + climb.status() + " 目标 "
                    + inTest(context, rim) + " 现在 @ " + context.relativeVec(golem.position()) + " 最高 " + top[0]);
            context.assertTrue(golem.getMainHandItem().is(Items.COBWEB) && golem.getMainHandItem().getCount() == SETS,
                    "手里的料变了");
            context.assertTrue(!context.getLevel().getBlockCollisions(golem, golem.getBoundingBox().deflate(1e-5))
                    .iterator().hasNext(), "身体穿进方块 " + golem.position());
            top[0] = Math.max(top[0], golem.getY());
            if (climb.status() == CopperClimb.Status.AT_TARGET && !reached[0]) {
                reached[0] = true;
                LOGGER.info("净图锅沿到顶 {}，第 {} 刻", context.relativeVec(golem.position()), context.getTick());
            }
            if (!climb.active()) {
                context.assertTrue(reached[0] && climb.status() == CopperClimb.Status.COMPLETE,
                        "途中终止 " + climb.status());
                context.assertTrue(top[0] >= rim.getY(), "没到锅沿高度");
                LOGGER.info("净图往返结束，第 {} 刻", context.getTick());
                context.succeed();
            }
        });
    }

    // ------------------------------------------------------------------ 0 只：停

    @GameTest(environment = "meridian_brewing_test:golem_furnace_idle", structure = ARENA, maxTicks = 400)
    public void noGolemNoClockNoFuel(GameTestHelper context) {
        Site site = site(context);
        order(site);
        site.batch().addFuel(new ItemStack(Items.COAL, 2));
        long fuel = site.batch().fuelSeconds();
        context.runAfterDelay(200, () -> {
            var batch = site.batch();
            context.assertTrue(batch.worker == null && batch.fuelSeconds() == fuel
                    && batch.cauldron.state() == BrewCauldronState.EMPTY
                    && batch.waiting.endsWith("furnace.worker"), "无工人仍烧火、注水或开工：登记工人 " + batch.worker
                    + "，燃秒 " + fuel + "→" + batch.fuelSeconds() + "，锅 " + batch.cauldron.state() + "，炉等 "
                    + batch.waiting);
            context.succeed();
        });
    }

    // ------------------------------------------------------------------ 1 只：整锅

    @GameTest(environment = "meridian_brewing_test:golem_furnace_whole_batch", structure = ARENA, maxTicks = ONE_BATCH_TICKS)
    public void oneGolemBrewsWholeBatch(GameTestHelper context) {
        Site site = site(context);
        stock(site, 1);
        order(site);
        CopperGolem golem = golem(site);
        Trace trace = new Trace(ONE_BATCH_TICKS);
        int[] climbs = {0};
        boolean[] wasUp = {false};
        context.onEachTick(() -> {
            trace.observe(site, golem);
            boolean up = FurnaceWorker.of(golem).task() == FurnaceWorker.Task.AT_RIM;
            if (up && !wasUp[0]) {
                climbs[0]++;
            }
            wasUp[0] = up;
            if (trace.produced > 0 && settled(site) && site.potions() == trace.produced) {
                trace.log("oneGolemBrewsWholeBatch");
                context.assertTrue(trace.windowsChecked, "没有核到两个时窗");
                context.assertTrue(site.batch().worker.equals(golem.getUUID()), "工人登记不是这只铜傀儡");
                context.assertTrue(site.count(List.of(site.west(), site.east()), Items.HONEY_BOTTLE) == 0
                        && site.count(List.of(site.west(), site.east()), Items.COBWEB) == 0
                        && site.count(List.of(site.west()), Items.GLOWSTONE_DUST) == 0, "输入箱里的药材没取完");
                context.assertTrue(climbs[0] >= 2, "没有真的爬上锅沿");
                context.succeed();
            }
        });
    }

    // ------------------------------------------------------------------ 平地蓄元

    @GameTest(environment = "meridian_brewing_test:golem_furnace_ambient_short", structure = ARENA, maxTicks = 200)
    public void flatLandGathersQiAndThinAreaIsNamed(GameTestHelper context) {
        // 不补真元的平地：自动炉每秒能蓄到一点，照这速度几分钟蓄满一锅，炉窗报「蓄元中」；
        // 这片地方太稀薄时（这里直接置位，平地造不出来）报 ambient_qi，炉窗据此给整句提示。
        Site site = site(context);
        order(site);
        var batch = site.batch();
        double cost = BrewQiPayment.furnaceCost();
        String region = regionQi(context, site.layout());
        FurnaceCooking.gather(site.ports());
        double drawn = batch.qiReserve;
        double seconds = drawn > 0 ? cost / drawn : Double.POSITIVE_INFINITY;
        LOGGER.info("平地蓄元：一秒取到 {}，蓄满一锅约 {} 秒；{}", drawn, Math.round(seconds), region);
        context.assertTrue(drawn > 0 && !batch.ambientThin, "平地不补真元一秒什么都没蓄到或被判太稀薄：" + region);
        context.assertTrue(seconds < 900, "平地蓄满一锅要 " + seconds + " 秒；" + region);
        var token = FurnaceCooking.startShortfall(site.ports(), null);
        context.assertTrue(token.equals(java.util.Optional.of(FurnaceCooking.GATHERING)), "没蓄满却不报蓄元：" + token);
        batch.waiting = token.get();
        var view = FurnaceReadout.view(0, site.ports(), java.util.Set.of(BITTER));
        context.assertTrue(view.getClock().getMissingList().contains(FurnaceCooking.GATHERING),
                "炉窗「缺」里没有 qi_gathering：" + view.getClock().getMissingList());
        batch.ambientThin = true;
        token = FurnaceCooking.startShortfall(site.ports(), null);
        context.assertTrue(token.equals(java.util.Optional.of(FurnaceCooking.AMBIENT_SHORT)),
                "太稀薄时报的不是 ambient_qi：" + token);
        batch.waiting = token.get();
        view = FurnaceReadout.view(0, site.ports(), java.util.Set.of(BITTER));
        context.assertTrue(view.getClock().getMissingList().contains(FurnaceCooking.AMBIENT_SHORT),
                "炉窗「缺」里没有 ambient_qi：" + view.getClock().getMissingList());
        batch.ambientThin = false;
        batch.qiReserve = cost;
        context.assertTrue(FurnaceCooking.startShortfall(site.ports(), null).isEmpty(), "蓄满了仍报缺");
        context.succeed();
    }

    // ------------------------------------------------------------------ 反馈表：先放料再放铜傀儡

    @GameTest(environment = "meridian_brewing_test:golem_furnace_player_loaded", structure = ARENA, maxTicks = ONE_BATCH_TICKS)
    public void golemArrivingAfterPlayerLoadedPotFinishes(GameTestHelper context) {
        // 玩家先在锅沿投好主料、底料，在炉底添好燃料，再放铜傀儡：工人要认出锅里已有的东西，只去拿缺的。
        Site site = site(context);
        var player = BrewingTestPlayers.create(context);
        BrewingTestPlayers.readRecipes(player, BITTER);
        order(site);
        var rim = BrewingStructureGameTest.first(site.layout(), Role.RIM);
        offer(player, site, rim, new ItemStack(Items.WATER_BUCKET));
        ItemStack moss = new ItemStack(BrewingItems.item("dry_moss"), SETS);
        moss.set(BrewingComponents.PREPARED_DAY, PREPARED_DAY);
        offer(player, site, rim, moss);
        offer(player, site, rim, new ItemStack(Items.GLOWSTONE_DUST, SETS));
        for (int coal = 0; coal < SETS; coal++) {
            offer(player, site, site.layout().anchor(), new ItemStack(Items.COAL));
        }
        var pot = site.batch().cauldron;
        context.assertTrue(pot.needed(IngredientSlot.PRIMARY) == 0 && pot.needed(IngredientSlot.BASE) == 0,
                "玩家投的主料、底料没有进锅");
        context.assertTrue(site.batch().fuelSeconds() > 0, "玩家添的燃料没有进炉底");
        BrewingTestPlayers.close(player);
        Container east = site.chest(site.east());
        east.setItem(0, new ItemStack(Items.HONEY_BOTTLE, SETS));
        east.setItem(1, new ItemStack(Items.COBWEB, SETS));
        east.setItem(2, new ItemStack(Items.GLASS_BOTTLE, BOTTLES));
        // 蓄元那几分钟炉火照烧，玩家添的几块煤撑不到起熬，输入箱备上煤让工人续火。
        site.chest(site.west()).setItem(0, new ItemStack(Items.COAL, COAL));
        CopperGolem golem = golem(site);
        Trace trace = new Trace(ONE_BATCH_TICKS);
        context.onEachTick(() -> {
            trace.observe(site, golem);
            var held = golem.getMainHandItem();
            context.assertTrue(!held.is(BrewingItems.item("dry_moss")) && !held.is(Items.GLOWSTONE_DUST),
                    "工人又去拿锅里已有的料");
            if (trace.produced > 0 && site.potions() == trace.produced) {
                trace.log("golemArrivingAfterPlayerLoadedPotFinishes");
                context.succeed();
            }
        });
    }

    /** 锅已舀空：炉还挂着选方时会马上给空锅注水备下一锅，所以空锅和清水都算这一锅收完了。 */
    private static boolean settled(Site site) {
        var state = site.batch().cauldron.state();
        return state == BrewCauldronState.EMPTY || state == BrewCauldronState.WATER;
    }

    private static void offer(net.minecraft.server.level.ServerPlayer player, Site site, BlockPos pos, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        site.ports().use(player, InteractionHand.MAIN_HAND, pos);
    }

    // ------------------------------------------------------------------ 第 6 包最低一档：连续两批

    @GameTest(environment = "meridian_brewing_test:golem_furnace_two_batches", structure = ARENA, maxTicks = TWO_BATCH_TICKS)
    public void oneGolemTwoBatchesInARow(GameTestHelper context) {
        Site site = site(context);
        stock(site, 2);
        order(site);
        CopperGolem golem = golem(site);
        Trace trace = new Trace(TWO_BATCH_TICKS);
        context.onEachTick(() -> {
            trace.observe(site, golem);
            if (site.batch().batchNumber == 2 && trace.produced > BOTTLES
                    && settled(site) && site.potions() == trace.produced) {
                trace.log("oneGolemTwoBatchesInARow");
                context.assertTrue(site.batch().batchNumber == 2, "批号不是 2：" + site.batch().batchNumber);
                context.succeed();
            }
        });
    }

    // ------------------------------------------------------------------ 输出满：等，腾出后恢复

    @GameTest(environment = "meridian_brewing_test:golem_furnace_output_full", structure = ARENA, maxTicks = ONE_BATCH_TICKS)
    public void fullOutputWaitsThenResumes(GameTestHelper context) {
        Site site = site(context);
        stock(site, 1);
        order(site);
        for (BlockPos pos : site.outputs()) {
            Container chest = site.chest(pos);
            for (int slot = 0; slot < CHEST_SLOTS; slot++) {
                chest.setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
            }
        }
        CopperGolem golem = golem(site);
        Trace trace = new Trace(ONE_BATCH_TICKS);
        var still = new Object() {
            Vec3 at;
            int ticks;
            boolean cleared;
        };
        context.onEachTick(() -> {
            trace.observe(site, golem);
            var worker = FurnaceWorker.of(golem);
            if (!still.cleared && worker.status().equals("WAIT:output_full")) {
                if (still.at == null || still.at.distanceTo(golem.position()) > STILL_DISTANCE) {
                    still.at = golem.position();
                    still.ticks = 0;
                }
                still.ticks++;
                context.assertTrue(BrewItemStacks.isBrew(golem.getMainHandItem()), "输出满时手里没拿着成药");
                if (still.ticks >= STILL_TICKS) {
                    int carried = 1 + worker.basket().size();
                    context.assertTrue(carried == trace.produced, "等待时随身成药不是一整锅：" + carried);
                    site.chest(site.outputs().getFirst()).clearContent();
                    still.cleared = true;
                }
            }
            if (still.cleared && site.potions() == trace.produced) {
                trace.log("fullOutputWaitsThenResumes");
                context.succeed();
            }
        });
    }

    // ------------------------------------------------------------------ 重开服：炉和工人的状态

    @GameTest(environment = "meridian_brewing_test:golem_furnace_reload", structure = ARENA, maxTicks = ONE_BATCH_TICKS)
    public void reloadMidWorkKeepsFurnaceAndWorker(GameTestHelper context) {
        // 工人在锅沿放完一批备料、手上拿着下一趟料时，存读一次实体和整份炉登记，接着做完这一锅。
        Site site = site(context);
        stock(site, 1);
        order(site);
        var holder = new Object() {
            CopperGolem golem = golem(site);
            boolean reloaded;
        };
        Trace trace = new Trace(ONE_BATCH_TICKS);
        context.onEachTick(() -> {
            CopperGolem golem = holder.golem;
            trace.observe(site, golem);
            var worker = FurnaceWorker.of(golem);
            if (!holder.reloaded && !site.batch().rimStock.isEmpty() && worker.task() == FurnaceWorker.Task.CLIMB_UP
                    && CopperClimb.of(golem).clinging(golem) && !golem.getMainHandItem().isEmpty()) {
                holder.golem = reload(context, site, golem);
                holder.reloaded = true;
            }
            if (holder.reloaded && trace.produced > 0 && site.potions() == trace.produced) {
                trace.log("reloadMidWorkKeepsFurnaceAndWorker");
                context.succeed();
            }
        });
    }

    private static CopperGolem reload(GameTestHelper context, Site site, CopperGolem golem) {
        var level = context.getLevel();
        ItemStack held = golem.getMainHandItem().copy();
        var worker = FurnaceWorker.of(golem);
        var task = worker.task();
        // 炉登记整份按存档编解码走一遍，换回同一个对象里的内容。
        var ops = RegistryOps.create(NbtOps.INSTANCE, level.registryAccess());
        var register = FurnaceRegister.of(level);
        var encoded = FurnaceRegister.CODEC.encodeStart(ops, register).getOrThrow();
        var decoded = FurnaceRegister.CODEC.parse(ops, encoded).getOrThrow();
        var restored = decoded.batch(site.layout());
        var before = site.batch();
        context.assertTrue(golem.getUUID().equals(restored.worker), "炉登记读回后丢了工人");
        context.assertTrue(stacksEqual(before.rimStock, restored.rimStock)
                && stacksEqual(before.hearthStock, restored.hearthStock), "备料或炉底燃料读回不一致");
        context.assertTrue(before.fuelSeconds() == restored.fuelSeconds()
                && before.cauldron.state() == restored.cauldron.state(), "余燃或锅的阶段读回不一致");
        // 实体：存成 NBT、移除、按存档重建。
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        golem.saveWithoutId(output);
        golem.discard();
        CopperGolem back = EntityTypes.COPPER_GOLEM.create(level, EntitySpawnReason.LOAD);
        back.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
        context.assertTrue(level.addFreshEntity(back), "读回的铜傀儡没进世界");
        var reloaded = FurnaceWorker.of(back);
        context.assertTrue(site.layout().anchor().equals(reloaded.furnace()) && reloaded.task() == task,
                "工人读回后丢了炉或工序：" + reloaded.task());
        context.assertTrue(ItemStack.matches(held, back.getMainHandItem()), "手上的料读回不一致");
        context.assertTrue(CopperClimb.of(back).active(), "半墙读档丢了这一段爬行");
        return back;
    }

    private static boolean stacksEqual(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!ItemStack.matches(a.get(i), b.get(i))) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ 炉坏了：从墙上退下、不丢东西

    @GameTest(environment = "meridian_brewing_test:golem_furnace_broken", structure = ARENA, maxTicks = ONE_BATCH_TICKS)
    public void brokenFurnaceMidClimbRetreatsAndKeepsItems(GameTestHelper context) {
        Site site = site(context);
        stock(site, 1);
        order(site);
        CopperGolem golem = golem(site);
        var state = new Object() {
            BlockPos removed;
            net.minecraft.world.level.block.state.BlockState original;
            ItemStack held;
            long brokenAt;
        };
        Trace trace = new Trace(ONE_BATCH_TICKS);
        context.onEachTick(() -> {
            trace.observe(site, golem);
            var level = context.getLevel();
            if (state.removed == null && CopperClimb.of(golem).clinging(golem)
                    && golem.getY() > site.layout().anchor().getY() + 4 && !golem.getMainHandItem().isEmpty()) {
                // 拆掉它正贴着的一块炉壁（锅沿或炉身）：炉失效，工人应当原路退回地面、手里东西不丢。
                BlockPos touched = touchedBlock(context, golem);
                if (touched == null) {
                    return;
                }
                state.removed = touched;
                state.original = level.getBlockState(touched);
                state.held = golem.getMainHandItem().copy();
                state.brokenAt = context.getTick();
                level.setBlockAndUpdate(touched, Blocks.AIR.defaultBlockState());
            }
            if (state.removed == null) {
                return;
            }
            ItemStack now = golem.getMainHandItem();
            context.assertTrue(golem.isAlive(), "工人死了");
            long items = site.count(List.of(site.west(), site.east()), state.held.getItem()) + now.getCount()
                    + context.getLevel().getEntitiesOfClass(ItemEntity.class, site.ports().bounds().inflate(4))
                    .stream().filter(drop -> drop.getItem().is(state.held.getItem()))
                    .mapToInt(drop -> drop.getItem().getCount()).sum();
            context.assertTrue(items >= state.held.getCount(), "拆炉后手上的料少了");
            if (context.getTick() > state.brokenAt + 40 && golem.onGround() && !CopperClimb.of(golem).active()) {
                context.assertTrue(FurnaceWorker.of(golem).furnace() == null, "炉已失效仍挂着登记");
                context.assertTrue(golem.position().distanceTo(Vec3.atCenterOf(site.layout().anchor())) < 14,
                        "退下后离开了炉边");
                level.setBlockAndUpdate(state.removed, state.original);
                var found = BrewingFurnaces.inspect(level, site.layout().anchor());
                context.assertTrue(found != null && found.check().status() == FurnaceLayout.Status.FORMED,
                        "补回后炉没有重新成形");
                context.succeed();
            }
        });
    }

    private static BlockPos touchedBlock(GameTestHelper context, CopperGolem golem) {
        var level = context.getLevel();
        var box = golem.getBoundingBox().inflate(0.01);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            var blockState = level.getBlockState(pos);
            if (!blockState.isAir() && !blockState.getCollisionShape(level, pos).isEmpty()
                    && !blockState.hasProperty(BlockStateProperties.LIT)) {
                return pos.immutable();
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ 原版铜→外木箱，不回输入箱

    @GameTest(environment = "meridian_brewing_test:golem_furnace_sorting", structure = ARENA, maxTicks = 2400)
    public void idleGolemSortsPotionsAwayFromFurnaceInputs(GameTestHelper context) {
        // 没选方时工人交回原版分拣：从铜箱取成药，送去外面的木箱，不送进离得更近的空输入箱。
        Site site = site(context);
        BlockPos outside = new BlockPos(0, 1, 0);
        context.setBlock(outside, Blocks.CHEST);
        BlockPos outsideAbs = context.absolutePos(outside);
        site.chest(site.outputs().getFirst()).setItem(0,
                BrewItemStacks.create(BITTER, dev.kizuna.meridian.brewing.server.BrewQuality.SUPERIOR,
                        dev.kizuna.meridian.brewing.server.BrewUse.DRINK));
        CopperGolem golem = golem(site);
        context.onEachTick(() -> {
            context.assertTrue(context.getTick() < 2398, "分拣超时：工人 " + FurnaceWorker.of(golem).status()
                    + " 手 " + golem.getMainHandItem() + " @ " + context.relativeVec(golem.position()));
            context.assertTrue(site.count(List.of(site.west(), site.east()), Items.POTION) == 0,
                    "原版分拣把成药送回了输入箱");
            if (site.count(List.of(outsideAbs), Items.POTION) == 1) {
                context.succeed();
            }
        });
    }
}
