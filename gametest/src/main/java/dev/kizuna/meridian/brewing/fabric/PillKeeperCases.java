package dev.kizuna.meridian.brewing.fabric;

import com.mojang.logging.LogUtils;
import dev.kizuna.meridian.brewing.fabric.climb.CopperClimb;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;

/**
 * 一只铜傀儡守三阶丹炉：守完一整炉、别的傀儡不碰炉子的箱子、两座炉不抢人、搬货的傀儡会被招来。
 * 用方块搭的炉（{@link PillKeeperGameTest}）和整座放下的炉（{@link PillGreatKeeperGameTest}）跑同一份用例。
 * 每个用例单独一个测试环境：成形的炉按 32 格搜箱盒招工，同批的场地会互相抢傀儡。
 */
abstract class PillKeeperCases {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String RECIPE = "test_keeper";
    private static final int YARD = 21;
    static final int FORM_TICKS = 25;
    static final int BATCH_TICKS = 4_800;
    private static final double GAP_TOLERANCE = 0.02;
    /** 普通搬运傀儡的场边箱子和出生点：在炉体南面，离丹盒、药箱都在它的搜箱范围里。 */
    private static final BlockPos CARRIER_SOURCE = new BlockPos(14, 1, 17);
    private static final BlockPos CARRIER_TARGET = new BlockPos(18, 1, 17);
    private static final BlockPos CARRIER_SPAWN = new BlockPos(16, 1, 14);
    /** 送完一趟以后再看的刻数：原版搬运傀儡两趟之间要歇一阵，这段时间够它再挑一次箱子。 */
    private static final int WATCH_AFTER_DELIVERY = 400;
    static final int CARRIER_TICKS = 2_400;
    /** 起火后看多久：守炉用例里傀儡第 222 刻前后挂上墙，看到挂墙再多看一段。 */
    static final int BUSY_TICKS = 1_200;
    private static final int WATCH_AFTER_HANG = 100;
    /** 搬运傀儡场边的两只箱子离得远，搬一趟要走十几格，炉子在它半路上成形。 */
    private static final BlockPos HAUL_SOURCE = new BlockPos(1, 1, 18);
    private static final BlockPos HAUL_TARGET = new BlockPos(19, 1, 18);
    private static final BlockPos HAUL_SPAWN = new BlockPos(2, 1, 16);
    private static final int HAUL_STACK = 8;

    // ------------------------------------------------------------------ 两种炉各自的摆法

    /** 炉心在场地里的位置；正面都朝南，南面留出傀儡和人站的地方。 */
    abstract BlockPos core();

    /** 第二座炉的炉心：和第一座并排，离第一座的傀儡远在 35 格招工范围里。 */
    abstract BlockPos second();

    /** 守炉傀儡出生的地方，在炉前地面上。 */
    abstract BlockPos spawn();

    /** 正面朝南立一座三阶炉，四口火都点着，药箱、丹盒摆好；{@code soul} 是阴火。 */
    abstract void stand(GameTestHelper context, BlockPos core, boolean soul);

    /** 药箱或丹盒的世界坐标。 */
    abstract BlockPos box(GameTestHelper context, boolean input);

    /** 正做着动作的傀儡离该在的地方差多少格；姿势不对直接报错。 */
    abstract double astray(GameTestHelper context, CopperGolem golem, PillKeeperWorker.Action action);

    // ------------------------------------------------------------------ 傀儡守一炉

    public void golemKeepsWholeBatch(GameTestHelper context) {
        // 人投主药、起火；傀儡取辅药引药、爬到炉心前挂住，按时窗投药、封炉、开炉取丹，下来把丹放进丹盒。
        ground(context);
        stand(context, core(), true);
        ServerLevel level = context.getLevel();
        clearStrayGolems(level, context.absolutePos(core()));
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity core = context.getBlockEntity(core(), PillFurnaceBlockEntity.class);
        BlockPos stores = box(context, true);
        BlockPos pillBox = box(context, false);
        Container input = (Container) level.getBlockEntity(stores);
        input.setItem(0, new ItemStack(Items.GLOW_BERRIES, 2));
        input.setItem(1, new ItemStack(Items.GLOWSTONE_DUST, 2));
        CopperGolem golem = context.spawn(EntityTypes.COPPER_GOLEM, spawn());
        List<String> trace = new ArrayList<>();
        double[] astray = {Double.NaN, Double.NaN, Double.NaN};
        context.runAfterDelay(FORM_TICKS, () -> {
            context.assertTrue(core.formed().isPresent(), "三阶炉没认出来");
            context.assertTrue(golem.getUUID().equals(core.keeper()), "傀儡没被这座炉招去");
            core.feed(player, new ItemStack(Items.DRIED_KELP));
            core.feed(player, new ItemStack(Items.WHEAT_SEEDS));
            core.advance(player);
            context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "起火后不在文火：" + state(core));
        });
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
            if (slot >= 0 && Double.isNaN(astray[slot])) {
                astray[slot] = astray(context, golem, keeper.action());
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
            for (int i = 0; i < astray.length; i++) {
                context.assertTrue(astray[i] < GAP_TOLERANCE, "第 " + i + " 段动作站偏了 " + astray[i]);
            }
            ItemStack pill = first(level, pillBox, AlchemyRegistry.PILL);
            context.assertTrue(RECIPE.equals(pill.get(AlchemyRegistry.PILL_RECIPE)), "丹上没记丹方");
            LOGGER.info("守丹炉时间线：{}", String.join(" | ", trace));
            BrewingTestPlayers.close(player);
        });
    }

    // ------------------------------------------------------------------ 别的傀儡不碰炉子的箱子

    public void carrierGolemLeavesFurnaceBoxesAlone(GameTestHelper context) {
        // 炉子招了守炉傀儡以后，旁边再放一只普通搬运傀儡。丹盒（铜箱）里放丹，药箱换成铜箱放药；
        // 场边另有一只铜箱放圆石、一只木箱空着。它该把圆石搬进木箱，丹和药一样不动。
        ground(context);
        stand(context, core(), true);
        ServerLevel level = context.getLevel();
        clearStrayGolems(level, context.absolutePos(core()));
        BlockPos stores = box(context, true);
        BlockPos pillBox = box(context, false);
        context.setBlock(context.relativePos(stores), Blocks.COPPER_CHEST.weathering().unaffected());
        ((Container) level.getBlockEntity(stores)).setItem(0, new ItemStack(Items.GLOW_BERRIES, 4));
        ((Container) level.getBlockEntity(pillBox)).setItem(0, new ItemStack(AlchemyRegistry.PILL, 3));
        context.setBlock(CARRIER_SOURCE, Blocks.COPPER_CHEST.weathering().unaffected());
        context.setBlock(CARRIER_TARGET, Blocks.CHEST);
        Container source = (Container) level.getBlockEntity(context.absolutePos(CARRIER_SOURCE));
        source.setItem(0, new ItemStack(Items.COBBLESTONE, 8));
        BlockPos target = context.absolutePos(CARRIER_TARGET);
        PillFurnaceBlockEntity core = context.getBlockEntity(core(), PillFurnaceBlockEntity.class);
        CopperGolem keeper = context.spawn(EntityTypes.COPPER_GOLEM, spawn());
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

    public void boundKeeperIsNotTakenByNeighbourFurnace(GameTestHelper context) {
        // 现状钉住：已经绑在 A 炉的守炉傀儡，不管闲着还是在干活，旁边新成形、缺人手的 B 炉都招不走它；
        // B 炉只招空闲（没绑任何炉）的傀儡，这里没有，就一直空着。
        ground(context);
        stand(context, core(), true);
        ServerLevel level = context.getLevel();
        clearStrayGolems(level, context.absolutePos(core()));
        ServerPlayer player = BrewingTestPlayers.create(context);
        learn(player);
        PillFurnaceBlockEntity first = context.getBlockEntity(core(), PillFurnaceBlockEntity.class);
        Container input = (Container) level.getBlockEntity(box(context, true));
        input.setItem(0, new ItemStack(Items.GLOW_BERRIES, 2));
        input.setItem(1, new ItemStack(Items.GLOWSTONE_DUST, 2));
        CopperGolem golem = context.spawn(EntityTypes.COPPER_GOLEM, spawn());
        PillFurnaceBlockEntity[] second = {null};
        long[] hung = {-1};
        List<String> trace = new ArrayList<>();
        context.runAfterDelay(FORM_TICKS, () -> {
            context.assertTrue(first.formed().isPresent(), "A 炉没认出来");
            context.assertTrue(golem.getUUID().equals(first.keeper()), "傀儡没被 A 炉招去");
            // A 炉还没起火、傀儡闲着的时候摆 B 炉。
            stand(context, second(), false);
            second[0] = context.getBlockEntity(second(), PillFurnaceBlockEntity.class);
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
            context.assertTrue(context.absolutePos(core()).equals(keeper.core()),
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

    public void keeperlessFurnaceRecruitsHaulingGolem(GameTestHelper context) {
        // 现状钉住：玩家自己放着搬箱子的普通铜傀儡（没绑任何炉），附近成形一座缺守炉傀儡的三阶炉，会被招去守炉，
        // 招的时候手上那趟货不丢：先送到，炉上没活时照旧回去搬箱子。
        ground(context);
        ServerLevel level = context.getLevel();
        clearStrayGolems(level, context.absolutePos(core()));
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
                    stand(context, core(), false);
                    core[0] = context.getBlockEntity(core(), PillFurnaceBlockEntity.class);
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
            context.assertTrue(context.absolutePos(core()).equals(PillKeeperWorker.of(hauler).core()), "傀儡没绑在这座炉上");
            context.assertTrue(count(level, target, Items.COBBLESTONE) == HAUL_STACK, "圆石还没全送到木箱");
        });
    }

    // ------------------------------------------------------------------ 夹具

    static void ground(GameTestHelper context) {
        for (int x = 0; x < YARD; x++) {
            for (int z = 0; z < YARD; z++) {
                context.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
    }

    static int count(ServerLevel level, BlockPos pos, net.minecraft.world.item.Item item) {
        Container container = (Container) level.getBlockEntity(pos);
        int total = 0;
        for (ItemStack stack : container) {
            if (stack.is(item)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    static ItemStack first(ServerLevel level, BlockPos pos, net.minecraft.world.item.Item item) {
        for (ItemStack stack : (Container) level.getBlockEntity(pos)) {
            if (stack.is(item)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    /** 前几批留下的铜傀儡、还登记着的三级药炉会抢傀儡：清掉招工范围里的傀儡，撤掉别的药炉登记。 */
    static void clearStrayGolems(ServerLevel level, BlockPos core) {
        GolemYards.retireOtherPillFurnaces(level, core, core);
        GolemYards.retireOtherBrewingFurnaces(level, null);
        for (CopperGolem stray : level.getEntitiesOfClass(CopperGolem.class, new AABB(core).inflate(40, 12, 40))) {
            stray.discard();
        }
    }

    static void learn(ServerPlayer player) {
        BrewBodyHost.Binding binding = BrewBodyHost.observe(player).found().orElseThrow();
        var activity = BodyActivity.newBuilder();
        PillKnowledge.write(activity, List.of(RECIPE));
        BrewBodyHost.activity(binding, activity.build());
    }

    static PillFurnace.State state(PillFurnaceBlockEntity core) {
        return core.furnace().map(PillFurnace::state).orElse(null);
    }
}
