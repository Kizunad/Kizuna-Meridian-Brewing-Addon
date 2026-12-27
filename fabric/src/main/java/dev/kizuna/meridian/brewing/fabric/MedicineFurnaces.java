package dev.kizuna.meridian.brewing.fabric;

import java.util.List;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;

/** 整座放下的一、二、三阶药炉：各一个主格、一个占位格、一件物品，共用一种方块实体。 */
final class MedicineFurnaces {
    private static final float STRENGTH = 3.0F;
    private static List<MedicineFurnaceBlock> blocks = List.of();
    private static List<MedicineFurnacePartBlock> parts = List.of();
    static BlockEntityType<MedicineFurnaceBlockEntity> entity;

    private MedicineFurnaces() {
    }

    static void register() {
        var models = List.of(MedicineFurnaceModel.FIRST_TIER, MedicineFurnaceModel.SECOND_TIER,
                MedicineFurnaceModel.THIRD_TIER);
        blocks = models.stream().map(MedicineFurnaces::block).toList();
        parts = models.stream().map(MedicineFurnaces::part).toList();
        Identifier id = Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, "medicine_furnace");
        entity = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id, FabricBlockEntityTypeBuilder
                .create(MedicineFurnaceBlockEntity::new, blocks.toArray(Block[]::new)).build());
    }

    /** 主格带物品，拆哪一格都只掉它一件。 */
    private static MedicineFurnaceBlock block(MedicineFurnaceModel model) {
        var block = Registry.register(BuiltInRegistries.BLOCK, model.id(),
                new MedicineFurnaceBlock(model, properties(model.id())));
        Registry.register(BuiltInRegistries.ITEM, model.id(), new PlacedFurnaceItem(block, new Item.Properties()
                .setId(ResourceKey.create(Registries.ITEM, model.id())).stacksTo(1).useBlockDescriptionPrefix()));
        return block;
    }

    private static MedicineFurnacePartBlock part(MedicineFurnaceModel model) {
        Identifier id = model.id().withSuffix("_part");
        return Registry.register(BuiltInRegistries.BLOCK, id,
                new MedicineFurnacePartBlock(model, properties(id).noLootTable()));
    }

    private static BlockBehaviour.Properties properties(Identifier id) {
        // 活塞推不动，免得推散。
        return BlockBehaviour.Properties.of().strength(STRENGTH).noOcclusion().pushReaction(PushReaction.BLOCK)
                .setId(ResourceKey.create(Registries.BLOCK, id));
    }

    static List<MedicineFurnaceBlock> blocks() {
        return blocks;
    }

    static MedicineFurnaceBlock block(int tier) {
        return blocks.get(tier - 1);
    }

    static MedicineFurnacePartBlock part(int tier) {
        return parts.get(tier - 1);
    }
}
