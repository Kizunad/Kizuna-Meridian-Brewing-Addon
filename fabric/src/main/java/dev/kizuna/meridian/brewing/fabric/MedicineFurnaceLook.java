package dev.kizuna.meridian.brewing.fabric;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 整座放下的药炉这一帧该画成什么样，给客户端的渲染器用；只读，不改游戏状态。
 *
 * @param tier 几阶，挑哪一套模型
 * @param origin 模型原点离主格底面中心多远（像素，正面朝北）
 * @param water 锅里有没有水，没有就不画汤
 * @param sunk 汤面比满锅低多少（像素）
 * @param colour 汤的颜色
 * @param bubble 汤泡每帧几刻；0 是没在冒泡
 * @param ladle 长勺绕竖轴转了多少度
 * @param flames 着着的每一口火
 * @param surface 汤面正中在世界里的位置
 * @param steam 热气从正中多大一圈里冒（格）
 * @param lightFrom 从这几格取环境光：主格埋在灶里，取它自己的会偏暗
 */
public record MedicineFurnaceLook(int tier, Direction facing, Vec3 origin, boolean water, float sunk, int colour,
                                  int bubble, float ladle, List<Flame> flames, Vec3 surface, double steam,
                                  List<BlockPos> lightFrom) {
    /** 小火、旺火时汤泡每帧几刻。 */
    private static final int SIMMER_FRAME = 6;
    private static final int BOIL_FRAME = 3;
    /** 有人动过锅，长勺搅一圈要多少刻。 */
    private static final double STIR_TICKS = 40;
    private static final float FULL_TURN = 360;
    private static final double PIXEL = 1.0 / 16;

    /**
     * 一口火。
     *
     * @param at 火苗画在哪（像素，从模型原点算）
     * @param soul 阴火
     * @param big 旺火
     */
    public record Flame(Vec3 at, boolean soul, boolean big) {
    }

    /** 主格不是整座放下的药炉就没有。 */
    public static Optional<MedicineFurnaceLook> of(MedicineFurnaceBlockEntity furnace, float partialTick) {
        Level level = furnace.getLevel();
        BlockState state = furnace.getBlockState();
        if (level == null || !(state.getBlock() instanceof MedicineFurnaceBlock block)) {
            return Optional.empty();
        }
        MedicineFurnaceModel model = block.model();
        PlacedShape shape = model.shape();
        BlockPos core = furnace.getBlockPos();
        Direction facing = state.getValue(PlacedFurnaceBlock.FACING);
        MedicineFurnaceBlockEntity.Look look = furnace.look();
        boolean boiling = look.grade() > 1;
        List<Flame> flames = new ArrayList<>();
        for (int i = 0; i < model.fires().size(); i++) {
            BlockState there = level.getBlockState(PlacedShape.world(core, model.fires().get(i), facing));
            if (there.getBlock() instanceof MedicineFurnacePartBlock && there.getValue(PlacedFurnacePart.LIT)) {
                flames.add(new Flame(model.flames().get(i), look.soulFire(), boiling));
            }
        }
        float sunk = (float) ((1 - look.water()) * model.soup().drop());
        boolean still = look.water() <= 0 || look.grade() == 0
                || look.temperature() < MedicineFurnaceBlockEntity.STEAMING;
        int bubble = still ? 0
                : boiling ? BOIL_FRAME : SIMMER_FRAME;
        double stirred = furnace.stirring(level.getGameTime() + (double) partialTick) / STIR_TICKS;
        Vec3 surface = shape.spot(core, model.soup().at().subtract(0, sunk, 0), facing);
        BlockPos front = PlacedShape.world(core, model.front(), facing).relative(facing);
        BlockPos above = BlockPos.containing(shape.spot(core, model.soup().at(), facing)).above();
        return Optional.of(new MedicineFurnaceLook(model.tier(), facing, shape.origin(), look.water() > 0, sunk,
                look.colour(), bubble, stirred >= 0 && stirred < 1 ? eased(stirred) * FULL_TURN : 0,
                List.copyOf(flames),
                surface, model.soup().steam() * PIXEL, List.of(front, above)));
    }

    /** 起手慢、收手慢，中间快。 */
    private static float eased(double part) {
        return (float) (part * part * (3 - 2 * part));
    }
}
