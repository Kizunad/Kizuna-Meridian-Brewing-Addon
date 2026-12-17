package dev.kizuna.meridian.brewing.fabric.climb;

import com.mojang.logging.LogUtils;
import dev.kizuna.meridian.brewing.fabric.GolemYards;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class CopperClimbGameTest {
    private static final String SITE = "meridian_brewing_test:climb_site";
    /** 爬墙用例单独一批：别的批次里成形的三级炉会把 32 格内的空闲铜傀儡招去当工人。 */
    private static final String ALONE = "meridian_brewing_test:copper_climb";
    private static final int TIMEOUT = 600;
    private static final int WALL_HEIGHT = 8;
    private static final int STACK = 16;
    private static final int CUT_HEIGHT = 5;
    private static final int MID_WALL = 3;
    private static final int REPAIR_DELAY = 15;
    private static final int MEMORY_TICKS = 40;
    private static final double TOUCH = 0.00001;
    private static final BlockPos PILLAR = new BlockPos(4, 1, 4);
    private static final BlockPos BASE = PILLAR.west();

    @GameTest(environment = ALONE, structure = SITE, maxTicks = TIMEOUT)
    public void eightBlockWall(GameTestHelper context) {
        wall(context);
        Trip trip = new Trip(context, BASE, PILLAR.above(WALL_HEIGHT));
        context.onEachTick(trip::observe);
    }

    @GameTest(environment = ALONE, structure = SITE, maxTicks = TIMEOUT)
    public void overhangRoundTrip(GameTestHelper context) {
        // 三格宽的顶盖四边都超出立柱，必须接触底沿才上得去。
        wall(context);
        BlockPos top = PILLAR.above(WALL_HEIGHT);
        for (BlockPos cell : BlockPos.betweenClosed(top.north().west(), top.south().east())) {
            // 三格宽顶盖。
            context.setBlock(cell, Blocks.STONE);
        }
        Trip trip = new Trip(context, BASE, top.west().above());
        context.onEachTick(trip::observe);
    }

    @GameTest(environment = ALONE, structure = SITE, maxTicks = TIMEOUT)
    public void removedWallWaitsUntilRepair(GameTestHelper context) {
        wall(context);
        Trip trip = new Trip(context, BASE, PILLAR.above(WALL_HEIGHT));
        BlockPos cut = PILLAR.above(CUT_HEIGHT);
        context.onEachTick(new Runnable() {
            private boolean cutMade;
            private long repairAt;
            private Vec3 stopped;

            public void run() {
                if (!cutMade && trip.aboveBase() > MID_WALL) {
                    context.setBlock(cut, Blocks.AIR);
                    cutMade = true;
                }
                if (cutMade && repairAt == 0 && trip.status() == CopperClimb.Status.ROUTE_BROKEN) {
                    stopped = trip.golem.position();
                    repairAt = context.getTick() + REPAIR_DELAY;
                }
                if (repairAt > 0 && context.getTick() <= repairAt) {
                    context.assertTrue(stopped.equals(trip.golem.position()), "断路等待时仍在移动");
                    if (context.getTick() == repairAt) {
                        context.setBlock(cut, Blocks.STONE);
                    }
                }
                context.assertTrue(!cutMade || repairAt > 0 || trip.aboveBase() <= CUT_HEIGHT + TOUCH,
                        "没有报告断路就越过拆除处");
                trip.observe();
            }
        });
    }

    @GameTest(environment = ALONE, structure = SITE, maxTicks = TIMEOUT)
    public void solidAtTargetStopsBeforeEntry(GameTestHelper context) {
        wall(context);
        BlockPos top = PILLAR.above(WALL_HEIGHT);
        Trip trip = new Trip(context, BASE, top);
        context.onEachTick(new Runnable() {
            private long blockedAt;

            public void run() {
                if (blockedAt == 0 && trip.aboveBase() > MID_WALL) {
                    context.setBlock(top, Blocks.STONE);
                    blockedAt = context.getTick();
                }
                if (blockedAt > 0 && context.getTick() == blockedAt + REPAIR_DELAY) {
                    context.assertTrue(trip.status() == CopperClimb.Status.TARGET_BLOCKED, "未拒绝实体占用目标格");
                    context.setBlock(top, Blocks.AIR);
                }
                trip.observe();
            }
        });
    }

    @GameTest(environment = ALONE, structure = SITE, maxTicks = TIMEOUT)
    public void saveReloadOnWall(GameTestHelper context) {
        wall(context);
        Trip trip = new Trip(context, BASE, PILLAR.above(WALL_HEIGHT));
        context.onEachTick(new Runnable() {
            private boolean restored;

            public void run() {
                if (!restored && trip.aboveBase() > MID_WALL) {
                    trip.reload();
                    restored = true;
                }
                trip.observe();
            }
        });
    }

    @GameTest(environment = ALONE, structure = SITE, maxTicks = TIMEOUT)
    public void transportBrainYieldsAndResumes(GameTestHelper context) {
        wall(context);
        BlockPos target = PILLAR.above(WALL_HEIGHT);
        CopperGolem golem = context.spawn(EntityTypes.COPPER_GOLEM, BASE);
        var climb = CopperClimb.of(golem);
        climb.roundTrip(golem, context.absolutePos(target));
        var brain = golem.getBrain();
        var memory = MemoryModuleType.TRANSPORT_ITEMS_COOLDOWN_TICKS;
        brain.setMemoryWithExpiry(memory, MEMORY_TICKS, MEMORY_TICKS);
        context.onEachTick(() -> {
            // 贴墙时原版大脑整段停住：搬运冷却的记忆值和剩余时钟都不许动。交还以后大脑恢复推进，
            // 记忆值或时钟总会变（原版按值倒数、按时钟过期，找不到箱子还会重设成 140 刻冷却）。
            long remaining = brain.getTimeUntilExpiry(memory);
            var value = brain.getMemory(memory);
            boolean untouched = remaining == MEMORY_TICKS && value.isPresent() && value.get() == MEMORY_TICKS;
            context.assertTrue(context.getTick() < TIMEOUT - 1, "往返超时：状态 " + climb.status()
                    + " 位置 " + context.relativeVec(golem.position()) + " 冷却记忆 " + value + " 剩 " + remaining);
            if (climb.active()) {
                context.assertTrue(untouched, "贴墙时原版搬运大脑仍在运行：冷却记忆 " + value + " 剩 " + remaining);
            } else if (!untouched) {
                context.assertTrue(climb.status() == CopperClimb.Status.COMPLETE, "未完成往返就交还搬运");
                context.succeed();
            }
        });
    }

    private static void wall(GameTestHelper context) {
        // 前几批留下的药炉、丹炉还在招工，爬墙的傀儡会被招走（见 GolemYards）。
        GolemYards.retireStandingFurnaces(context.getLevel(), context.absolutePos(PILLAR));
        context.setBlock(BASE.below(), Blocks.STONE);
        for (int dy = 0; dy < WALL_HEIGHT; dy++) {
            context.setBlock(PILLAR.above(dy), Blocks.STONE);
        }
    }

    private static final class Trip {
        final GameTestHelper context;
        final BlockPos target;
        final Vec3 home;
        final List<Vec3> outbound = new ArrayList<>();
        CopperGolem golem;
        Vec3 previous;
        boolean reached;

        Trip(GameTestHelper context, BlockPos start, BlockPos target) {
            this.context = context;
            this.target = context.absolutePos(target);
            golem = context.spawn(EntityTypes.COPPER_GOLEM, start);
            golem.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT, STACK));
            home = golem.position();
            previous = home;
            var result = CopperClimb.of(golem).roundTrip(golem, this.target);
            context.assertTrue(result == CopperClimb.Status.SEARCHING, "起爬失败 " + result + " " + home);
        }

        double aboveBase() {
            return golem.getY() - home.y;
        }

        CopperClimb.Status status() {
            return CopperClimb.of(golem).status();
        }

        void observe() {
            // 直接问原版世界碰撞，独立于规划器的面和节点。
            Vec3 here = golem.position();
            context.assertTrue(context.getTick() < TIMEOUT - 1, "往返超时：状态 " + status() + " 位置 "
                    + context.relativeVec(here) + (reached ? " 已到顶" : " 未到顶"));
            AABB box = golem.getBoundingBox();
            var level = context.getLevel();
            context.assertTrue(!level.getBlockCollisions(golem, box.deflate(TOUCH)).iterator().hasNext(),
                    "身体穿进实心块 " + here);
            context.assertTrue(level.getBlockCollisions(golem, box.inflate(TOUCH)).iterator().hasNext(),
                    "途中脱离所有方块 " + here);
            double step = here.distanceTo(previous);
            context.assertTrue(step <= CopperClimb.speed(golem) + TOUCH, "一步跳离原路 " + context.relativeVec(previous)
                    + " -> " + context.relativeVec(here) + " 步长 " + step + " 状态 " + status());
            previous = here;
            ItemStack held = golem.getMainHandItem();
            context.assertTrue(held.is(Items.WHEAT) && held.getCount() == STACK, "手持药材发生变化");
            if (!reached) {
                outbound.add(here);
            }
            var state = status();
            if (state == CopperClimb.Status.AT_TARGET && !reached) {
                context.assertTrue(BlockPos.containing(here).equals(target), "尚未到目标格");
                LogUtils.getLogger().info("贴面往返到顶 {}，上行 {} 刻", context.relativeVec(here), context.getTick());
                reached = true;
            }
            if (!CopperClimb.of(golem).active()) {
                context.assertTrue(reached && state == CopperClimb.Status.COMPLETE, "途中终止 " + state);
                context.assertTrue(home.distanceTo(here) < TOUCH, "回程没有落在起始点");
                context.succeed();
            }
        }

        void reload() {
            var level = context.getLevel();
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            golem.saveWithoutId(output);
            golem.discard();
            var restored = EntityTypes.COPPER_GOLEM.create(level, EntitySpawnReason.LOAD);
            var input = TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult());
            restored.load(input);
            context.assertTrue(level.addFreshEntity(restored), "读回的实体没有进入世界");
            golem = restored;
            context.assertTrue(CopperClimb.of(golem).active() && status() != CopperClimb.Status.AT_TARGET,
                    "半墙读档丢失去程");
        }
    }
}
