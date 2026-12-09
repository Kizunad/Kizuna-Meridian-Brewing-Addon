package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.server.BrewCauldronState;
import dev.kizuna.meridian.brewing.server.BrewForm;
import dev.kizuna.meridian.brewing.server.BrewStructure;
import dev.kizuna.meridian.brewing.server.IngredientSlot;
import dev.kizuna.meridian.brewing.server.BrewScoring;
import dev.kizuna.meridian.brewing.server.VesselKind;
import net.minecraft.server.level.ServerPlayer;
import java.util.Optional;

/** 一秒只结算当前批次；开窗的人和下一锅的选方人都不能代付。 */
final class FurnaceCooking {
    private static final int TENDING_DISTANCE = 6;
    /** 炉窗「缺」里的一项：自动锅照这片地方的取用速度，蓄满一锅要等太久（或取不到）。 */
    static final String AMBIENT_SHORT = "ambient_qi";
    /** 炉窗「缺」里的一项：自动锅正在蓄元，还没蓄满一锅。 */
    static final String GATHERING = "qi_gathering";

    private FurnaceCooking() {}

    static void advance(BrewStation ports, BrewStructure heat) {
        var batch = ports.batch();
        var pot = batch.cauldron;
        batch.waiting = "";
        if (batch.active == null && batch.next == null) {
            return;
        }
        if (pot.state() == BrewCauldronState.EMPTY || pot.state() == BrewCauldronState.SCORCHED) {
            return;
        }
        var order = batch.active == null ? batch.next : batch.active;
        if (pot.state() != BrewCauldronState.BREWING) {
            if (pot.state() != BrewCauldronState.RAW) {
                return;
            }
            if (!batch.ingredientsMatch(order)) {
                batch.waiting = "message.meridian_brewing.furnace.reclaim_first";
                return;
            }
            if (order.form() == BrewForm.SPLASH && pot.needed(IngredientSlot.PROPELLANT) > 0) {
                return;
            }
            if (batch.vessel == VesselKind.AUTOMATIC_FURNACE) {
                // 料对上了就开始蓄元，和泡料、等火、等工人同时进行。
                gather(ports);
            }
            var problem = pot.startProblem(heat);
            if (problem.isPresent()) {
                batch.waiting = problem.orElseThrow().key();
                return;
            }
        }
        boolean automatic = batch.vessel == VesselKind.AUTOMATIC_FURNACE;
        if (automatic && pot.state() == BrewCauldronState.RAW && pot.soakSeconds() < BrewScoring.SOAK_SECONDS) {
            // 自动锅先泡足再起熬（旧塔的起熬条件）。
            batch.waiting = "soak";
            return;
        }
        if (automatic && !pot.attended()) {
            // 工人不在锅沿：熬制时钟和扣元停住，等它回来。
            batch.waiting = "message.meridian_brewing.furnace.worker";
            return;
        }
        if (!automatic && !payerReady(ports, order)) {
            batch.waiting = "payer";
            return;
        }
        // 自动锅只取环境真元，不向选方人身上扣。
        var player = automatic ? null : ports.level().getServer().getPlayerList().getPlayer(order.owner());
        if (pot.state() == BrewCauldronState.RAW) {
            start(ports, heat, order, player);
        } else {
            payAndAdvance(ports, heat, order, player);
        }
    }

    static boolean payerReady(BrewStation ports, FurnaceOrder order) {
        if (ports.batch().vessel == VesselKind.AUTOMATIC_FURNACE) {
            return ports.batch().cauldron.attended();
        }
        var player = ports.level().getServer().getPlayerList().getPlayer(order.owner());
        return present(ports, player) && BrewRecipeBook.lookup(player).knows(order.kind());
    }

    private static boolean present(BrewStation ports, ServerPlayer player) {
        return player != null && player.isAlive() && !player.isSpectator() && player.level() == ports.level()
                && ports.bounds().inflate(TENDING_DISTANCE).contains(player.position())
                && ports.level().mayInteract(player, ports.anchor());
    }

    private static void start(BrewStation ports, BrewStructure heat, FurnaceOrder order, ServerPlayer player) {
        var batch = ports.batch();
        var shortfall = startShortfall(ports, player);
        if (shortfall.isPresent()) {
            batch.waiting = shortfall.get();
            return;
        }
        boolean automatic = batch.vessel == VesselKind.AUTOMATIC_FURNACE;
        if (batch.cauldron.startBrew(heat).accepted()) {
            batch.active = order;
            batch.refundable.clear();
            batch.batchNumber++;
            batch.version++;
            if (automatic) {
                batch.tally = BrewQiPayment.prepaidTally(batch.qiReserve);
                batch.qiReserve = Math.max(0, batch.qiReserve - batch.tally.total());
            } else {
                batch.tally = BrewQiPayment.tally(batch.vessel);
            }
        }
    }

    /**
     * 起熬前看真元：够就空，不够就给炉窗「缺」里那一项。自动锅看蓄元：还没蓄满报 {@link #GATHERING}，
     * 照这片地方的速度要等太久报 {@link #AMBIENT_SHORT}（炉窗据此给一句明确提示）；别的釜起熬前估环境加自身够不够，不够报「qi」。
     */
    static Optional<String> startShortfall(BrewStation ports, ServerPlayer player) {
        var batch = ports.batch();
        if (batch.vessel == VesselKind.AUTOMATIC_FURNACE) {
            if (batch.qiReserve + 1e-9 >= BrewQiPayment.furnaceCost()) {
                return Optional.empty();
            }
            return Optional.of(batch.ambientThin ? AMBIENT_SHORT : GATHERING);
        }
        if (BrewQiPayment.startProblem(player, ports.level(), ports.anchor(), batch.vessel).isEmpty()) {
            return Optional.empty();
        }
        return Optional.of("qi");
    }

    /** 自动锅蓄元一秒：取到的记进蓄元，顺带记下这片地方是不是太稀薄。 */
    static void gather(BrewStation ports) {
        var batch = ports.batch();
        var level = ports.level();
        var anchor = ports.anchor();
        String draw = "furnace/" + level.dimension().identifier() + "/" + anchor.asLong() + "/gather/"
                + level.getGameTime();
        var gathered = BrewQiPayment.gather(draw, level, anchor, batch.qiReserve);
        batch.qiReserve += gathered.drawn();
        batch.ambientThin = !gathered.patient();
    }

    private static void payAndAdvance(BrewStation ports, BrewStructure heat, FurnaceOrder order, ServerPlayer player) {
        var batch = ports.batch();
        var kind = order.kind();
        if (heat.problemFor(kind, kind.fireKind()).isPresent()) {
            batch.waiting = "fire";
            return;
        }
        var anchor = ports.anchor();
        var level = ports.level();
        String draw = "furnace/" + level.dimension().identifier() + "/" + anchor.asLong() + "/"
                + batch.batchNumber + "/" + batch.tally.seconds();
        var paid = BrewQiPayment.paySecond(player, level, anchor, draw, batch.tally);
        batch.tally = paid;
        if (paid.beyondGrace()) {
            batch.cauldron.interruptBrew();
            batch.waiting = "qi";
            return;
        }
        batch.cauldron.tick(1, heat);
    }
}
