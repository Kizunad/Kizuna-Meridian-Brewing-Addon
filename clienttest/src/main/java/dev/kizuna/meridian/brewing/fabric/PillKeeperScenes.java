package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.climb.CopperClimb;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/**
 * 客户端实拍「铜傀儡守三阶丹炉」用的服务端一侧：按角色格临时摆一座炉（测试夹具，不是 Agent 搭的样子）、
 * 生一只铜傀儡、人投主药起火，以及每刻读傀儡在做什么。只在 clienttest 里用。
 */
public final class PillKeeperScenes {
    /** 用正式丹方养心丹（阳火）：文火 40 秒、武火 60 秒、温养 120 秒。 */
    public static final String RECIPE = "yangxin";

    private PillKeeperScenes() {
    }

    /** 炉心在 {@code core}，正面朝南；地面一层石头垫平。 */
    public static void build(ServerLevel level, BlockPos core) {
        PillFurnaceForm.fixture(PillFurnaceForm.THIRD_TIER, 0, false).forEach((offset, role) -> {
            BlockPos pos = core.offset(offset);
            var state = switch (role) {
                case "body" -> offset.equals(BlockPos.ZERO) ? Blocks.AIR.defaultBlockState()
                        : Blocks.CUT_COPPER.weathering().unaffected().defaultBlockState();
                case "lid" -> Blocks.DEEPSLATE_TILES.defaultBlockState();
                case "fires" -> Blocks.CAMPFIRE.defaultBlockState();
                case "inputs" -> Blocks.CHEST.defaultBlockState();
                case "outputs" -> Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState();
                case "hearth" -> Blocks.STONE_BRICKS.defaultBlockState();
                default -> Blocks.AIR.defaultBlockState();
            };
            level.setBlockAndUpdate(pos, state);
        });
        level.setBlockAndUpdate(core, AlchemyRegistry.PILL_FURNACE.defaultBlockState());
    }

    public static UUID spawnGolem(ServerLevel level, BlockPos feet) {
        CopperGolem golem = EntityTypes.COPPER_GOLEM.create(level, EntitySpawnReason.COMMAND);
        golem.snapTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 0, 0);
        level.addFreshEntity(golem);
        return golem.getUUID();
    }

    /** 人学会丹方、药箱里放辅药引药、投两味主药、起火。返回起火后的炉况（null 表示没起成）。 */
    public static String start(ServerLevel level, BlockPos core, ServerPlayer player) {
        BrewBodyHost.Binding binding = BrewBodyHost.observe(player).found().orElseThrow();
        var activity = BodyActivity.newBuilder();
        PillKnowledge.write(activity, List.of(RECIPE));
        BrewBodyHost.activity(binding, activity.build());
        PillFurnaceBlockEntity furnace = (PillFurnaceBlockEntity) level.getBlockEntity(core);
        var formed = furnace.formed().orElseThrow(() -> new AssertionError("三阶炉没认出来："
                + PillFurnaceForm.firstProblem(PillFurnaceForm.THIRD_TIER, level, core,
                        net.minecraft.core.Direction.SOUTH)));
        Container stores = (Container) level.getBlockEntity(formed.inputs().getFirst());
        stores.setItem(0, new ItemStack(Items.HONEY_BOTTLE));
        stores.setItem(1, new ItemStack(Items.GOLDEN_APPLE));
        furnace.feed(player, new ItemStack(Items.GLISTERING_MELON_SLICE));
        furnace.feed(player, new ItemStack(Items.SWEET_BERRIES));
        furnace.advance(player);
        return furnace.furnace().map(f -> f.state().name()).orElse(null);
    }

    /** 这一刻傀儡和炉子：工序/动作、炉况，例如「HANG/STRONG_FIRE」「SEAL/AWAITING_SEAL」。 */
    public static String status(ServerLevel level, BlockPos core, UUID golem) {
        String furnace = level.getBlockEntity(core) instanceof PillFurnaceBlockEntity entity
                ? entity.furnace().map(PillFurnace::state).map(Enum::name).orElse("-") : "?";
        if (!(level.getEntity(golem) instanceof CopperGolem body)) {
            return "?/" + furnace;
        }
        return PillKeeperWorker.of(body).status() + "/" + furnace;
    }

    /** 傀儡正贴墙挂在炉心前（爬上去以后、下来以前）。 */
    public static boolean hanging(ServerLevel level, UUID golem) {
        return level.getEntity(golem) instanceof CopperGolem body && CopperClimb.of(body).hanging();
    }

    /** 丹已经放进丹盒、傀儡回到地面闲着。 */
    public static boolean done(ServerLevel level, BlockPos core, UUID golem) {
        if (!(level.getBlockEntity(core) instanceof PillFurnaceBlockEntity furnace)
                || !(level.getEntity(golem) instanceof CopperGolem body)) {
            return false;
        }
        var formed = furnace.formed().orElse(null);
        if (formed == null || !(level.getBlockEntity(formed.outputs().getFirst()) instanceof Container box)) {
            return false;
        }
        boolean pills = false;
        for (ItemStack stack : box) {
            pills |= stack.is(AlchemyRegistry.PILL) || stack.is(AlchemyRegistry.PILL_DROSS);
        }
        var keeper = PillKeeperWorker.of(body);
        return pills && keeper.task() == PillKeeperWorker.Task.IDLE && keeper.basket().isEmpty() && body.onGround();
    }
}
