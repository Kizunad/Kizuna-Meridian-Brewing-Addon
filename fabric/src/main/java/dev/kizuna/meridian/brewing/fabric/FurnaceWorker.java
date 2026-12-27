package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.climb.CopperClimb;
import dev.kizuna.meridian.brewing.server.BrewCauldronState;
import dev.kizuna.meridian.brewing.server.BrewForm;
import dev.kizuna.meridian.brewing.server.BrewRecipe;
import dev.kizuna.meridian.brewing.server.BrewRecipes;
import dev.kizuna.meridian.brewing.server.BrewSteps;
import dev.kizuna.meridian.brewing.server.IngredientSlot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.entity.animal.golem.CopperGolemState;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 一只铜傀儡在三级炉上的工序：从输入木箱取料（照原版开箱 60 刻、一趟至多 16 个），
 * 燃料递进炉底缓冲，药材和空瓶贴外壁爬上锅沿放进备料格，守在锅沿按时窗投药、熬成后舀药，下来把成药放进铜箱。
 * 手里拿的就是实物；成药不能叠放，多出的几瓶在随身提篮里，随实体存档、死亡时掉落。
 */
final class FurnaceWorker {
    private static final String KEY = "meridian_brewing:furnace_worker";
    /** 原版 TransportItemsBetweenContainers：一趟最多 16 个、到箱第 60 刻结算、第 9 刻出声。 */
    static final int TRIP_LIMIT = 16;
    static final int CHEST_TICKS = 60;
    private static final int CHEST_SOUND_TICK = 9;
    private static final int RETRY_TICKS = 40;
    private static final int NAV_GIVE_UP_TICKS = 200;
    private static final double REACH = 1.0;
    private static final double REACH_UP = 0.5;
    private static final double WALK_SPEED = 1.0;
    /** 离脚印不到这么远就算站好了。 */
    private static final double ARRIVED = 1.0e-3;
    private static final int TOSS_TICKS = 16;
    private static final int TOSS_RELEASE = 9;
    private static final int SCOOP_TICKS = 18;
    private static final int SCOOP_DIP = 11;
    private static final int FEED_TICKS = 24;
    private static final int FEED_RELEASE = 14;
    private static final int STAGE_TICKS = 20;
    private static final double TOSS_SPEED = 0.16;
    private static final double TOSS_LIFT = 0.22;
    private static final double TIMED_MARGIN = 0.25;
    private static final int NEVER_PICK_UP = 32767;

    enum Task { IDLE, FETCH, FEED_FIRE, CLIMB_UP, AT_RIM, CLIMB_DOWN, DELIVER }

    enum Destination { HEARTH, RIM }

    enum Action { NONE, TOSS, SCOOP, FEED, STAGE }

    record Errand(String item, int count, Destination destination) {}

    private BlockPos furnace;
    private Task task = Task.IDLE;
    private Errand errand;
    private BlockPos chest;
    private BlockPos station;
    private final Set<BlockPos> tried = new HashSet<>();
    private final List<ItemStack> basket = new ArrayList<>();
    private boolean carrying;
    private int chestTicks;
    private int navTicks;
    private int retry;
    private Action action = Action.NONE;
    private int actionTicks;
    private ItemStack actionItem = ItemStack.EMPTY;
    private int actionLength;
    private String waiting = "";

    static FurnaceWorker of(CopperGolem golem) {
        return ((WorkerAccess.GolemJobs) ((WorkerAccess) golem).meridianBrewing$job()).brew();
    }

    BlockPos furnace() {
        return furnace;
    }

    Task task() {
        return task;
    }

    String waiting() {
        return waiting;
    }

    List<ItemStack> basket() {
        return List.copyOf(basket);
    }

    void bind(BlockPos anchor) {
        furnace = anchor.immutable();
        task = Task.IDLE;
        waiting = "";
    }

    /**
     * 已绑定、在干活、手里/篮里有炉上的东西，或炉上有活却卡着在等（缺料、出货箱满等）：此时原版搬运大脑让开。
     * 第七轮整锅用例里工人等第二锅的干苔时交回了原版，原版空手找铜箱，把出货铜箱里的成药又拿了出来。
     */
    boolean owns(CopperGolem golem) {
        return furnace != null && (task != Task.IDLE || carrying || !basket.isEmpty()
                || CopperClimb.of(golem).active() || !waiting.isEmpty());
    }

    /**
     * 站在锅沿、正守着这口锅。起熬前（锅还是生料）还有料没备上锅沿的不算守着：起熬后工人不再下去取料，
     * 第六轮就是放完蜂蜜瓶还站在锅沿时锅泡足起熬，蛛网一直没去拿，药引时窗过了。
     */
    boolean attending(FurnacePorts ports) {
        if (task != Task.AT_RIM || !ports.anchor().equals(furnace) || station == null) {
            return false;
        }
        var batch = ports.batch();
        var order = batch.active != null ? batch.active : batch.next;
        if (order == null || batch.cauldron.state() != BrewCauldronState.RAW) {
            return true;
        }
        return nextErrand(ports, BrewRecipes.require(order.kind()), order.form()).isEmpty();
    }

    /** 给炉窗的工人状态：工序名，等待时带原因。 */
    String status() {
        if (!waiting.isEmpty()) {
            return "WAIT:" + waiting;
        }
        if (action != Action.NONE) {
            return action.name();
        }
        return task.name();
    }

    void tick(ServerLevel level, CopperGolem golem) {
        if (furnace == null) {
            return;
        }
        FurnacePorts ports = FurnaceWorkers.furnace(level, furnace);
        if (ports == null) {
            if (FurnaceRegister.of(level).sites().stream().noneMatch(site -> site.anchor().equals(furnace))) {
                release(golem);
            } else {
                waiting = "furnace";
            }
            return;
        }
        if (!golem.getUUID().equals(ports.batch().worker)) {
            release(golem);
            return;
        }
        if (action != Action.NONE) {
            act(ports, golem);
            return;
        }
        if (retry > 0) {
            retry--;
            return;
        }
        boolean working = task != Task.IDLE;
        switch (task) {
            case IDLE -> decide(ports, golem);
            case FETCH -> fetch(ports, golem);
            case FEED_FIRE -> feedFire(ports, golem);
            case CLIMB_UP -> climbUp(ports, golem);
            case AT_RIM -> atRim(ports, golem);
            case CLIMB_DOWN -> climbDown(golem);
            case DELIVER -> deliver(ports, golem);
        }
        if (working && task == Task.IDLE && retry == 0) {
            // 一件活做完当刻就排下一件：空出哪怕一刻，原版搬运就会接手，把刚放进出药箱的药又拿出来。
            decide(ports, golem);
        }
    }

    private void release(CopperGolem golem) {
        // 解除登记：不丢东西，手里的留在手上，篮里的落在脚下交给原版处理。
        furnace = null;
        task = Task.IDLE;
        carrying = false;
        station = null;
        action = Action.NONE;
        waiting = "";
        CopperClimb.of(golem).retreat(golem);
        dropBasket(golem);
        GolemWorkPose.set(golem, GolemWorkPose.NONE, false);
    }

    void dropBasket(CopperGolem golem) {
        for (ItemStack stack : basket) {
            golem.spawnAtLocation((ServerLevel) golem.level(), stack);
        }
        basket.clear();
    }

    private void hold(String reason) {
        waiting = reason;
        retry = RETRY_TICKS;
    }

    // ---------------------------------------------------------------- 排工

    private void decide(FurnacePorts ports, CopperGolem golem) {
        ItemStack hand = golem.getMainHandItem();
        if (carrying && !hand.isEmpty()) {
            // 读档或解雇又复职时手上还有炉上的东西：成药去铜箱，其余接着上锅沿放下。
            task = product(hand) ? Task.DELIVER : Task.CLIMB_UP;
            return;
        }
        var batch = ports.batch();
        var order = batch.active != null ? batch.active : batch.next;
        if (order != null && product(hand) && golem.getState() == CopperGolemState.IDLE) {
            // 闲着时从出药箱拿了药、又没有别的木箱可送：来了新单先放回出药箱，不然一直占着手，炉子没人管。
            carrying = true;
            task = Task.DELIVER;
            return;
        }
        // 原版大脑正在开箱或手上有它自己的货时不接管，等它放下。
        if (!hand.isEmpty() || golem.getState() != CopperGolemState.IDLE) {
            return;
        }
        if (order == null) {
            waiting = "";
            return;
        }
        var pot = batch.cauldron;
        if (pot.state() == BrewCauldronState.SCORCHED) {
            hold("scorched");
            return;
        }
        if (!batch.ingredientsMatch(order)) {
            hold("reclaim_first");
            return;
        }
        BrewRecipe recipe = BrewRecipes.require(order.kind());
        Optional<Errand> next = nextErrand(ports, recipe, order.form());
        if (next.isPresent()) {
            startFetch(ports, golem, next.orElseThrow());
            return;
        }
        waiting = "";
        task = Task.CLIMB_UP;
    }

    /**
     * 下一趟真要跑的差事。火还没断、输入箱里又没有燃料时，补火这一趟先放下，接着备锅沿的料：
     * 第七轮玩家先添了煤、箱里没煤的两条用例，工人一直报缺燃料，料备齐了也不上锅沿，锅永远不开熬。
     * 火已经断了又没燃料，才停下来等燃料。
     */
    private Optional<Errand> nextErrand(FurnacePorts ports, BrewRecipe recipe, BrewForm form) {
        Optional<Errand> next = errand(ports, recipe, form, true);
        if (next.isEmpty() || next.orElseThrow().destination() != Destination.HEARTH
                || available(ports, next.orElseThrow())) {
            return next;
        }
        var batch = ports.batch();
        if (batch.fuelSeconds() + FurnaceWorkers.hearthSeconds(batch) <= 0) {
            return next;
        }
        return errand(ports, recipe, form, false);
    }

    private boolean available(FurnacePorts ports, Errand wanted) {
        return FurnaceWorkers.inputs(ports).stream()
                .anyMatch(pos -> container(ports.level(), pos).filter(box -> holds(box, wanted)).isPresent());
    }

    /** 下一趟要从输入箱取什么；没有就上锅沿守着。withFuel 为假时不看炉火。 */
    private Optional<Errand> errand(FurnacePorts ports, BrewRecipe recipe, BrewForm form, boolean withFuel) {
        var batch = ports.batch();
        var pot = batch.cauldron;
        var state = pot.state();
        int bottles = batch.vessel.batch().bottles();
        if (state == BrewCauldronState.BREWED) {
            int need = Math.min(TRIP_LIMIT, pot.remainingBottles() - staged(batch, bottleId()));
            return need > 0 ? Optional.of(new Errand(bottleId(), need, Destination.RIM)) : Optional.empty();
        }
        if (state == BrewCauldronState.BREWING) {
            return Optional.empty();
        }
        long fuel = batch.fuelSeconds() + FurnaceWorkers.hearthSeconds(batch);
        long target = FurnaceWorkers.fuelTarget(batch.vessel);
        if (withFuel && fuel * 2 < target) {
            // 低于一半才补，一趟补满，免得泡料时火慢慢烧、每趟都去拿一块。
            int perItem = batch.vessel.batch().fuelSeconds();
            int need = (int) Math.min(TRIP_LIMIT, (target - fuel + perItem - 1) / perItem);
            return Optional.of(new Errand("", need, Destination.HEARTH));
        }
        for (IngredientSlot slot : slots(form)) {
            String id = BrewSteps.itemId(recipe, slot);
            int need = pot.needed(slot) - staged(batch, id);
            if (need > 0) {
                return Optional.of(new Errand(id, Math.min(TRIP_LIMIT, need), Destination.RIM));
            }
        }
        int need = Math.min(TRIP_LIMIT, bottles - staged(batch, bottleId()));
        if (need > 0) {
            return Optional.of(new Errand(bottleId(), need, Destination.RIM));
        }
        return Optional.empty();
    }

    private static List<IngredientSlot> slots(BrewForm form) {
        List<IngredientSlot> slots = new ArrayList<>(List.of(IngredientSlot.PRIMARY, IngredientSlot.BASE));
        if (form == BrewForm.SPLASH) {
            slots.add(IngredientSlot.PROPELLANT);
        }
        slots.add(IngredientSlot.ACCESSORY);
        slots.add(IngredientSlot.CATALYST);
        return slots;
    }

    static String bottleId() {
        return id(new ItemStack(Items.GLASS_BOTTLE));
    }

    static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    static int staged(FurnaceBatch batch, String item) {
        int count = 0;
        for (ItemStack stack : batch.rimStock) {
            if (id(stack).equals(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private boolean wanted(ItemStack stack) {
        return wanted(errand, stack);
    }

    private static boolean wanted(Errand errand, ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        if (errand.item().isEmpty()) {
            return BrewFireBlockEntity.fuelUnits(stack) > 0;
        }
        return id(stack).equals(errand.item());
    }

    // ---------------------------------------------------------------- 取料

    private void startFetch(FurnacePorts ports, CopperGolem golem, Errand next) {
        errand = next;
        var source = FurnaceWorkers.inputs(ports).stream()
                .filter(pos -> container(ports.level(), pos).filter(this::holdsWanted).isPresent())
                .min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(golem.position())));
        if (source.isEmpty()) {
            errand = null;
            hold("missing:" + (next.item().isEmpty() ? "fuel" : next.item()));
            return;
        }
        waiting = "";
        chest = source.orElseThrow();
        chestTicks = 0;
        navTicks = 0;
        task = Task.FETCH;
    }

    private boolean holdsWanted(Container container) {
        return holds(container, errand);
    }

    private static boolean holds(Container container, Errand errand) {
        for (ItemStack stack : container) {
            if (wanted(errand, stack)) {
                return true;
            }
        }
        return false;
    }

    private static Optional<Container> container(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof Container container) {
            return Optional.of(container);
        }
        return Optional.empty();
    }

    private void fetch(FurnacePorts ports, CopperGolem golem) {
        var level = ports.level();
        var found = container(level, chest);
        if (found.isEmpty()) {
            task = Task.IDLE;
            hold("chest");
            return;
        }
        if (chestTicks == 0 && !walkTo(golem, chest)) {
            return;
        }
        Container container = found.orElseThrow();
        if (chestTicks == 0 && occupied(level, chest, golem)) {
            waiting = "queue";
            return;
        }
        waiting = "";
        chestTicks++;
        if (chestTicks == 1) {
            open(golem, container, chest, CopperGolemState.GETTING_ITEM);
        }
        if (chestTicks == CHEST_SOUND_TICK) {
            golem.playSound(SoundEvents.COPPER_GOLEM_ITEM_GET);
        }
        if (chestTicks < CHEST_TICKS) {
            return;
        }
        ItemStack taken = take(container);
        close(golem, container);
        if (taken.isEmpty()) {
            task = Task.IDLE;
            hold("missing:" + (errand.item().isEmpty() ? "fuel" : errand.item()));
            return;
        }
        golem.setItemSlot(EquipmentSlot.MAINHAND, taken);
        golem.setGuaranteedDrop(EquipmentSlot.MAINHAND);
        carrying = true;
        task = errand.destination() == Destination.HEARTH ? Task.FEED_FIRE : Task.CLIMB_UP;
        navTicks = 0;
    }

    private ItemStack take(Container container) {
        // 和原版一样一趟只拿一格里的东西，这一格之外不凑数。
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (wanted(stack)) {
                int count = Math.min(Math.min(errand.count(), TRIP_LIMIT), stack.getCount());
                ItemStack taken = stack.split(count);
                container.setChanged();
                return taken;
            }
        }
        return ItemStack.EMPTY;
    }

    private static boolean occupied(ServerLevel level, BlockPos pos, CopperGolem golem) {
        return level.getBlockEntity(pos) instanceof ChestBlockEntity chestEntity
                && chestEntity.getEntitiesWithContainerOpen().stream().anyMatch(user -> user != golem);
    }

    private static void open(CopperGolem golem, Container container, BlockPos pos, CopperGolemState state) {
        golem.getNavigation().stop();
        golem.getLookControl().setLookAt(Vec3.atCenterOf(pos));
        container.startOpen(golem);
        golem.setOpenedChestPos(pos);
        golem.setState(state);
    }

    private static void close(CopperGolem golem, Container container) {
        if (container.getEntitiesWithContainerOpen().contains(golem)) {
            container.stopOpen(golem);
        }
        golem.clearOpenedChestPos();
        golem.setState(CopperGolemState.IDLE);
    }

    /** 走到方块旁原版开箱的距离内；返回 true 表示已到。走不到时停下等，不乱跑。 */
    private boolean walkTo(CopperGolem golem, BlockPos target) {
        if (within(golem, target)) {
            golem.getNavigation().stop();
            return true;
        }
        navTicks++;
        if (navTicks > NAV_GIVE_UP_TICKS) {
            golem.getNavigation().stop();
            navTicks = 0;
            hold("unreachable");
            return false;
        }
        if (golem.getNavigation().isDone()) {
            golem.getNavigation().moveTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5, WALK_SPEED);
        }
        return false;
    }

    private static boolean within(CopperGolem golem, BlockPos target) {
        return new AABB(target).inflate(REACH, REACH_UP, REACH).intersects(golem.getBoundingBox());
    }

    // ---------------------------------------------------------------- 添火

    private void feedFire(FurnacePorts ports, CopperGolem golem) {
        var mouths = FurnaceWorkers.hearthMouths(ports.layout());
        BlockPos mouth = mouths.stream().min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(golem.position())))
                .orElseThrow();
        if (!walkTo(golem, mouth)) {
            return;
        }
        golem.getLookControl().setLookAt(Vec3.atCenterOf(mouth));
        begin(golem, Action.FEED, FEED_TICKS);
    }

    // ---------------------------------------------------------------- 爬上锅沿

    private void climbUp(FurnacePorts ports, CopperGolem golem) {
        var climb = CopperClimb.of(golem);
        if (climb.atTarget()) {
            task = Task.AT_RIM;
            waiting = "";
            return;
        }
        if (climb.active()) {
            GolemWorkPose.set(golem, climb.clinging(golem) ? GolemWorkPose.CLIMB : GolemWorkPose.NONE, false);
            waiting = climb.status().failed() ? "route" : "";
            return;
        }
        if (!golem.onGround()) {
            return;
        }
        if (station == null) {
            station = station(ports, golem);
            if (station == null) {
                hold("route");
                return;
            }
        }
        var result = climb.start(golem, station);
        if (result.failed()) {
            station = null;
            hold("route");
        }
    }

    private static BlockPos station(FurnacePorts ports, CopperGolem golem) {
        // 离自己最近、上面能站住的锅沿格。
        Vec3 here = golem.position();
        return FurnaceWorkers.stations(ports.layout()).stream()
                .filter(cell -> CopperClimb.standable(golem, cell))
                .min(Comparator.comparingDouble(cell -> {
                    double dx = cell.getX() + 0.5 - here.x;
                    double dz = cell.getZ() + 0.5 - here.z;
                    return dx * dx + dz * dz + Math.abs(cell.getY() - here.y);
                }))
                .orElse(null);
    }

    private void climbDown(CopperGolem golem) {
        var climb = CopperClimb.of(golem);
        if (climb.atTarget()) {
            climb.descend(golem);
            return;
        }
        if (climb.active()) {
            GolemWorkPose.set(golem, climb.clinging(golem) ? GolemWorkPose.CLIMB : GolemWorkPose.NONE, false);
            waiting = climb.status().failed() ? "route" : "";
            return;
        }
        GolemWorkPose.set(golem, GolemWorkPose.NONE, false);
        waiting = "";
        if (climb.status() == CopperClimb.Status.COMPLETE || golem.onGround()) {
            tried.clear();
            task = product(golem.getMainHandItem()) || !basket.isEmpty() ? Task.DELIVER : Task.IDLE;
        }
    }

    /** 成药或药渣：要送去铜箱的东西。 */
    private static boolean product(ItemStack stack) {
        return BrewItemStacks.isBrew(stack) || stack.is(BrewingItems.item("brew_residue"));
    }

    // ---------------------------------------------------------------- 锅沿上

    private void atRim(FurnacePorts ports, CopperGolem golem) {
        var climb = CopperClimb.of(golem);
        if (!climb.atTarget()) {
            task = Task.CLIMB_UP;
            return;
        }
        GolemWorkPose.set(golem, GolemWorkPose.NONE, false);
        facePot(ports, golem);
        if (!settled(ports, golem)) {
            return;
        }
        var batch = ports.batch();
        ItemStack hand = golem.getMainHandItem();
        if (carrying && !hand.isEmpty() && !product(hand)) {
            begin(golem, Action.STAGE, STAGE_TICKS);
            return;
        }
        var order = batch.active != null ? batch.active : batch.next;
        var pot = batch.cauldron;
        if (order == null) {
            leave(golem);
            return;
        }
        BrewRecipe recipe = BrewRecipes.require(order.kind());
        switch (pot.state()) {
            case EMPTY, WATER, RAW -> {
                for (IngredientSlot slot : List.of(IngredientSlot.PRIMARY, IngredientSlot.BASE,
                        IngredientSlot.PROPELLANT)) {
                    if (slot == IngredientSlot.PROPELLANT && order.form() != BrewForm.SPLASH) {
                        continue;
                    }
                    if (pot.state() != BrewCauldronState.EMPTY && toss(ports, golem, recipe, slot)) {
                        return;
                    }
                }
                if (carrying || !basket.isEmpty() || nextErrand(ports, recipe, order.form()).isPresent()) {
                    leave(golem);
                }
            }
            case BREWING -> {
                for (IngredientSlot slot : List.of(IngredientSlot.ACCESSORY, IngredientSlot.CATALYST)) {
                    var window = recipe.ingredients().window(slot);
                    if (window.isPresent() && pot.needed(slot) > 0
                            && pot.brewElapsedSeconds() >= window.orElseThrow().startSeconds() + TIMED_MARGIN
                            && pot.brewElapsedSeconds() < window.orElseThrow().endSeconds()
                            && toss(ports, golem, recipe, slot)) {
                        return;
                    }
                }
            }
            case BREWED -> {
                if (pot.remainingBottles() > 0 && staged(batch, bottleId()) > 0
                        && basket.size() + (hand.isEmpty() ? 0 : 1) < TRIP_LIMIT) {
                    if (pot.temperature() > FurnaceWorkers.collectionLimit()) {
                        waiting = "cooling";
                        return;
                    }
                    waiting = "";
                    ItemStack bottle = unstage(batch, bottleId(), 1);
                    if (!hand.isEmpty()) {
                        basket.add(hand.copy());
                    }
                    golem.setItemSlot(EquipmentSlot.MAINHAND, bottle);
                    carrying = true;
                    ports.changed();
                    begin(golem, Action.SCOOP, SCOOP_TICKS);
                    return;
                }
                leave(golem);
            }
            case SCORCHED -> leave(golem);
        }
        if (pot.state() == BrewCauldronState.EMPTY && (carrying || !basket.isEmpty())) {
            leave(golem);
        }
    }

    /** 整座放下的炉：上了踏台再走到锅边的脚印上，够得着锅；到了返回 true。被挡住就在原地干活。 */
    private boolean settled(FurnacePorts ports, CopperGolem golem) {
        Vec3 spot = station == null ? null : FurnaceWorkers.footing(ports.layout(), station).orElse(null);
        if (spot == null) {
            return true;
        }
        Vec3 left = spot.subtract(golem.position()).multiply(1, 0, 1);
        double step = CopperClimb.speed(golem);
        if (left.length() <= ARRIVED) {
            return true;
        }
        Vec3 move = left.length() <= step ? left : left.normalize().scale(step);
        if (!golem.level().noCollision(golem, golem.getBoundingBox().move(move))) {
            return true;
        }
        golem.setPos(golem.position().add(move));
        golem.calculateEntityAnimation(false /* includeHeight */);
        return false;
    }

    private void leave(CopperGolem golem) {
        task = Task.CLIMB_DOWN;
        CopperClimb.of(golem).descend(golem);
    }

    private boolean toss(FurnacePorts ports, CopperGolem golem, BrewRecipe recipe, IngredientSlot slot) {
        var batch = ports.batch();
        String id = BrewSteps.itemId(recipe, slot);
        int need = batch.cauldron.needed(slot);
        if (need <= 0 || staged(batch, id) == 0 || !batch.acceptsIngredient(slot, id)) {
            return false;
        }
        ItemStack stack = unstage(batch, id, need);
        golem.setItemSlot(EquipmentSlot.MAINHAND, stack);
        carrying = true;
        ports.changed();
        begin(golem, Action.TOSS, TOSS_TICKS);
        return true;
    }

    private static ItemStack unstage(FurnaceBatch batch, String id, int count) {
        ItemStack result = ItemStack.EMPTY;
        var iterator = batch.rimStock.iterator();
        while (iterator.hasNext() && result.getCount() < count) {
            ItemStack stack = iterator.next();
            if (!id(stack).equals(id)) {
                continue;
            }
            if (result.isEmpty()) {
                result = stack.split(count);
            } else if (ItemStack.isSameItemSameComponents(result, stack)) {
                result.grow(stack.split(count - result.getCount()).getCount());
            }
            if (stack.isEmpty()) {
                iterator.remove();
            }
        }
        return result;
    }

    private void facePot(FurnacePorts ports, CopperGolem golem) {
        Vec3 center = potCenter(ports, golem);
        Vec3 offset = center.subtract(golem.position());
        float yaw = (float) Math.toDegrees(Math.atan2(-offset.x, offset.z));
        golem.setYRot(yaw);
        golem.setYBodyRot(yaw);
        golem.setYHeadRot(yaw);
    }

    private static Vec3 potCenter(FurnacePorts ports, CopperGolem golem) {
        Vec3 middle = ports.layout().middle();
        return new Vec3(middle.x, golem.getY(), middle.z);
    }

    // ---------------------------------------------------------------- 动作结算

    private void begin(CopperGolem golem, Action next, int ticks) {
        action = next;
        actionTicks = 0;
        actionItem = golem.getMainHandItem().copy();
        switch (next) {
            case TOSS -> GolemWorkPose.set(golem, GolemWorkPose.TOSS, true);
            case SCOOP -> GolemWorkPose.set(golem, GolemWorkPose.SCOOP, true);
            case FEED -> GolemWorkPose.set(golem, GolemWorkPose.FEED, true);
            case STAGE -> golem.setState(CopperGolemState.DROPPING_ITEM);
            case NONE -> { }
        }
        actionLength = ticks;
    }

    private void act(FurnacePorts ports, CopperGolem golem) {
        actionTicks++;
        if (action == Action.TOSS || action == Action.SCOOP || action == Action.STAGE) {
            facePot(ports, golem);
        }
        switch (action) {
            case TOSS -> {
                if (actionTicks == TOSS_RELEASE) {
                    throwIntoPot(ports, golem);
                }
            }
            case SCOOP -> {
                if (actionTicks == SCOOP_DIP) {
                    scoop(ports, golem);
                }
            }
            case FEED -> {
                if (actionTicks == FEED_RELEASE) {
                    stokeHearth(ports, golem);
                }
            }
            case STAGE -> {
                if (actionTicks == CHEST_SOUND_TICK) {
                    golem.playSound(SoundEvents.COPPER_GOLEM_ITEM_DROP);
                    stage(ports, golem);
                }
            }
            case NONE -> { }
        }
        if (actionTicks >= actionLength) {
            if (action == Action.STAGE) {
                golem.setState(CopperGolemState.IDLE);
            }
            action = Action.NONE;
            actionItem = ItemStack.EMPTY;
            GolemWorkPose.set(golem, GolemWorkPose.NONE, false);
        }
    }

    private void throwIntoPot(FurnacePorts ports, CopperGolem golem) {
        // 真的抛出一件物品，落进锅口由炉收下；炉只收绑定工人抛的、其余人捡不起来。
        ItemStack stack = golem.getMainHandItem().copy();
        golem.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        carrying = false;
        if (stack.isEmpty()) {
            return;
        }
        Vec3 from = golem.position().add(0, golem.getBbHeight() * 0.8, 0);
        Vec3 toward = potCenter(ports, golem).subtract(golem.position()).multiply(1, 0, 1).normalize();
        var thrown = new ItemEntity(ports.level(), from.x, from.y, from.z, stack,
                toward.x * TOSS_SPEED, TOSS_LIFT, toward.z * TOSS_SPEED);
        thrown.setThrower(golem);
        thrown.setPickUpDelay(NEVER_PICK_UP);
        ports.level().addFreshEntity(thrown);
        golem.playSound(SoundEvents.COPPER_GOLEM_ITEM_DROP, 0.6F, 1.3F);
    }

    private void scoop(FurnacePorts ports, CopperGolem golem) {
        var batch = ports.batch();
        var rim = station.below();
        var handoff = ports.kettle(golem.getMainHandItem().copyWithCount(1), rim);
        if (handoff.count() == 0 || handoff.output().isEmpty()) {
            batch.rimStock.add(golem.getMainHandItem().copy());
            golem.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            carrying = !basket.isEmpty();
            if (!basket.isEmpty()) {
                golem.setItemSlot(EquipmentSlot.MAINHAND, basket.removeLast());
            }
            ports.changed();
            return;
        }
        golem.setItemSlot(EquipmentSlot.MAINHAND, handoff.output());
        golem.setGuaranteedDrop(EquipmentSlot.MAINHAND);
        golem.playSound(SoundEvents.BOTTLE_FILL);
        ports.changed();
    }

    private void stokeHearth(FurnacePorts ports, CopperGolem golem) {
        ItemStack fuel = golem.getMainHandItem().copy();
        golem.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        carrying = false;
        if (!fuel.isEmpty()) {
            ports.batch().hearthStock.add(fuel);
            FurnaceWorkers.feedFromHearth(ports.batch(), 1);
            ports.changed();
        }
        golem.playSound(SoundEvents.CAMPFIRE_CRACKLE, 1.0F, 1.0F);
        task = Task.IDLE;
        errand = null;
    }

    private void stage(FurnacePorts ports, CopperGolem golem) {
        ItemStack stack = golem.getMainHandItem().copy();
        golem.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        carrying = false;
        errand = null;
        if (!stack.isEmpty()) {
            ports.batch().rimStock.add(stack);
            ports.changed();
        }
    }

    /** 抛进锅里的东西收下后留下的空容器（如蜂蜜瓶的空瓶）放回锅沿备料格。 */
    static void returnContainer(FurnaceBatch batch, ItemStack output) {
        if (!output.isEmpty()) {
            batch.rimStock.add(output);
        }
    }

    // ---------------------------------------------------------------- 出货

    private void deliver(FurnacePorts ports, CopperGolem golem) {
        if (golem.getMainHandItem().isEmpty() && !basket.isEmpty()) {
            golem.setItemSlot(EquipmentSlot.MAINHAND, basket.removeLast());
        }
        if (golem.getMainHandItem().isEmpty()) {
            carrying = false;
            task = Task.IDLE;
            return;
        }
        var level = ports.level();
        if (chest == null || !FurnaceWorkers.outputs(ports).contains(chest)) {
            chest = FurnaceWorkers.outputs(ports).stream()
                    .filter(pos -> !tried.contains(pos))
                    .filter(pos -> container(level, pos).filter(c -> room(c, golem.getMainHandItem())).isPresent())
                    .min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(golem.position())))
                    .orElse(null);
            chestTicks = 0;
            navTicks = 0;
            if (chest == null) {
                tried.clear();
                hold("output_full");
                return;
            }
        }
        var found = container(level, chest);
        if (found.isEmpty()) {
            tried.add(chest);
            chest = null;
            return;
        }
        if (chestTicks == 0 && !walkTo(golem, chest)) {
            return;
        }
        if (chestTicks == 0 && occupied(level, chest, golem)) {
            waiting = "queue";
            return;
        }
        waiting = "";
        Container container = found.orElseThrow();
        chestTicks++;
        if (chestTicks == 1) {
            open(golem, container, chest, CopperGolemState.DROPPING_ITEM);
        }
        if (chestTicks == CHEST_SOUND_TICK) {
            golem.playSound(SoundEvents.COPPER_GOLEM_ITEM_DROP);
        }
        if (chestTicks < CHEST_TICKS) {
            return;
        }
        List<ItemStack> load = new ArrayList<>();
        load.add(golem.getMainHandItem().copy());
        load.addAll(basket);
        basket.clear();
        List<ItemStack> left = new ArrayList<>();
        for (ItemStack stack : load) {
            ItemStack rest = insert(container, stack);
            if (!rest.isEmpty()) {
                left.add(rest);
            }
        }
        close(golem, container);
        tried.add(chest);
        chest = null;
        if (left.isEmpty()) {
            golem.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            carrying = false;
            tried.clear();
            task = Task.IDLE;
            return;
        }
        golem.setItemSlot(EquipmentSlot.MAINHAND, left.removeFirst());
        basket.addAll(left);
    }

    private static boolean room(Container container, ItemStack stack) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack present = container.getItem(slot);
            if (present.isEmpty() || ItemStack.isSameItemSameComponents(present, stack)
                    && present.getCount() < present.getMaxStackSize()) {
                return true;
            }
        }
        return false;
    }

    private static ItemStack insert(Container container, ItemStack stack) {
        ItemStack rest = stack.copy();
        for (int slot = 0; slot < container.getContainerSize() && !rest.isEmpty(); slot++) {
            ItemStack present = container.getItem(slot);
            if (!present.isEmpty() && ItemStack.isSameItemSameComponents(present, rest)) {
                int move = Math.min(rest.getCount(), present.getMaxStackSize() - present.getCount());
                if (move > 0) {
                    present.grow(move);
                    rest.shrink(move);
                }
            }
        }
        for (int slot = 0; slot < container.getContainerSize() && !rest.isEmpty(); slot++) {
            if (container.getItem(slot).isEmpty()) {
                container.setItem(slot, rest.split(Math.min(rest.getCount(), rest.getMaxStackSize())));
            }
        }
        container.setChanged();
        return rest;
    }

    // ---------------------------------------------------------------- 存档

    void save(ValueOutput output) {
        if (furnace == null && basket.isEmpty()) {
            return;
        }
        ValueOutput value = output.child(KEY);
        if (furnace != null) {
            value.store("furnace", BlockPos.CODEC, furnace);
        }
        if (station != null) {
            value.store("station", BlockPos.CODEC, station);
        }
        value.putString("task", task.name());
        value.putBoolean("carrying", carrying);
        value.store("basket", ItemStack.CODEC.listOf(), List.copyOf(basket));
        if (errand != null) {
            value.putString("errand_item", errand.item());
            value.putInt("errand_count", errand.count());
            value.putString("errand_to", errand.destination().name());
        }
    }

    void load(ValueInput input) {
        furnace = null;
        task = Task.IDLE;
        basket.clear();
        carrying = false;
        station = null;
        errand = null;
        input.child(KEY).ifPresent(value -> {
            furnace = value.read("furnace", BlockPos.CODEC).orElse(null);
            station = value.read("station", BlockPos.CODEC).orElse(null);
            carrying = value.getBooleanOr("carrying", false);
            value.read("basket", ItemStack.CODEC.listOf()).ifPresent(basket::addAll);
            try {
                task = Task.valueOf(value.getStringOr("task", Task.IDLE.name()));
                if (value.getString("errand_item").isPresent()) {
                    errand = new Errand(value.getStringOr("errand_item", ""), value.getIntOr("errand_count", 1),
                            Destination.valueOf(value.getStringOr("errand_to", Destination.RIM.name())));
                }
            } catch (IllegalArgumentException invalid) {
                task = Task.IDLE;
            }
            // 开箱和抛物这种几十刻的动作不跨存档：取料从头再走一遍，开着的箱盖由原版关上。
            if (task == Task.FETCH) {
                task = Task.IDLE;
            }
            if (task == Task.DELIVER || task == Task.FEED_FIRE) {
                chestTicks = 0;
            }
        });
    }
}
