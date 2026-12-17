package dev.kizuna.meridian.brewing.fabric.alchemy;

import dev.kizuna.meridian.brewing.fabric.AlchemyRegistry;

/** 炼丹在模组启动时要登记的东西，由 BrewingFabric 调一次。 */
public final class AlchemyFabric {
    private AlchemyFabric() {
    }

    public static void init() {
        AlchemyRegistry.register();
        AlchemyRegistry.registerLoot();
        PillRecipes.register();
    }
}
