package dev.kizuna.meridian.brewing.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 二、三阶丹炉烧着时给人看的样子，只在客户端跑：炉顶出气孔慢慢冒烟，炉腹下三处窜火苗，炉里一直低声响着。
 * 炉心嵌在炉身里，正上方是炉肩，从盖钮冒的烟出不去，所以烟放在认出来的出气孔上。不碰游戏状态。
 */
final class PillFurnaceFireLook {
    /** 隔几刻冒一团烟；一团停留四到六秒，停火后几秒散完。 */
    private static final int SMOKE_EVERY = 12;
    private static final double SMOKE_SPEED = 0.03;
    private static final double SMOKE_SPREAD = 0.2;
    /** 从出气孔那格的底往上多高开始冒：越过这一格，正好在屋顶的黑口里。 */
    private static final double SMOKE_HEIGHT = 1.3;
    /** 隔几刻每处窜一点火苗。 */
    private static final int FLAME_EVERY = 5;
    private static final double FLAME_HEIGHT = 1.2 / 16.0;
    private static final double FLAME_SPEED = 0.004;
    private static final double FLAME_JITTER = 0.08;
    /** 三簇火苗在炉心格里的位置（x、z，像素）：都在三足之间的空当里，四面都看得见。 */
    private static final double[][] FLAMES = {{8, 12}, {4.5, 7}, {11.5, 7}};
    /** 炉膛里闷烧的低响：每条 5 秒，隔 80 刻接一遍，前后叠着，中间不断。 */
    private static final BrewSounds.Cue BURNING = new BrewSounds.Cue("pill_furnace.burning", 0.9F, 1.0F);
    private static final int SOUND_EVERY = 80;

    private PillFurnaceFireLook() {
    }

    /** 烧着的每一刻调一次；{@code ticks} 从起火那一刻数起。 */
    static void tick(Level level, BlockPos core, PillFurnaceForm.Formed formed, long ticks) {
        RandomSource random = level.getRandom();
        if (ticks % SMOKE_EVERY == 0) {
            for (BlockPos vent : formed.vents()) {
                level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, vent.getX() + 0.5 + jitter(random, SMOKE_SPREAD),
                        vent.getY() + SMOKE_HEIGHT, vent.getZ() + 0.5 + jitter(random, SMOKE_SPREAD),
                        0, SMOKE_SPEED, 0);
            }
        }
        if (ticks % FLAME_EVERY == 0) {
            for (double[] flame : FLAMES) {
                level.addParticle(ParticleTypes.SMALL_FLAME, core.getX() + flame[0] / 16 + jitter(random, FLAME_JITTER),
                        core.getY() + FLAME_HEIGHT, core.getZ() + flame[1] / 16 + jitter(random, FLAME_JITTER),
                        0, FLAME_SPEED, 0);
            }
        }
        if (ticks % SOUND_EVERY == 0) {
            BrewSounds.nearby(level, core, BURNING);
        }
    }

    /** 整座放下的炉烧着的每一刻调一次：烟从 {@code smoke} 冒，火苗由火口那两格自己窜（{@link PillFurnacePartBlock}）。 */
    static void tickPlaced(Level level, BlockPos core, Vec3 smoke, long ticks) {
        RandomSource random = level.getRandom();
        if (ticks % SMOKE_EVERY == 0) {
            level.addParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, smoke.x + jitter(random, SMOKE_SPREAD), smoke.y,
                    smoke.z + jitter(random, SMOKE_SPREAD), 0, SMOKE_SPEED, 0);
        }
        if (ticks % SOUND_EVERY == 0) {
            BrewSounds.nearby(level, core, BURNING);
        }
    }

    /** 左右各一半的随机偏移。 */
    private static double jitter(RandomSource random, double width) {
        return (random.nextDouble() - 0.5) * width;
    }
}
