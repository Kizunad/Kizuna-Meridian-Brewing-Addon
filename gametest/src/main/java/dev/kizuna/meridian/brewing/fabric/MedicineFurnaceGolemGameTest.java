package dev.kizuna.meridian.brewing.fabric;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;

/** 整座放下的三阶药炉由一只铜傀儡照料：和旧炉同一份用例，见 {@link FurnaceGolemCases}。 */
public final class MedicineFurnaceGolemGameTest extends FurnaceGolemCases {
    private static final String ENVIRONMENT = "meridian_brewing_test:placed_golem_furnace_";

    @Override
    FurnaceLayout yard(GameTestHelper context, String suffix, BlockPos center, Mirror mirror, Rotation rotation) {
        return MedicineFurnaceYards.place(context, suffix, center, rotation);
    }

    @Override
    double high() {
        // 整座炉只有四格高，爬过一半就算。
        return 2;
    }

    @Override
    BlockPos spawn(FurnaceLayout layout, BlockPos west) {
        // 整座炉的进料箱和出药箱只隔一格，站在箱子边上，炉子还没招到人，它就按原版的习惯先去翻出药箱了；放到炉前空地上。
        return layout.anchor().north(6);
    }

    @Override
    void mend(GameTestHelper context, BlockPos removed, BlockState original) {
        MedicineFurnaceYards.place(context, "lv3-auto", new BlockPos(8, 0, 8), Rotation.NONE);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "climb", structure = ARENA, maxTicks = 2400)
    public void golemClimbsCleanBoilerToRimAndBack(GameTestHelper context) {
        super.golemClimbsCleanBoilerToRimAndBack(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "idle", structure = ARENA, maxTicks = 400)
    public void noGolemNoClockNoFuel(GameTestHelper context) {
        super.noGolemNoClockNoFuel(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "whole_batch", structure = ARENA, maxTicks = ONE_BATCH_TICKS)
    public void oneGolemBrewsWholeBatch(GameTestHelper context) {
        super.oneGolemBrewsWholeBatch(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "ambient_short", structure = ARENA, maxTicks = 200)
    public void flatLandGathersQiAndThinAreaIsNamed(GameTestHelper context) {
        super.flatLandGathersQiAndThinAreaIsNamed(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "player_loaded", structure = ARENA, maxTicks = ONE_BATCH_TICKS)
    public void golemArrivingAfterPlayerLoadedPotFinishes(GameTestHelper context) {
        super.golemArrivingAfterPlayerLoadedPotFinishes(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "two_batches", structure = ARENA, maxTicks = TWO_BATCH_TICKS)
    public void oneGolemTwoBatchesInARow(GameTestHelper context) {
        super.oneGolemTwoBatchesInARow(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "output_full", structure = ARENA, maxTicks = ONE_BATCH_TICKS)
    public void fullOutputWaitsThenResumes(GameTestHelper context) {
        super.fullOutputWaitsThenResumes(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "reload", structure = ARENA, maxTicks = ONE_BATCH_TICKS)
    public void reloadMidWorkKeepsFurnaceAndWorker(GameTestHelper context) {
        super.reloadMidWorkKeepsFurnaceAndWorker(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "broken", structure = ARENA, maxTicks = ONE_BATCH_TICKS)
    public void brokenFurnaceMidClimbRetreatsAndKeepsItems(GameTestHelper context) {
        super.brokenFurnaceMidClimbRetreatsAndKeepsItems(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "holding", structure = ARENA, maxTicks = 2400)
    public void golemHoldingPotionReturnsItWhenOrdered(GameTestHelper context) {
        super.golemHoldingPotionReturnsItWhenOrdered(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "sorting", structure = ARENA, maxTicks = 2400)
    public void idleGolemSortsPotionsAwayFromFurnaceInputs(GameTestHelper context) {
        super.idleGolemSortsPotionsAwayFromFurnaceInputs(context);
    }
}
