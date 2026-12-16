package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.alchemy.HumanPillGrowth;
import dev.kizuna.meridian.brewing.fabric.alchemy.PillRecipes;
import dev.kizuna.meridian.brewing.server.BrewActionResult;
import dev.kizuna.meridian.brewing.server.BrewKind;
import dev.kizuna.meridian.brewing.server.BrewQuality;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillGrowth;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

/**
 * 丹炉炉心坐在魂火营火上，用测试数据包里的速成丹方 test_quick（文火 2 秒、武火 4 秒、温养 3 秒、不耗元）走完一炉。
 */
public final class PillFurnaceGameTest {
    private static final String RECIPE = "test_quick";
    private static final BlockPos FIRE = new BlockPos(1, 1, 1);
    private static final BlockPos CORE = FIRE.above();
    private static final int INTO_STRONG_FIRE = 60;
    private static final int STRONG_FIRE_DONE = 90;
    private static final int TEMPERING_DONE = 90;
    private static final int TIMEOUT = 400;
    private static final int SUPERIOR_YIELD = 3;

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
        core.advance(player);
        context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "起火后不在文火：" + state(core));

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

        context.setBlock(FIRE, Blocks.SOUL_CAMPFIRE);
        core.advance(player);
        context.assertTrue(state(core) == PillFurnace.State.GENTLE_FIRE, "换魂火后该能起火：" + state(core));
        core.forceOpen(player);
        List<ItemStack> drops = drops(context);
        context.assertTrue(drops.size() == 1 && drops.getFirst().is(AlchemyRegistry.PILL_DROSS),
                "提前开炉该只出丹渣：" + drops);
        context.assertTrue(context.getBlockState(CORE).is(AlchemyRegistry.PILL_FURNACE), "丹炉不该被炸掉");
        BrewingTestPlayers.close(player);
        context.succeed();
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
