package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.FurnacePatterns.Cell;
import dev.kizuna.meridian.brewing.server.BrewCauldron;
import dev.kizuna.meridian.brewing.server.BrewCauldronState;
import dev.kizuna.meridian.brewing.server.BrewFireState;
import dev.kizuna.meridian.brewing.server.BrewRecipe;
import dev.kizuna.meridian.brewing.server.BrewRecipes;
import dev.kizuna.meridian.brewing.server.BrewScoring;
import dev.kizuna.meridian.brewing.server.BrewSteps;
import dev.kizuna.meridian.brewing.server.VesselKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 三级炉一侧的工人管理：认炉登记、招工、每秒查工人在不在锅沿，以及给原版搬运用的输入箱索引。
 * 铜傀儡认炉走原版搜箱的范围：炉的任一只箱子落在它水平 32、竖直 8 格的搜箱盒里，才可能被这座炉招去。
 */
final class FurnaceWorkers {
    /** 原版 CopperGolemAi 的搜箱半径（反编译核实：TRANSPORT_ITEM_HORIZONTAL/VERTICAL_SEARCH_RADIUS）。 */
    static final int SEARCH_HORIZONTAL = 32;
    static final int SEARCH_VERTICAL = 8;
    /** 工人实体暂时找不到（未加载）时，保留登记的秒数；超过即视为离开。 */
    private static final int MISSING_GRACE_SECONDS = 10;
    private static final double SOAK_TOP = 70.0;
    private static final Map<ResourceKey<Level>, Map<BlockPos, FurnaceLayout>> FORMED = new HashMap<>();
    private static final Map<ResourceKey<Level>, Set<BlockPos>> INPUTS = new HashMap<>();
    private static final Map<UUID, Integer> MISSING = new HashMap<>();

    private FurnaceWorkers() {}

    /** 每次复核后刷新本维度已成形的炉和它们的输入箱。 */
    static void formed(ServerLevel level, FurnaceLayout layout, boolean formed) {
        var byAnchor = FORMED.computeIfAbsent(level.dimension(), key -> new HashMap<>());
        if (formed) {
            byAnchor.put(layout.anchor(), layout);
        } else {
            byAnchor.remove(layout.anchor());
        }
        Set<BlockPos> inputs = new HashSet<>();
        for (FurnaceLayout each : byAnchor.values()) {
            inputs.addAll(inputs(each));
        }
        INPUTS.put(level.dimension(), inputs);
    }

    static FurnacePorts furnace(ServerLevel level, BlockPos anchor) {
        var layout = FORMED.getOrDefault(level.dimension(), Map.of()).get(anchor);
        if (layout == null) {
            return null;
        }
        return FurnacePorts.of(level, layout);
    }

    /** 原版铜傀儡送货时不把东西放进已成形药炉的输入木箱。 */
    static boolean furnaceInput(Level level, BlockPos pos) {
        return INPUTS.getOrDefault(level.dimension(), Set.of()).contains(pos);
    }

    static List<BlockPos> inputs(FurnaceLayout layout) {
        return role(layout, FurnacePatterns.Role.INPUTS);
    }

    /** 真放着木箱的输入位；整座放下的炉旁边箱子由玩家自己摆，摆了才算。 */
    static List<BlockPos> inputs(FurnacePorts ports) {
        return standing(ports, inputs(ports.layout()), BrewingTags.WOODEN_INPUT_CHESTS);
    }

    static List<BlockPos> outputs(FurnacePorts ports) {
        return standing(ports, outputs(ports.layout()), BlockTags.COPPER_CHESTS);
    }

    private static List<BlockPos> standing(FurnacePorts ports, List<BlockPos> places, TagKey<Block> chests) {
        // 旧炉的箱子是炉的一部分，认炉时已经核过。
        return ports.layout().placed()
                ? places.stream().filter(pos -> ports.level().getBlockState(pos).is(chests)).toList() : places;
    }

    static List<BlockPos> outputs(FurnaceLayout layout) {
        return role(layout, FurnacePatterns.Role.OUTPUTS);
    }

    /** 炉底外壁上（火位那层及以下）的炉身格：铜傀儡在这里把燃料递进炉膛。 */
    static List<BlockPos> hearthMouths(FurnaceLayout layout) {
        if (layout.placed()) {
            // 整座放下的炉火口露在外面，直接递进去。
            return role(layout, FurnacePatterns.Role.FIRES);
        }
        int fireY = layout.pattern().fires().getFirst().offset().getY();
        List<BlockPos> mouths = new ArrayList<>();
        for (Cell cell : layout.pattern().cells()) {
            if (cell.role() == FurnacePatterns.Role.BODY && cell.offset().getY() <= fireY
                    && cell.offset().getY() > 0) {
                mouths.add(layout.world(cell));
            }
        }
        return mouths;
    }

    /** 傀儡照料时可以站的格：搭的炉是锅沿和它上面一格，整座放下的炉是模型上的踏台。 */
    static List<BlockPos> stations(FurnaceLayout layout) {
        if (layout.placed()) {
            return model(layout).standing().stream().map(layout::world).toList();
        }
        return rims(layout).stream().flatMap(rim -> Stream.of(rim, rim.above())).toList();
    }

    /** 站到 {@code station} 这一格以后，脚要踩在哪一点；搭的炉站在格子正中，不用挪。 */
    static Optional<Vec3> footing(FurnaceLayout layout, BlockPos station) {
        if (!layout.placed()) {
            return Optional.empty();
        }
        MedicineFurnaceModel model = model(layout);
        Direction facing = layout.rotation().rotate(Direction.NORTH);
        return model.stands().stream()
                .filter(stand -> layout.world(model.shape().cellOf(stand)).equals(station))
                .map(stand -> model.shape().spot(layout.anchor(), stand, facing)).findFirst();
    }

    private static MedicineFurnaceModel model(FurnaceLayout layout) {
        return MedicineFurnaces.block(layout.pattern().tier()).model();
    }

    static List<BlockPos> rims(FurnaceLayout layout) {
        return role(layout, FurnacePatterns.Role.RIM);
    }

    private static List<BlockPos> role(FurnaceLayout layout, FurnacePatterns.Role role) {
        return layout.pattern().cells().stream().filter(cell -> cell.role() == role).map(layout::world).toList();
    }

    /** 绑定且实体在场的工人；没有返回 null。 */
    static CopperGolem worker(FurnacePorts ports) {
        UUID id = ports.batch().worker;
        if (id == null) {
            return null;
        }
        Entity entity = ports.level().getEntity(id);
        if (entity instanceof CopperGolem golem && golem.isAlive()
                && ports.anchor().equals(FurnaceWorker.of(golem).furnace())) {
            return golem;
        }
        return null;
    }

    /** 每秒由炉钟调用（只在三级炉）：招工、核对工人、写入「有人守锅」、自动加水与调火、炉底添柴。 */
    static void tend(FurnacePorts ports) {
        var batch = ports.batch();
        CopperGolem worker = worker(ports);
        if (worker == null && batch.worker != null) {
            Entity entity = ports.level().getEntity(batch.worker);
            int missing = MISSING.merge(batch.worker, 1, Integer::sum);
            if (entity != null || missing > MISSING_GRACE_SECONDS) {
                // 实体已换成别的东西（死亡、变像）或久不出现：解除登记，炉钟暂停到招到新工人。
                MISSING.remove(batch.worker);
                batch.worker = null;
                ports.changed();
            }
        } else if (worker != null) {
            MISSING.remove(batch.worker);
        }
        if (batch.worker == null) {
            worker = recruit(ports);
        }
        boolean attending = worker != null && FurnaceWorker.of(worker).attending(ports);
        batch.cauldron.attend(attending);
        if (worker == null) {
            return;
        }
        var order = batch.active != null ? batch.active : batch.next;
        if (order == null) {
            return;
        }
        var pot = batch.cauldron;
        var stage = pot.state();
        if ((stage == BrewCauldronState.EMPTY || stage == BrewCauldronState.WATER || stage == BrewCauldronState.RAW)
                && pot.waterUnits() < batch.vessel.waterCapacity() && batch.ingredientsMatch(order)) {
            // 自动锅沿用旧塔的批次注水，不让玩家往输入箱里放水；玩家先倒了一些水的，补到满。
            pot.addWater(batch.vessel.waterCapacity() - pot.waterUnits());
            ports.changed();
        }
        regulateFire(batch, BrewRecipes.require(order.kind()));
    }

    /** 炉底缓冲里的燃料：火将尽时由炉自己添进一件。 */
    static boolean feedFromHearth(FurnaceBatch batch, int rate) {
        if (batch.fuelSeconds() >= Math.max(rate, 1) || batch.hearthStock.isEmpty()) {
            return false;
        }
        ItemStack stock = batch.hearthStock.getFirst();
        batch.addFuel(stock.copyWithCount(1));
        stock.shrink(1);
        if (stock.isEmpty()) {
            batch.hearthStock.removeFirst();
        }
        return true;
    }

    static long hearthSeconds(FurnaceBatch batch) {
        long seconds = 0;
        for (ItemStack stack : batch.hearthStock) {
            seconds += (long) BrewFireBlockEntity.fuelUnits(stack) * stack.getCount() * batch.vessel.batch().fuelSeconds();
        }
        return seconds;
    }

    private static void regulateFire(FurnaceBatch batch, BrewRecipe recipe) {
        // 自动锅自己调火：先小火泡料，泡足后大火升温，进火带后按火带中心选档，熬成后撤火降温。
        batch.fire = recipe.fireKind();
        var pot = batch.cauldron;
        double temperature = pot.temperature();
        var band = recipe.heatBand();
        int limit = switch (pot.state()) {
            case EMPTY, SCORCHED -> 0;
            case WATER, RAW -> {
                if (pot.soakSeconds() < BrewScoring.SOAK_SECONDS) {
                    yield temperature < SOAK_TOP ? BrewFireState.MIN_LEVEL : 0;
                }
                yield pot.state() == BrewCauldronState.RAW && pot.attended() ? BrewFireState.MAX_LEVEL
                        : temperature < SOAK_TOP ? BrewFireState.MIN_LEVEL : 0;
            }
            case BREWING -> {
                int steady = BrewSteps.steadyGrade(band);
                if (temperature < band.minimumDegrees()) {
                    yield BrewFireState.MAX_LEVEL;
                }
                if (temperature > band.maximumDegrees()) {
                    yield Math.max(0, steady - 1);
                }
                yield steady;
            }
            case BREWED -> 0;
        };
        batch.fireLimit = limit;
    }

    private static CopperGolem recruit(FurnacePorts ports) {
        var level = ports.level();
        List<BlockPos> chests = new ArrayList<>(inputs(ports));
        chests.addAll(outputs(ports));
        AABB area = ports.bounds().inflate(SEARCH_HORIZONTAL, SEARCH_VERTICAL, SEARCH_HORIZONTAL);
        var found = level.getEntitiesOfClass(CopperGolem.class, area, golem -> golem.isAlive()
                        && !golem.isPassenger() && !golem.isLeashed()
                        && PillKeepers.free(golem)
                        && chests.stream().anyMatch(chest -> searches(golem, chest)))
                .stream().min(Comparator.comparingDouble(golem -> golem.distanceToSqr(
                        net.minecraft.world.phys.Vec3.atCenterOf(ports.anchor()))));
        if (found.isEmpty()) {
            return null;
        }
        CopperGolem golem = found.orElseThrow();
        ports.batch().worker = golem.getUUID();
        FurnaceWorker.of(golem).bind(ports.anchor());
        ports.changed();
        return golem;
    }

    /** 与原版 TransportItemsBetweenContainers.getTargetSearchArea 相同的搜箱盒。 */
    static boolean searches(CopperGolem golem, BlockPos chest) {
        AABB box = new AABB(golem.blockPosition()).inflate(SEARCH_HORIZONTAL, SEARCH_VERTICAL, SEARCH_HORIZONTAL);
        return box.contains(chest.getX(), chest.getY(), chest.getZ());
    }

    /** 燃料目标：够一锅从泡料、升温到熬成，按每件燃秒折算。 */
    static long fuelTarget(VesselKind vessel) {
        return 4L * vessel.batch().fuelSeconds();
    }

    static double collectionLimit() {
        return BrewCauldron.COLLECTION_MAX_TEMPERATURE;
    }
}
