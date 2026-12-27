package dev.kizuna.meridian.brewing.fabric;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.ARENA;

import dev.kizuna.meridian.brewing.fabric.climb.CopperClimb;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** 整座放下的三阶丹炉由一只铜傀儡守：和用方块搭的炉同一份用例，见 {@link PillKeeperCases}。 */
public final class PillGreatKeeperGameTest extends PillKeeperCases {
    private static final String ENVIRONMENT = "meridian_brewing_test:placed_pill_keeper_";
    /** 占地九格见方：从 (3,1,5) 到 (11,1,13)。 */
    private static final BlockPos CORE = new BlockPos(7, 1, 9);
    /** 紧挨着第一座：从 (12,1,5) 到 (20,1,13)。 */
    private static final BlockPos SECOND_CORE = new BlockPos(16, 1, 9);

    @Override
    @GameTest(environment = ENVIRONMENT + "batch", structure = ARENA, maxTicks = BATCH_TICKS)
    public void golemKeepsWholeBatch(GameTestHelper context) {
        super.golemKeepsWholeBatch(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "carrier", structure = ARENA, maxTicks = CARRIER_TICKS)
    public void carrierGolemLeavesFurnaceBoxesAlone(GameTestHelper context) {
        super.carrierGolemLeavesFurnaceBoxesAlone(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "neighbour", structure = ARENA, maxTicks = BUSY_TICKS)
    public void boundKeeperIsNotTakenByNeighbourFurnace(GameTestHelper context) {
        super.boundKeeperIsNotTakenByNeighbourFurnace(context);
    }

    @Override
    @GameTest(environment = ENVIRONMENT + "hauler", structure = ARENA, maxTicks = CARRIER_TICKS)
    public void keeperlessFurnaceRecruitsHaulingGolem(GameTestHelper context) {
        super.keeperlessFurnaceRecruitsHaulingGolem(context);
    }

    @Override
    BlockPos core() {
        return CORE;
    }

    @Override
    BlockPos second() {
        return SECOND_CORE;
    }

    @Override
    BlockPos spawn() {
        return CORE.south(6);
    }

    @Override
    void stand(GameTestHelper context, BlockPos core, boolean soul) {
        place(context.getLevel(), context.absolutePos(core), Direction.SOUTH, true, soul);
    }

    @Override
    BlockPos box(GameTestHelper context, boolean input) {
        var formed = PillFurnaceModel.THIRD_TIER.formed(context.absolutePos(CORE), Direction.SOUTH);
        return (input ? formed.inputs() : formed.outputs()).getFirst();
    }

    @Override
    double astray(GameTestHelper context, CopperGolem golem, PillKeeperWorker.Action action) {
        // 站在炉门前的踏台上，不挂墙。
        context.assertFalse(CopperClimb.of(golem).hanging(), "做动作时还挂在墙上：" + action);
        var formed = PillFurnaceModel.THIRD_TIER.formed(context.absolutePos(CORE), Direction.SOUTH);
        return golem.position().distanceTo(formed.station().orElseThrow().at());
    }

    /** 不经过人，直接立一座三阶丹炉；{@code ready} 时四口火都点着、药箱丹盒摆好。 */
    static void place(ServerLevel level, BlockPos core, Direction facing, boolean ready, boolean soul) {
        BlockState state = AlchemyRegistry.PILL_FURNACE_LV3.defaultBlockState()
                .setValue(PlacedFurnaceBlock.FACING, facing);
        level.setBlockAndUpdate(core, state);
        AlchemyRegistry.PILL_FURNACE_LV3.placeParts(level, core, state);
        if (!ready) {
            return;
        }
        var formed = PillFurnaceModel.THIRD_TIER.formed(core, facing);
        for (BlockPos fire : formed.fires()) {
            level.setBlockAndUpdate(fire, level.getBlockState(fire).setValue(PlacedFurnacePart.LIT, true)
                    .setValue(PillGreatFireBlock.SOUL, soul));
        }
        formed.inputs().forEach(pos -> level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState()));
        formed.outputs().forEach(pos -> level.setBlockAndUpdate(pos,
                Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState()));
    }
}
