package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.alchemy.PillKnowledge;
import dev.kizuna.meridian.protocol.pb.ActivityMessages.BodyActivity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.phys.AABB;

/** 客户端实拍「二阶丹炉炼丹」用的服务端一侧：摆仓里的结构模板、学丹方、投主药起火、换炉盖的样子。只在 clienttest 里用。 */
public final class PillTierTwoScenes {
    private static final Identifier TEMPLATE = Identifier.parse("meridian_brewing:pill-v1-lv2");
    private static final String RECIPE = "yangxin";
    private static final double DROP_RANGE = 4;

    private PillTierTwoScenes() {
    }

    /** 模板的最小角放在 {@code corner}，正面朝南。 */
    public static void build(ServerLevel level, BlockPos corner) {
        level.getStructureManager().get(TEMPLATE).orElseThrow()
                .placeInWorld(level, corner, corner, new StructurePlaceSettings(), level.getRandom(), Block.UPDATE_ALL);
    }

    /** 人学会养心丹、投两味主药、起火；返回起火后的炉况。 */
    public static String start(ServerLevel level, BlockPos core, ServerPlayer player) {
        BrewBodyHost.Binding binding = BrewBodyHost.observe(player).found().orElseThrow();
        var activity = BodyActivity.newBuilder();
        PillKnowledge.write(activity, List.of(RECIPE));
        BrewBodyHost.activity(binding, activity.build());
        PillFurnaceBlockEntity furnace = furnace(level, core);
        int tier = furnace.formed().orElseThrow(() -> new AssertionError("二阶炉没认出来："
                + PillFurnaceForm.firstProblem(PillFurnaceForm.SECOND_TIER, level, core, Direction.SOUTH))).tier();
        furnace.feed(player, new ItemStack(Items.GLISTERING_MELON_SLICE));
        furnace.feed(player, new ItemStack(Items.SWEET_BERRIES));
        furnace.advance(player);
        return tier + "/" + furnace.furnace().map(batch -> batch.state().name()).orElse("-");
    }

    /** 强行开炉停火，掉出来的丹渣一并清掉。 */
    public static void stop(ServerLevel level, BlockPos core, ServerPlayer player) {
        furnace(level, core).forceOpen(player);
        level.getEntitiesOfClass(ItemEntity.class, new AABB(core).inflate(DROP_RANGE)).forEach(ItemEntity::discard);
    }

    /** 把炉盖换成掀到西侧、刚离炉口或盖着，看各种样子在炉身里露不露馅。 */
    public static void lid(ServerLevel level, BlockPos core, String lid) {
        furnace(level, core).lid(PillFurnaceBlock.Lid.valueOf(lid));
    }

    private static PillFurnaceBlockEntity furnace(ServerLevel level, BlockPos core) {
        return (PillFurnaceBlockEntity) level.getBlockEntity(core);
    }
}
