package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewFireState;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/**
 * 客户端实拍「玩家在一阶丹炉上的七段动作」用的服务端一侧：学丹方、把火盆定在某一档（燃料给足，拍的时候不用续炭）、
 * 替玩家右键炉心（走正式的 {@link PillFurnaceMotions}，镜头借给机位时客户端的准星不对着炉子），读炉况和正在做的那段。
 * 只在 clienttest 里用。
 */
public final class PillMotionScenes {
    /** 正式丹方养心丹（阳火）：文火 40 秒、武火 60 秒、温养 120 秒。 */
    public static final String RECIPE = "yangxin";
    private static final double PLENTY_OF_FUEL_SECONDS = 100_000;

    private PillMotionScenes() {
    }

    public static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    public static void learn(MinecraftServer server) {
        BrewBodyHost.Binding binding = BrewBodyHost.observe(player(server)).found().orElseThrow();
        var activity = BodyActivity.newBuilder();
        PillKnowledge.write(activity, List.of(RECIPE));
        BrewBodyHost.activity(binding, activity.build());
    }

    /** 火盆定在 {@code level} 档，燃料给足。 */
    public static void fire(MinecraftServer server, BlockPos fire, int level) {
        var entity = (BrewFireBlockEntity) server.overworld().getBlockEntity(fire);
        var now = entity.fire().snapshot();
        entity.fire().restore(new BrewFireState.Snapshot(now.source(), now.fireKind(), level, PLENTY_OF_FUEL_SECONDS));
        entity.setChanged();
    }

    /** 替玩家右键炉心：手里拿 {@code held}（空表示空手），{@code sneak} 表示潜行。 */
    public static void click(MinecraftServer server, BlockPos core, ItemStack held, boolean sneak) {
        ServerPlayer player = player(server);
        player.setItemInHand(InteractionHand.MAIN_HAND, held.copy());
        player.setShiftKeyDown(sneak);
        PillFurnaceBlockEntity furnace = furnace(server, core);
        if (held.isEmpty()) {
            furnace.useEmptyHand(player);
        } else {
            furnace.useItem(player, InteractionHand.MAIN_HAND);
        }
        player.setShiftKeyDown(false);
    }

    /** 炉上正在做的那段（剪辑 ID），没有为 null。 */
    public static String motion(MinecraftServer server, BlockPos core) {
        var motion = furnace(server, core).motion();
        return motion == null ? null : motion.step.clip(furnace(server, core).lidOverhead()).id();
    }

    /** 炉况和这一段走了几秒，例如「STRONG_FIRE 12」；空炉为「-」。 */
    public static String state(MinecraftServer server, BlockPos core) {
        return furnace(server, core).furnace()
                .map(f -> f.state().name() + " " + (int) f.stageSeconds())
                .orElse("-");
    }

    public static PillFurnace.State stage(MinecraftServer server, BlockPos core) {
        return furnace(server, core).furnace().map(PillFurnace::state).orElse(null);
    }

    public static double stageSeconds(MinecraftServer server, BlockPos core) {
        return furnace(server, core).furnace().map(PillFurnace::stageSeconds).orElse(0.0);
    }

    public static String lid(MinecraftServer server, BlockPos core) {
        return furnace(server, core).lid().getSerializedName();
    }

    public static int pillsCarried(MinecraftServer server) {
        return player(server).getInventory().countItem(AlchemyRegistry.PILL);
    }

    static PillFurnaceBlockEntity furnace(MinecraftServer server, BlockPos core) {
        if (!(server.overworld().getBlockEntity(core) instanceof PillFurnaceBlockEntity furnace)) {
            throw new AssertionError("炉心不在 " + core);
        }
        return furnace;
    }
}
