package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewText;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 一整座炉的物品，丹炉和药炉共用：点哪一格，正面那一排的中间就落在哪一格，炉身往前伸，正面对着人。
 * 有一格放不下就整座不放，物品留在手里，提示挡在那儿的是什么。
 */
final class PlacedFurnaceItem extends BlockItem {
    private final PlacedFurnaceBlock furnace;

    PlacedFurnaceItem(PlacedFurnaceBlock furnace, Properties properties) {
        super(furnace, properties);
        this.furnace = furnace;
    }

    @Override
    public BlockPlaceContext updatePlacementContext(BlockPlaceContext context) {
        // 返回 null 时原版当作没放成，不扣物品。
        Direction facing = context.getHorizontalDirection().getOpposite();
        BlockPos core = context.getClickedPos()
                .subtract(PlacedShape.world(BlockPos.ZERO, furnace.front(), facing));
        Optional<BrewText> refusal = refusal(context, core, facing);
        if (refusal.isPresent()) {
            if (context.getPlayer() != null && !context.getLevel().isClientSide()) {
                BrewTexts.sendOverlay(context.getPlayer(), refusal.orElseThrow());
            }
            return null;
        }
        return BlockPlaceContext.at(context, core, Direction.UP);
    }

    /** 放不下的原因；都放得下就没有。 */
    private Optional<BrewText> refusal(BlockPlaceContext context, BlockPos core, Direction facing) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        for (BlockPos cell : furnace.shape().cells().keySet()) {
            BlockPos pos = PlacedShape.world(core, cell, facing);
            if (level.isOutsideBuildHeight(pos)) {
                return Optional.of(BrewText.message("alchemy.place.height"));
            }
            if (player != null && (!level.mayInteract(player, pos)
                    || !player.mayUseItemAt(pos, Direction.UP, context.getItemInHand()))) {
                return Optional.of(BrewText.message("alchemy.place.forbidden"));
            }
            BlockState there = level.getBlockState(pos);
            if (!there.canBeReplaced()) {
                return Optional.of(BrewText.message("alchemy.place.blocked", new BrewText.BlockName(
                        BuiltInRegistries.BLOCK.getKey(there.getBlock()).toString())));
            }
            VoxelShape shape = furnace.shape().at(cell, facing);
            if (!level.isUnobstructed(null, shape.move(pos))) {
                return Optional.of(BrewText.message("alchemy.place.occupied"));
            }
        }
        return Optional.empty();
    }

    @Override
    protected boolean placeBlock(BlockPlaceContext context, BlockState state) {
        // 主格先落，其余的格跟着补齐。
        if (!super.placeBlock(context, state)) {
            return false;
        }
        furnace.placeParts(context.getLevel(), context.getClickedPos(), state);
        return true;
    }
}
