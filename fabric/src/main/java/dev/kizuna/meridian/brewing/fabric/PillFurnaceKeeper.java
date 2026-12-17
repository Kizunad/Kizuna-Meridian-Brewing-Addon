package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillKeeperPlan;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/**
 * 铜傀儡守三阶丹炉的规则层：看炉况走一步——从药箱取辅药/引药按时窗投、武火走完封炉、温养满了开炉、丹放进丹盒。
 * 只管「这一步做什么、东西从哪来到哪去」，不管傀儡怎么走过去、动作怎么演（画面下一批接，在游戏里还看不到）。
 */
final class PillFurnaceKeeper {
    private PillFurnaceKeeper() {
    }

    /** 走一步；返回这一步做了什么（药箱里缺那一味时只等，不算做了）。 */
    static PillKeeperPlan.Step tend(PillFurnaceBlockEntity core, Container stores, Container pillBox) {
        PillFurnace furnace = core.furnace().orElse(null);
        if (furnace == null) {
            return PillKeeperPlan.Step.WAIT;
        }
        PillKeeperPlan.Step step = PillKeeperPlan.next(furnace);
        return switch (step) {
            case FEED_ACCESSORY -> feed(core, stores, furnace.recipe().accessory()) ? step : PillKeeperPlan.Step.WAIT;
            case FEED_CATALYST -> feed(core, stores, furnace.recipe().catalyst()) ? step : PillKeeperPlan.Step.WAIT;
            case SEAL -> core.keeperSeal().accepted() ? step : PillKeeperPlan.Step.WAIT;
            case OPEN -> core.keeperOpen(stacks -> store(core, pillBox, stacks)).isPresent()
                    ? step : PillKeeperPlan.Step.WAIT;
            case WAIT -> step;
        };
    }

    /** 从药箱取一份那一味投进去；炉子不收就放回原格。 */
    private static boolean feed(PillFurnaceBlockEntity core, Container stores, String itemId) {
        for (int slot = 0; slot < stores.getContainerSize(); slot++) {
            ItemStack stack = stores.getItem(slot);
            if (stack.isEmpty() || !BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(itemId)) {
                continue;
            }
            ItemStack one = stack.copyWithCount(1);
            if (!core.keeperFeed(one).accepted()) {
                return false;
            }
            stack.shrink(1);
            stores.setChanged();
            return true;
        }
        return false;
    }

    /** 丹放进丹盒，能叠的先叠；丹盒满了多出的掉在炉前，不丢。 */
    private static void store(PillFurnaceBlockEntity core, Container pillBox, List<ItemStack> stacks) {
        for (ItemStack stack : stacks) {
            ItemStack left = stack.copy();
            for (int slot = 0; slot < pillBox.getContainerSize() && !left.isEmpty(); slot++) {
                ItemStack there = pillBox.getItem(slot);
                if (there.isEmpty()) {
                    pillBox.setItem(slot, left);
                    left = ItemStack.EMPTY;
                } else if (ItemStack.isSameItemSameComponents(there, left)) {
                    int moved = Math.min(left.getCount(), there.getMaxStackSize() - there.getCount());
                    there.grow(moved);
                    left.shrink(moved);
                }
            }
            pillBox.setChanged();
            if (!left.isEmpty()) {
                core.dropAll(List.of(left));
            }
        }
    }
}
