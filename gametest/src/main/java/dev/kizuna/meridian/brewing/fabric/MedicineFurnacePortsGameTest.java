package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.Placement;
import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Role;
import dev.kizuna.meridian.brewing.server.IngredientSlot;
import dev.kizuna.meridian.brewing.test.BrewingTestPlayers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;

import static dev.kizuna.meridian.brewing.fabric.BrewingStructureGameTest.first;

/** 整座放下的药炉的锅沿和炉底：和用方块搭的炉同一份用例，只有「拆坏以后」不同。 */
public final class MedicineFurnacePortsGameTest extends FurnacePortsGameTest {
    private static final int HERBS = 2;

    @Override
    FurnaceLayout yard(GameTestHelper context, String suffix, BlockPos center, Mirror mirror, Rotation rotation) {
        return MedicineFurnaceYards.place(context, suffix, center, rotation);
    }

    @Override
    FurnaceLayout yardAt(ServerLevel level, String suffix, BlockPos center, Placement placement) {
        return MedicineFurnaceYards.placeAt(level, suffix, placement.corner().offset(center), placement.rotation());
    }

    /** 旧炉拆坏了等着修；这种炉整座收走，没下锅的料掉出来，水和余燃等原地放回同一种炉接着用。 */
    @Override
    public void brokenFurnaceSavesStockUntilRepair(GameTestHelper context) {
        var layout = yard(context, "lv2", new BlockPos(5, 0, 5), Mirror.NONE, Rotation.NONE);
        var level = context.getLevel();
        var player = BrewingTestPlayers.create(context);
        BlockPos rim = first(layout, Role.RIM);
        use(player, rim, new ItemStack(Items.WATER_BUCKET));
        use(player, rim, primary(HERBS));
        use(player, layout.anchor(), new ItemStack(Items.CHARCOAL));
        var before = FurnacePorts.of(level, layout).batch();
        int water = before.cauldron.waterUnits();
        long fuel = before.fuelSeconds();
        context.assertTrue(water > 0 && fuel > 0, "料没进炉");
        level.destroyBlock(rim, true);
        var register = FurnaceRegister.of(level);
        context.assertTrue(register.sites().stream().noneMatch(site -> site.anchor().equals(layout.anchor())),
                "炉收走了还挂着登记");
        var around = new AABB(layout.anchor()).inflate(4);
        int returned = level.getEntitiesOfClass(ItemEntity.class, around,
                        drop -> drop.getItem().is(primary(1).getItem())).stream()
                .mapToInt(drop -> drop.getItem().getCount()).sum();
        context.assertTrue(returned == HERBS, "没下锅的主料还回来 " + returned + " 份");
        var again = MedicineFurnaceYards.stand(level, 2, layout.anchor(), Direction.EAST);
        var after = FurnacePorts.of(level, again).batch();
        context.assertTrue(after.cauldron.waterUnits() == water && after.fuelSeconds() == fuel,
                "原地放回以后水或余燃变了：" + after.cauldron.waterUnits() + " / " + after.fuelSeconds());
        use(player, rim, primary(1));
        context.assertTrue(after.cauldron.needed(IngredientSlot.PRIMARY) > 0, "掉出来的料还算在锅里");
        BrewingTestPlayers.close(player);
        context.succeed();
    }
}
