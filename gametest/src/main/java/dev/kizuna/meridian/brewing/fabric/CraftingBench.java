package dev.kizuna.meridian.brewing.fabric;

import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;

/** 用例里的工作台：按九宫格摆料，走服务器自己的配方表合成。 */
final class CraftingBench {
    private static final int SIDE = 3;

    private CraftingBench() {
    }

    /** 原版的某样东西；铜的几种颜色在代码里不是单个物品，按编号取。 */
    static Item vanilla(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id));
    }

    /** 三行三列摆好料，合不出来就判失败；空格是空位。 */
    static ItemStack craft(GameTestHelper context, List<String> rows, Map<Character, Item> key) {
        List<ItemStack> grid = String.join("", rows).chars()
                .mapToObj(mark -> mark == ' ' ? ItemStack.EMPTY : new ItemStack(key.get((char) mark))).toList();
        CraftingInput input = CraftingInput.of(SIDE, SIDE, grid);
        var level = context.getLevel();
        var found = level.getServer().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
        context.assertTrue(found.isPresent(), "这样摆合不出东西：" + rows + " " + key);
        return found.orElseThrow().value().assemble(input);
    }

    /** 合出来的必须正好是一件 {@code wanted}。 */
    static ItemStack craft(GameTestHelper context, Item wanted, List<String> rows, Map<Character, Item> key) {
        ItemStack made = craft(context, rows, key);
        context.assertTrue(made.is(wanted) && made.getCount() == 1, "合出来的不是 " + wanted + "：" + made);
        return made;
    }
}
