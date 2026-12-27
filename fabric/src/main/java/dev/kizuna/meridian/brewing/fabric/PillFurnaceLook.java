package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.HeatSourceKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 整座放下的丹炉和一阶小泥炉这一帧该画成什么样，给客户端的渲染器用；只读，不改游戏状态。
 *
 * @param tier 几阶，挑哪一套模型
 * @param flames 燃着的每一口火
 * @param glow 炉门、盖孔、鼎腹雷纹透的是哪种火的光；一口火都没燃就是 NONE，不亮
 * @param lidMove 盖离开原位多远（像素，先转后移）
 * @param lidTurn 盖绕支点转多少度，次序 X、Y、Z
 * @param lidPivot 支点离地多高（像素），在炉子正中
 * @param lidFacing 盖按炉子朝这边来摆；小泥炉的盖跟着用炉的人转，不一定和炉子同向
 * @param sunk 整座往下沉多少（像素），小泥炉坐在火源上时用
 * @param rack 画不画三足底下的垫架
 * @param lightFrom 从这几格取环境光：主格埋在炉台里，取它自己的会偏暗
 */
public record PillFurnaceLook(int tier, Direction facing, List<Flame> flames, HeatSourceKind glow, float[] lidMove,
                              float[] lidTurn, float lidPivot, Direction lidFacing, float sunk, boolean rack,
                              List<BlockPos> lightFrom) {
    /** 炼着时盖被热气顶得轻跳：隔这么多刻有一次机会，一次跳这么久、这么高（像素）。 */
    private static final int HOP_EVERY = 40;
    private static final int HOP_ODDS = 3;
    private static final float HOP_TICKS = 4;
    private static final float HOP_PIXELS = 0.6F;
    private static final int FIERCE_WEIGHT = 8;

    /**
     * 一口火。
     *
     * @param at 火苗画在哪（像素，从主格底面中心算）
     * @param soul 阴火
     * @param big 旺火
     */
    public record Flame(Vec3 at, boolean soul, boolean big) {
    }

    /** 嵌在用方块搭的炉里的炉心由方块模型画，这里没有。 */
    public static Optional<PillFurnaceLook> of(PillFurnaceBlockEntity furnace, float partialTick) {
        Level level = furnace.getLevel();
        BlockState state = furnace.getBlockState();
        Optional<PillFurnaceModel> found = PillFurnaceModel.of(state.getBlock());
        if (level != null && furnace.clay()) {
            return Optional.of(clay(furnace, state, level.getGameTime() + (double) partialTick));
        }
        if (level == null || found.isEmpty()) {
            return Optional.empty();
        }
        PillFurnaceModel model = found.orElseThrow();
        BlockPos core = furnace.getBlockPos();
        Direction facing = state.getValue(PillFurnaceModelBlock.FACING);
        boolean brewing = state.getValue(PillFurnaceBlock.LIT);
        double now = level.getGameTime() + (double) partialTick;
        PillFurnaceLid.Pose lid = furnace.lidPose(now);
        if (brewing && lid.equals(PillFurnaceLid.Pose.SHUT)) {
            lid = PillFurnaceLid.Pose.hop(hop(core, now));
        }
        BlockPos front = PlacedShape.world(core, model.door(), facing).relative(facing);
        BlockPos top = BlockPos.containing(PlacedShape.world(core, model.smoke(), facing));
        List<Flame> flames = flames(level, core, model, facing);
        return Optional.of(new PillFurnaceLook(model.tier(), facing, flames, glow(flames),
                new float[] {lid.x(), lid.y(), lid.z()}, new float[] {lid.turnX(), lid.turnY(), lid.turnZ()},
                PillFurnaceLid.of(model.tier()).pivot(), facing, 0, false, List.of(front, top)));
    }

    private static PillFurnaceLook clay(PillFurnaceBlockEntity furnace, BlockState state, double now) {
        // 火口里的火、炭和盖孔的光都跟着底下的火亮暗，不看炼不炼丹。
        BlockPos core = furnace.getBlockPos();
        Direction facing = state.getValue(PillFurnaceBlock.FACING);
        PillFurnaceBlock.Seat seat = state.getValue(PillFurnaceBlock.SEAT);
        boolean brewing = state.getValue(PillFurnaceBlock.LIT);
        PillFurnaceLid.Pose lid = furnace.lidPose(now);
        if (brewing && lid.equals(PillFurnaceLid.Pose.SHUT)) {
            lid = PillFurnaceLid.Pose.hop(hop(core, now));
        }
        PillFurnaceBlockEntity.MouthFire fire = furnace.mouthFire();
        // 盖的动作表按炉子朝北、人站在火口前写的，盖往东边搁。
        Direction lidFacing = furnace.lidSide(now).map(Direction::getCounterClockWise).orElse(facing);
        List<Flame> flames = fire == PillFurnaceBlockEntity.MouthFire.NONE ? List.of()
                : List.of(new Flame(Vec3.ZERO, fire.soul(), fire.big()));
        return new PillFurnaceLook(PillFurnaceForm.FIRST_TIER, facing, flames, glow(flames),
                new float[] {lid.x(), lid.y(), lid.z()},
                new float[] {lid.turnX(), lid.turnY(), lid.turnZ()}, PillFurnaceLid.FIRST_TIER.pivot(), lidFacing,
                (float) seat.drop, seat != PillFurnaceBlock.Seat.GROUND, List.of(core.relative(facing), core.above()));
    }

    private static List<Flame> flames(Level level, BlockPos core, PillFurnaceModel model, Direction facing) {
        // 哪口燃着画哪口，火种照那一格现在的来；武火时只有丹方用的那种火是旺火。
        PillFierceFire fierce = level.getBlockState(core).getValue(PillFierceFire.FIERCE);
        List<Flame> flames = new ArrayList<>();
        List<BlockPos> mouths = model.mouths();
        for (int i = 0; i < mouths.size(); i++) {
            HeatSourceKind heat = PillFurnacePartBlock.burning(
                    level.getBlockState(PlacedShape.world(core, mouths.get(i), facing)));
            if (heat != HeatSourceKind.NONE) {
                boolean soul = heat == HeatSourceKind.SOUL_CAMPFIRE;
                flames.add(new Flame(model.flames().get(i), soul,
                        fierce == (soul ? PillFierceFire.SOUL : PillFierceFire.SUN)));
            }
        }
        return List.copyOf(flames);
    }

    /** 两种火都燃着时跟旺的那种，都不旺就跟口数多的，一样多算阳火。 */
    static HeatSourceKind glow(List<Flame> flames) {
        int lean = 0;
        for (Flame flame : flames) {
            // 二阶最多两口、三阶四口只许一种火，一口旺火压得过其余的小火。
            int weight = flame.big() ? FIERCE_WEIGHT : 1;
            lean += flame.soul() ? weight : -weight;
        }
        if (flames.isEmpty()) {
            return HeatSourceKind.NONE;
        }
        return lean > 0 ? HeatSourceKind.SOUL_CAMPFIRE : HeatSourceKind.SUN_CAMPFIRE;
    }

    /** 盖此刻跳起多高；按炉子的位置和时间算，每个人看到的一样，不必同步。 */
    private static float hop(BlockPos core, double now) {
        long turn = Mth.lfloor(now / HOP_EVERY);
        double phase = now - turn * HOP_EVERY;
        if (phase >= HOP_TICKS || Math.floorMod(Mth.getSeed(core) + turn * 31, HOP_ODDS) != 0) {
            return 0;
        }
        return HOP_PIXELS * Mth.sin((float) (phase / HOP_TICKS * Math.PI));
    }
}
