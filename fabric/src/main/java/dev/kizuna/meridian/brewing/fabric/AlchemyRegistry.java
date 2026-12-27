package dev.kizuna.meridian.brewing.fabric;

import com.mojang.serialization.Codec;
import java.util.function.Function;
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
import net.minecraft.world.level.material.PushReaction;

/**
 * 炼丹的方块、方块实体、物品和数据组件，由 {@code AlchemyFabric.init} 调一次。
 *
 * <p>丹炉炉心是代码放的锚点：一阶就是炉心坐在一座火上。二阶是一件物品放下整座（{@link PillFurnaceModel}）；
 * 早先用方块搭的二、三阶照样认（{@link PillFurnaceForm} 的角色格），用到玩家自己拆掉为止。</p>
 */
public final class AlchemyRegistry {
    private static final float FURNACE_STRENGTH = 3.0F;
    static final Identifier PILL_RECIPE_ID = Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, "pill_recipe");
    static Block PILL_FURNACE;
    /** 整座放下的二阶丹炉：主格和占位格。 */
    static PillFurnaceModelBlock PILL_FURNACE_LV2;
    static PillFurnacePartBlock PILL_FURNACE_LV2_PART;
    /** 整座放下的三阶丹炉：主格、占位格和火口。 */
    static PillFurnaceModelBlock PILL_FURNACE_LV3;
    static PillGreatPartBlock PILL_FURNACE_LV3_PART;
    static PillGreatFireBlock PILL_FURNACE_LV3_FIRE;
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
        registerPlacedFurnaces();
        PILL_FURNACE_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, furnaceId,
                FabricBlockEntityTypeBuilder.create(PillFurnaceBlockEntity::new, PILL_FURNACE,
                        PILL_FURNACE_LV2, PILL_FURNACE_LV3).build());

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

    /** 整座放下的二、三阶丹炉。 */
    private static void registerPlacedFurnaces() {
        PILL_FURNACE_LV2 = placed("pill_furnace_lv2", PillFurnaceModel.SECOND_TIER);
        PILL_FURNACE_LV2_PART = part("pill_furnace_lv2_part", PillFurnacePartBlock::new);
        PILL_FURNACE_LV3 = placed("pill_furnace_lv3", PillFurnaceModel.THIRD_TIER);
        PILL_FURNACE_LV3_PART = part("pill_furnace_lv3_part", PillGreatPartBlock::new);
        PILL_FURNACE_LV3_FIRE = part("pill_furnace_lv3_fire", PillGreatFireBlock::new);
    }

    /** 主格带物品，拆哪一格都只掉它一件。 */
    private static PillFurnaceModelBlock placed(String name, PillFurnaceModel model) {
        Identifier id = id(name);
        var block = Registry.register(BuiltInRegistries.BLOCK, id,
                new PillFurnaceModelBlock(model, body(id).lightLevel(PillFurnaceBlock::lightLevel)));
        Registry.register(BuiltInRegistries.ITEM, id, new PlacedFurnaceItem(block, new Item.Properties()
                .setId(ResourceKey.create(Registries.ITEM, id)).stacksTo(1).useBlockDescriptionPrefix()));
        return block;
    }

    /** 占位格没有物品，也不掉东西，都归主格。 */
    private static <T extends PillFurnacePartBlock> T part(String name,
                                                           Function<BlockBehaviour.Properties, T> block) {
        Identifier id = id(name);
        return Registry.register(BuiltInRegistries.BLOCK, id, block.apply(body(id).noLootTable()));
    }

    private static BlockBehaviour.Properties body(Identifier id) {
        // 活塞推不动，免得推散。
        return BlockBehaviour.Properties.of().strength(FURNACE_STRENGTH).noOcclusion()
                .pushReaction(PushReaction.BLOCK).setId(ResourceKey.create(Registries.BLOCK, id));
    }

    /** 丹方的掉落来源；物品登记完以后调。 */
    public static void registerLoot() {
        PillLoot.register();
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(BrewingFabric.MOD_ID, path);
    }
}
