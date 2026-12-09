package dev.kizuna.meridian.brewing.fabric;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;
import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.place;

import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Role;
import dev.kizuna.meridian.brewing.server.BrewCauldronState;
import dev.kizuna.meridian.brewing.server.BrewForm;
import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.IngredientSlot;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;

/**
 * 反馈表 12-03：「三级自动炼药装置铜傀儡检测不到已经放进去的东西」。
 * 照玩家的做法：先在锅沿添水、投主料和底料，在炉底添燃料，选方，最后在炉边放一只铜傀儡。
 * 只用主线已有的接口写，主线上也能跑：主线上炉一直停在「等铜傀儡」，这一锅永远开不了熬。
 */
public final class FurnaceFeedbackGameTest {
    private static final String ALONE = "meridian_brewing_test:golem_furnace_feedback";
    private static final BlockPos LARGE = new BlockPos(8, 0, 8);
    private static final int YARD = 21;
    private static final int SETS = 4;
    private static final int BOTTLES = 16;
    private static final int COAL = 4;
    private static final long PREPARED_DAY = 0L;
    private static final UUID SELECTOR = UUID.fromString("00000000-0000-0000-0000-0000000feed5");

    @GameTest(structure = ARENA, environment = ALONE, maxTicks = 12_000)
    public void golemPlacedAfterPlayerLoadedPotStartsBrew(GameTestHelper context) {
        var level = context.getLevel();
        for (int x = 0; x < YARD; x++) {
            for (int z = 0; z < YARD; z++) {
                context.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            }
        }
        var layout = place(context, "lv3-auto", LARGE, Mirror.NONE, Rotation.NONE);
        // 玩家第一次点炉会经 inspect 把炉记进登记表，之后每秒的炉况检查才会走到这只炉。
        var found = BrewingFurnaces.inspect(level, layout.anchor());
        context.assertTrue(found != null && found.check().status() == FurnaceLayout.Status.FORMED, "三级炉未成形");
        FurnaceGolemGameTest.clearStrayGolems(level, layout);
        var ports = FurnacePorts.of(level, layout);
        var batch = ports.batch();
        batch.next = new FurnaceOrder(BrewKind.BITTER_YELLOW, BrewForm.DRINK, SELECTOR);
        batch.version++;
        ServerPlayer player = BrewingTestPlayers.create(context);
        BrewingTestPlayers.readRecipes(player, BrewKind.BITTER_YELLOW);
        BlockPos rim = BrewingStructureGameTest.first(layout, Role.RIM);
        offer(player, ports, rim, new ItemStack(Items.WATER_BUCKET));
        ItemStack moss = new ItemStack(BrewingItems.item("dry_moss"), SETS);
        moss.set(BrewingComponents.PREPARED_DAY, PREPARED_DAY);
        offer(player, ports, rim, moss);
        offer(player, ports, rim, new ItemStack(Items.GLOWSTONE_DUST, SETS));
        for (int coal = 0; coal < COAL; coal++) {
            offer(player, ports, layout.anchor(), new ItemStack(Items.COAL));
        }
        var pot = batch.cauldron;
        context.assertTrue(pot.needed(IngredientSlot.PRIMARY) == 0 && pot.needed(IngredientSlot.BASE) == 0
                && batch.fuelSeconds() > 0, "玩家投的料或燃料没有进炉");
        BrewingTestPlayers.close(player);
        // 西侧输入箱旁、炉底板上放铜傀儡，离两只输入箱都在原版搜箱范围内。
        BlockPos input = layout.pattern().cells().stream().filter(cell -> cell.role() == Role.INPUTS)
                .map(layout::world).min((a, b) -> Integer.compare(a.getX(), b.getX())).orElseThrow();
        // 苦黄膏起熬还要药引蜂蜜瓶，玩家没投的放进东侧输入箱，等傀儡去取；西侧箱多放一份干苔，核它不重复取锅里已有的料。
        BlockPos east = layout.pattern().cells().stream().filter(cell -> cell.role() == Role.INPUTS)
                .map(layout::world).max((a, b) -> Integer.compare(a.getX(), b.getX())).orElseThrow();
        var eastChest = (net.minecraft.world.Container) level.getBlockEntity(east);
        eastChest.setItem(0, new ItemStack(Items.HONEY_BOTTLE, SETS));
        eastChest.setItem(1, new ItemStack(Items.COBWEB, SETS));
        // 工人起熬前要把出货用的空瓶也备上锅沿（起熬后它守锅不下去），玩家没放空瓶就一直等空瓶。
        eastChest.setItem(2, new ItemStack(Items.GLASS_BOTTLE, BOTTLES));
        var westChest = (net.minecraft.world.Container) level.getBlockEntity(input);
        ItemStack spare = new ItemStack(BrewingItems.item("dry_moss"), SETS);
        spare.set(BrewingComponents.PREPARED_DAY, PREPARED_DAY);
        westChest.setItem(0, spare);
        // 蓄元那几分钟炉火照烧，玩家添的几块煤撑不到起熬，西侧箱备上煤让工人续火。
        westChest.setItem(1, new ItemStack(Items.COAL, 16));
        var golem = context.spawn(EntityTypes.COPPER_GOLEM, FurnaceGolemGameTest.inTest(context, input.east()));
        context.onEachTick(() -> {
            var held = golem.getMainHandItem();
            context.assertTrue(!held.is(BrewingItems.item("dry_moss")) && !held.is(Items.GLOWSTONE_DUST),
                    "工人又去拿锅里已有的料：" + held);
            if (pot.state() == BrewCauldronState.BREWING) {
                context.succeed();
            }
        });
        context.runAfterDelay(11_999, () -> context.fail(
                "放了铜傀儡十分钟，锅还停在 " + pot.state() + "，炉在等：" + batch.waiting + "；登记工人 "
                        + (golem.getUUID().equals(batch.worker) ? "是它" : String.valueOf(batch.worker)) + "，工序 "
                        + FurnaceWorker.of(golem).status() + "，爬 " + dev.kizuna.meridian.brewing.fabric.climb.CopperClimb
                        .of(golem).status() + " @ " + context.relativeVec(golem.position()) + "，区域真元 "
                        + FurnaceGolemGameTest.regionQi(context, layout)));
    }

    private static void offer(ServerPlayer player, FurnacePorts ports, BlockPos pos, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        ports.use(player, InteractionHand.MAIN_HAND, pos);
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }
}
