package dev.kizuna.meridian.brewing.fabric;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 铜傀儡用例的场地隔离。GameTest 按测试环境一批一批地顺序跑，跑完的用例结构不拆，还立在网格里（相邻场地只隔 5 格）。
 * 旧场地上成形的三阶丹炉炉心照样每秒 {@link PillKeepers#tend} 招工，搜箱范围 35 格，会把隔壁新用例刚放下的傀儡招走：
 * <ul>
 *   <li>12-18 整仓 vb：守炉用例的傀儡第 25 刻前被 pill_keeper_form 留下的炉招走；紧接着药炉整锅用例的傀儡又被
 *   守炉用例留下的炉招走，傀儡走开、IDLE，本炉一直等工人到超时。</li>
 *   <li>12-18 整仓 kr：pill_keeper_carrier 跑完 14 秒后药炉整锅用例起跑，傀儡被它留下的炉招走，同样 IDLE 超时。</li>
 *   <li>12-18 整仓 yz（拆炉用例）、an（分拣用例）：都排在 pill_keeper_form 之后几秒。</li>
 * </ul>
 * 单跑时附近没有旧丹炉，所以都过。药炉一侧的旧登记早有 retireOtherFurnaces 撤掉，丹炉一侧一直没人管。
 *
 * <p>调用方都是一批只有一条用例的测试环境，或者一批里没有丹炉、药炉的爬墙用例，所以起跑时附近别的炉一定是
 * 跑完的旧场地，可以放心撤。</p>
 */
public final class GolemYards {
    /** 丹炉招工半径 35 格；傀儡在用例里会走动，场地本身也有二十来格，留足余量。 */
    private static final int REACH_HORIZONTAL = 96;
    private static final int REACH_VERTICAL = 16;

    private GolemYards() {
    }

    /** 爬墙用例用：撤掉附近所有旧药炉登记和旧丹炉炉心，免得爬墙的傀儡被招走。 */
    public static void retireStandingFurnaces(ServerLevel level, BlockPos around) {
        retireOtherBrewingFurnaces(level, null);
        retireOtherPillFurnaces(level, around, null);
    }

    /** 撤掉 {@code keep} 以外所有药炉登记（只撤登记、不动方块，免得碰到和本场地重叠的旧结构）；{@code keep} 可为 null。 */
    static void retireOtherBrewingFurnaces(ServerLevel level, BlockPos keep) {
        var register = FurnaceRegister.of(level);
        var patterns = FurnacePatterns.known(level.getServer());
        for (var other : register.sites()) {
            if (other.anchor().equals(keep)) {
                continue;
            }
            register.forget(other.anchor());
            patterns.stream().filter(pattern -> pattern.id().equals(other.definition())
                            && pattern.version() == other.version() && pattern.tier() == other.tier())
                    .findFirst()
                    .ifPresent(pattern -> FurnaceWorkers.formed(level,
                            new FurnaceLayout(pattern, other.anchor(), other.mirror(), other.rotation()), false));
        }
    }

    /** 拆掉 {@code around} 附近、{@code keep} 以外成形或带守炉傀儡的丹炉炉心（只拆炉心一格，招工就停了）；{@code keep} 可为 null。 */
    static int retireOtherPillFurnaces(ServerLevel level, BlockPos around, BlockPos keep) {
        AABB area = new AABB(around).inflate(REACH_HORIZONTAL, REACH_VERTICAL, REACH_HORIZONTAL);
        List<BlockPos> cores = new ArrayList<>();
        int minX = SectionPos.blockToSectionCoord(area.minX);
        int maxX = SectionPos.blockToSectionCoord(area.maxX);
        int minZ = SectionPos.blockToSectionCoord(area.minZ);
        int maxZ = SectionPos.blockToSectionCoord(area.maxZ);
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) {
                    continue;
                }
                for (var entity : chunk.getBlockEntities().values()) {
                    if (entity instanceof PillFurnaceBlockEntity core && !core.getBlockPos().equals(keep)
                            && area.contains(Vec3.atCenterOf(core.getBlockPos()))
                            && (core.formed().isPresent() || core.keeper() != null)) {
                        cores.add(core.getBlockPos().immutable());
                    }
                }
            }
        }
        for (BlockPos core : cores) {
            level.removeBlock(core, false);
        }
        return cores.size();
    }
}
