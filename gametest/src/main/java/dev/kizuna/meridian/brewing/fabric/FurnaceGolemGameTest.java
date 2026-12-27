package dev.kizuna.meridian.brewing.fabric;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;

/** 用方块搭的三阶药炉由一只铜傀儡照料，用例见 {@link FurnaceGolemCases}。 */
public final class FurnaceGolemGameTest extends FurnaceGolemCases {
    private static final String ENVIRONMENT = "meridian_brewing_test:golem_furnace_";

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
