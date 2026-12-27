package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewCauldronState;
import dev.kizuna.meridian.brewing.server.BrewFireState;
import dev.kizuna.meridian.brewing.server.BrewStructure;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** 客户端实拍「整座放下的炉」用的服务端一侧：立炉、摆箱子、点火，把铜傀儡放到干活的站位上。只在 clienttest 里用。 */
public final class FurnaceModelScenes {
    /** 正面都朝南，对着镜头。 */
    private static final Direction FACING = Direction.SOUTH;

    private FurnaceModelScenes() {
    }

    /** 立一座药炉，火都灭着；三阶连箱子一起摆。 */
    public static void medicine(ServerLevel level, int tier, BlockPos core) {
        MedicineFurnaceBlock furnace = MedicineFurnaces.block(tier);
        BlockState state = furnace.defaultBlockState().setValue(PlacedFurnaceBlock.FACING, FACING);
        level.setBlockAndUpdate(core, state);
        furnace.placeParts(level, core, state);
        FurnaceLayout layout = furnace.layout(core, FACING);
        for (var cell : layout.pattern().cells()) {
            if (cell.role() == FurnacePatterns.Role.INPUTS || cell.role() == FurnacePatterns.Role.OUTPUTS) {
                level.setBlockAndUpdate(layout.world(cell), cell.shown().rotate(layout.rotation()));
            }
        }
    }

    /** 点着前 {@code count} 口火，其余灭掉。 */
    public static void kindle(ServerLevel level, int tier, BlockPos core, int count) {
        FurnaceLayout layout = MedicineFurnaces.block(tier).layout(core, FACING);
        var fires = layout.pattern().fires();
        for (int i = 0; i < fires.size(); i++) {
            light(level, layout.world(fires.get(i)), i < count);
        }
    }

    /**
     * 照正常的升温走，把这一锅热到 {@code degrees} 度；最多走 {@code seconds} 秒。
     * 实拍里选方人不在线，炉钟停在熬制中不走，汤一直是凉的，看不到热气。
     */
    public static double warm(ServerLevel level, int tier, BlockPos core, double degrees, int seconds) {
        FurnacePorts ports = FurnacePorts.of(level, MedicineFurnaces.block(tier).layout(core, FACING));
        FurnaceBatch batch = ports.batch();
        var heat = BrewStructure.built(BrewFireState.stoveHeatSource(batch.fire, ports.grade()));
        for (int second = 0; second < seconds && batch.cauldron.temperature() < degrees
                && batch.cauldron.state() == BrewCauldronState.BREWING; second++) {
            batch.cauldron.tick(1, heat);
        }
        MedicineFurnaceBlockEntity.show(ports);
        return batch.cauldron.temperature();
    }

    /** 立一座三阶丹炉，两只箱子摆好，火灭着。 */
    public static void pill(ServerLevel level, BlockPos core) {
        BlockState state = AlchemyRegistry.PILL_FURNACE_LV3.defaultBlockState()
                .setValue(PlacedFurnaceBlock.FACING, FACING);
        level.setBlockAndUpdate(core, state);
        AlchemyRegistry.PILL_FURNACE_LV3.placeParts(level, core, state);
        var formed = PillFurnaceModel.THIRD_TIER.formed(core, FACING);
        // 箱口朝外，和「用法」里教的一样。
        formed.inputs().forEach(pos -> level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState()
                .setValue(ChestBlock.FACING, FACING)));
        formed.outputs().forEach(pos -> level.setBlockAndUpdate(pos,
                Blocks.COPPER_CHEST.weathering().unaffected().defaultBlockState()
                        .setValue(ChestBlock.FACING, FACING)));
    }

    /** 四个火盆一起点着或灭掉，{@code soul} 是阴火。 */
    public static void braziers(ServerLevel level, BlockPos core, boolean lit, boolean soul) {
        for (BlockPos fire : PillFurnaceModel.THIRD_TIER.formed(core, FACING).fires()) {
            level.setBlock(fire, level.getBlockState(fire).setValue(PlacedFurnacePart.LIT, lit)
                    .setValue(PillGreatFireBlock.SOUL, soul), Block.UPDATE_ALL);
        }
    }

    private static void light(ServerLevel level, BlockPos fire, boolean lit) {
        level.setBlock(fire, level.getBlockState(fire).setValue(PlacedFurnacePart.LIT, lit), Block.UPDATE_ALL);
    }

    /** 铜傀儡守炉时站的点，脚底中心：丹炉是炉门前的踏台，药炉是后面两角的踏台。 */
    public static List<Vec3> stands(boolean pill, BlockPos core) {
        if (pill) {
            return List.of(PillFurnaceModel.THIRD_TIER.formed(core, FACING).station().orElseThrow().at());
        }
        FurnaceLayout layout = MedicineFurnaces.block(3).layout(core, FACING);
        return FurnaceWorkers.stations(layout).stream()
                .map(cell -> FurnaceWorkers.footing(layout, cell).orElseThrow()).toList();
    }

    /** 在 {@code feet} 放一只不会自己动的铜傀儡，脸朝 {@code face}。 */
    public static UUID puppet(ServerLevel level, Vec3 feet, Vec3 face) {
        CopperGolem golem = EntityTypes.COPPER_GOLEM.create(level, EntitySpawnReason.COMMAND);
        Vec3 to = face.subtract(feet);
        float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
        golem.snapTo(feet.x, feet.y, feet.z, yaw, 0);
        golem.setYBodyRot(yaw);
        golem.setYHeadRot(yaw);
        golem.setNoAi(true);
        golem.setNoGravity(true);
        level.addFreshEntity(golem);
        return golem.getUUID();
    }
}
