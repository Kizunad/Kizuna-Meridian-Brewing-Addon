package dev.kizuna.meridian.brewing.fabric;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * 炼丹的方块、方块实体、物品和数据组件，由 {@code AlchemyFabric.init} 调一次。
 *
 * <p>丹炉炉心是代码放的锚点：一阶就是炉心坐在一座火上；二、三阶的炉体按 {@link
 * PillFurnaceForm} 的角色格认，二阶的样子在 {@code structure/pill-v1-lv2.nbt}。</p>
 */
public final class AlchemyRegistry {
    private static final float FURNACE_STRENGTH = 3.0F;
    static final Identifier PILL_RECIPE_ID = Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, "pill_recipe");
    static Block PILL_FURNACE;
    static BlockEntityType<PillFurnaceBlockEntity> PILL_FURNACE_ENTITY;
    static DataComponentType<String> PILL_RECIPE;
    static Item PILL;
    static Item PILL_DROSS;
    static Item PILL_SCROLL;

    private AlchemyRegistry() {
    }

    public static void register() {
        DataComponentType.Builder<String> recipe = DataComponentType.builder();
        recipe.persistent(Codec.STRING);
        recipe.networkSynchronized(ByteBufCodecs.STRING_UTF8);
        PILL_RECIPE = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, PILL_RECIPE_ID, recipe.build());

        Identifier furnaceId = id("pill_furnace");
        PILL_FURNACE = Registry.register(BuiltInRegistries.BLOCK, furnaceId,
                new PillFurnaceBlock(BlockBehaviour.Properties.of().strength(FURNACE_STRENGTH).noOcclusion()
                        .lightLevel(PillFurnaceBlock::lightLevel)
                        .setId(ResourceKey.create(Registries.BLOCK, furnaceId))));
        Registry.register(BuiltInRegistries.ITEM, furnaceId, new BlockItem(PILL_FURNACE, new Item.Properties()
                .setId(ResourceKey.create(Registries.ITEM, furnaceId)).useBlockDescriptionPrefix()));
        PILL_FURNACE_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, furnaceId,
                FabricBlockEntityTypeBuilder.create(PillFurnaceBlockEntity::new, PILL_FURNACE).build());

        Identifier pillId = id("pill");
        PILL = Registry.register(BuiltInRegistries.ITEM, pillId,
                new PillItem(PillItem.edible(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, pillId)).stacksTo(16))));
        Identifier drossId = id("pill_dross");
        PILL_DROSS = Registry.register(BuiltInRegistries.ITEM, drossId,
                new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, drossId))));
        Identifier scrollId = id("pill_scroll");
        PILL_SCROLL = Registry.register(BuiltInRegistries.ITEM, scrollId,
                new PillScrollItem(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, scrollId)).stacksTo(1)));
    }

    /** 丹方的掉落来源；物品登记完以后调。 */
    public static void registerLoot() {
        PillLoot.register();
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, path);
    }
}
