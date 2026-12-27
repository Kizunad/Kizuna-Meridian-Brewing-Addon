package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewCauldronState;
import dev.kizuna.meridian.brewing.server.BrewForm;
import dev.kizuna.meridian.brewing.server.BrewKind;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 验收录像：给三级炉的输入木箱备一锅苦黄膏的料、选方，在西侧输入箱边放一只铜傀儡。 */
public final class FurnaceGolemScenes {
    private static final int SETS = 4;
    private static final int BOTTLES = 16;
    private static final int COAL = 16;
    private static final long PREPARED_DAY = 0L;

    private FurnaceGolemScenes() {}

    public static UUID stockAndHire(ServerLevel level, BlockPos rim) {
        var found = BrewingFurnaces.inspect(level, rim);
        if (found == null || found.check().status() != FurnaceLayout.Status.FORMED) {
            throw new AssertionError("这一格不是成形的炉 " + rim);
        }
        var layout = found.layout();
        FurnaceWorkers.formed(level, layout, true);
        var inputs = FurnaceWorkers.inputs(layout);
        BlockPos west = inputs.stream().min((a, b) -> Integer.compare(a.getX(), b.getX())).orElseThrow();
        BlockPos east = inputs.stream().max((a, b) -> Integer.compare(a.getX(), b.getX())).orElseThrow();
        Container westChest = (Container) level.getBlockEntity(west);
        westChest.setItem(0, new ItemStack(Items.COAL, COAL));
        ItemStack moss = new ItemStack(BrewingItems.item("dry_moss"), SETS);
        moss.set(BrewingComponents.PREPARED_DAY, PREPARED_DAY);
        westChest.setItem(1, moss);
        westChest.setItem(2, new ItemStack(Items.GLOWSTONE_DUST, SETS));
        Container eastChest = (Container) level.getBlockEntity(east);
        eastChest.setItem(0, new ItemStack(Items.HONEY_BOTTLE, SETS));
        eastChest.setItem(1, new ItemStack(Items.COBWEB, SETS));
        eastChest.setItem(2, new ItemStack(Items.GLASS_BOTTLE, BOTTLES));
        var ports = FurnacePorts.of(level, layout);
        ports.batch().next = new FurnaceOrder(BrewKind.BITTER_YELLOW, BrewForm.DRINK, UUID.randomUUID());
        ports.batch().version++;
        // 整座放下的炉，进料箱和出药箱只隔一格；傀儡放在炉前空地上，免得还没被招来就先按原版习惯去翻箱子。
        BlockPos feet = layout.placed() ? layout.world(new BlockPos(0, 0, -5)) : west.east();
        CopperGolem golem = EntityTypes.COPPER_GOLEM.spawn(level, feet, EntitySpawnReason.COMMAND);
        return golem.getUUID();
    }

    /** 录像日志：工人此刻的工序、手上东西和锅的阶段。 */
    public static String describe(ServerLevel level, UUID id) {
        if (!(level.getEntity(id) instanceof CopperGolem golem)) {
            return "工人不在";
        }
        var worker = FurnaceWorker.of(golem);
        return worker.status() + " 手 " + golem.getMainHandItem() + " 篮 " + worker.basket().size();
    }

    public static boolean finished(ServerLevel level, BlockPos rim) {
        var found = BrewingFurnaces.inspect(level, rim);
        var layout = found.layout();
        int potions = 0;
        for (BlockPos pos : FurnaceWorkers.outputs(layout)) {
            Container chest = (Container) level.getBlockEntity(pos);
            for (int slot = 0; slot < chest.getContainerSize(); slot++) {
                if (chest.getItem(slot).is(Items.POTION)) {
                    potions += chest.getItem(slot).getCount();
                }
            }
        }
        var batch = FurnacePorts.of(level, layout).batch();
        // 炉在锅舀空后立刻续水，续了水也算这一锅做完。
        var state = batch.cauldron.state();
        return potions > 0 && (state == BrewCauldronState.EMPTY || state == BrewCauldronState.WATER);
    }
}
