package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.alchemy.AlchemyFabric;
import dev.kizuna.meridian.brewing.fabric.climb.ClimbCommand;
import net.fabricmc.api.ModInitializer;

/** 炼药 26.2 Fabric 注册入口；世界行为仍由宿主接口接入。 */
public final class BrewingFabric implements ModInitializer {
    public static final String MOD_ID = "meridian_brewing";

    @Override
    public void onInitialize() {
        // 先注册物品与状态身份，再安装世界事件和必需身体宿主。
        BrewingComponents.register();
        BrewingItems.register();
        BrewingEffects.register();
        BrewingPotions.register();
        BrewingBlocks.register();
        BrewingRegistries.register();
        BrewingCreativeTab.register();
        BrewingLoot.register();
        BrewLore.register();
        PreparationInteractions.register();
        HerbKnifeDraw.register();
        BrewingRuntime.register();
        BrewRecipeCommands.register();
        ClimbCommand.register();
        BrewingDispensers.register();
        FurnacePatterns.register();
        MedicineFurnaces.register();
        AlchemyFabric.init();
        PillNotes.register();
        // 整座放下的药炉、丹炉、丹、丹渣都登记在前面这两步里，重量要等它们登记完再挂。
        BrewingWeights.register();
        BrewStructureMarkers.register();
        FurnaceMenu.register();
        FurnaceNetwork.register();
        BrewingFurnaces.register();
        RecipeLearnedTrigger.register();
        FurnaceBuiltTrigger.register();
        BrewBodyEffects.initialize();
    }
}
