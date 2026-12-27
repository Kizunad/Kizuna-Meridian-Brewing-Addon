package dev.kizuna.meridian.brewing.fabric;

import dev.kizuna.meridian.brewing.fabric.climb.CopperClimb;
import dev.kizuna.meridian.brewing.server.alchemy.PillFurnace;
import dev.kizuna.meridian.brewing.server.alchemy.PillKeeperPlan;
import dev.kizuna.meridian.brewing.server.alchemy.PillRecipe;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.golem.CopperGolem;
import net.minecraft.world.entity.animal.golem.CopperGolemState;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * 一只铜傀儡守一座三阶丹炉（照 {@link FurnaceWorker} 的规矩）：起火以后从药箱取这一炉的辅药、引药（照原版开箱 60 刻），
 * 走到炉心正前方贴墙爬上去挂住，按 {@link PillKeeperPlan} 的时窗投药、武火走完封炉、温养走完开炉取丹，
 * 下来把丹放进丹盒。投主药、起火是炼丹的人自己做（选丹方是人的事）。
 * 整座放下的三阶炉不用挂墙：傀儡走上台阶，站在炉门前的踏台上做同样三段（{@link PillFurnaceForm.Station}）。
 * 三段动作用 opus-anim-012 的剪辑（ALCHEMY_FEED / SEAL / TAKE），事件落在剪辑标的刻上：投药第 12 刻，
 * 封炉第 14 刻合盖、18 和 22 刻拍盖，取丹第 10 刻掀盖、第 22 刻丹进背篮。
 */
final class PillKeeperWorker {
    private static final String KEY = "meridian_brewing:pill_keeper";
    private static final int RETRY_TICKS = 40;
    private static final int NAV_GIVE_UP_TICKS = 200;
    /** 离那一列底格心不到这么远（格）、又在同一层时，不再求路，直接走进去。 */
    private static final double FINAL_STEP = 1.6;
    private static final double REACH = 1.0;
    private static final double REACH_UP = 0.5;
    private static final double WALK_SPEED = 1.0;
    static final int FEED_TICKS = 20;
    static final int FEED_RELEASE = 12;
    static final int SEAL_TICKS = 24;
    static final int SEAL_CLOSE = 14;
    static final int SEAL_TAP_1 = 18;
    static final int SEAL_TAP_2 = 22;
    static final int TAKE_TICKS = 28;
    static final int TAKE_LIFT = 10;
    static final int TAKE_RELEASE = 22;
    /**
     * 做三段动作时身体离炉壁多远（脚底中心到墙面）。剪辑是按离墙 0.45 格拍的，那样封炉、取丹两段手会伸进墙里；
     * 按 12-17 站位对比片（alchemy-art-012/reach/）定这个距离。爬墙时贴墙（碰撞箱半宽），动作前往外挪到这里。
     */
    static final double WORK_GAP = 0.75;
    /** 离踏台上该站的点不到这么远就算站好了。 */
    private static final double ARRIVED = 1.0e-3;
    /** 炉盖那两段动作里，盖合上在第几刻；放快一点，好和傀儡按下去的那一刻对上。 */
    private static final float LID_CLOSES = 18;

    enum Task { IDLE, FETCH, CLIMB_UP, HANG, CLIMB_DOWN, DELIVER }

    enum Action { NONE, FEED, SEAL, TAKE }

    private BlockPos core;
    private Task task = Task.IDLE;
    private BlockPos chest;
    /** 取来还没投的辅药、引药（手里拿着的那一味不在这里）。 */
    private final List<ItemStack> pouch = new ArrayList<>();
    /** 手里拿的是守炉的东西（不是原版搬运的货）。 */
    private boolean carrying;
    /** 取出来的丹（或丹渣），送去丹盒。 */
    private final List<ItemStack> basket = new ArrayList<>();
    private int chestTicks;
    private int navTicks;
    private int retry;
    private Action action = Action.NONE;
    private int actionTicks;
    private boolean outFromWall;
    private String waiting = "";

    static PillKeeperWorker of(CopperGolem golem) {
        return ((WorkerAccess.GolemJobs) ((WorkerAccess) golem).meridianBrewing$job()).pill();
    }

    BlockPos core() {
        return core;
    }

    Task task() {
        return task;
    }

    Action action() {
        return action;
    }

    String waiting() {
        return waiting;
    }

    List<ItemStack> basket() {
        return List.copyOf(basket);
    }

    List<ItemStack> pouch() {
        return List.copyOf(pouch);
    }

    void bind(BlockPos anchor) {
        core = anchor.immutable();
        task = Task.IDLE;
        waiting = "";
    }

    /** 绑定且有活在手（在走、在爬、挂着、在开箱、带着东西）时原版搬运大脑让开。 */
    boolean owns(CopperGolem golem) {
        return core != null && (task != Task.IDLE || action != Action.NONE || carrying || !pouch.isEmpty()
                || !basket.isEmpty() || CopperClimb.of(golem).active() || !waiting.isEmpty());
    }

    /** 给炉窗、GameTest 的状态：工序名，等待时带原因。 */
    String status() {
        if (!waiting.isEmpty()) {
            return "WAIT:" + waiting;
        }
        return action != Action.NONE ? action.name() : task.name();
    }

    void tick(ServerLevel level, CopperGolem golem) {
        if (core == null) {
            return;
        }
        if (!(level.getBlockEntity(core) instanceof PillFurnaceBlockEntity furnace)) {
            if (level.isLoaded(core)) {
                release(golem);
            }
            return;
        }
        if (!golem.getUUID().equals(furnace.keeper())) {
            release(golem);
            return;
        }
        PillFurnaceForm.Formed formed = furnace.keptForm().orElse(null);
        if (formed == null) {
            waiting = "furnace";
            return;
        }
        if (action != Action.NONE) {
            act(furnace, formed, golem);
            return;
        }
        if (retry > 0) {
            retry--;
            return;
        }
        switch (task) {
            case IDLE -> decide(furnace, formed, golem);
            case FETCH -> fetch(furnace, formed, golem);
            case CLIMB_UP -> climbUp(formed, golem);
            case HANG -> hang(furnace, formed, golem);
            case CLIMB_DOWN -> climbDown(golem);
            case DELIVER -> deliver(level, formed, golem);
        }
    }

    /** 解雇：手里、袋里、篮里的东西落在脚下，挂在墙上的先原路下来。 */
    void release(CopperGolem golem) {
        backToWall(golem);
        CopperClimb.of(golem).retreat(golem);
        if ((action == Action.SEAL || action == Action.TAKE) && core != null
                && golem.level().getBlockEntity(core) instanceof PillFurnaceBlockEntity furnace) {
            // 做到一半走开：盖不能接着自己动。
            furnace.playLid(null, 1, Direction.EAST);
        }
        core = null;
        task = Task.IDLE;
        action = Action.NONE;
        waiting = "";
        dropBasket(golem);
        if (carrying && !golem.getMainHandItem().isEmpty() && golem.level() instanceof ServerLevel server) {
            golem.spawnAtLocation(server, golem.getMainHandItem().copy());
            golem.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }
        carrying = false;
        GolemWorkPose.set(golem, GolemWorkPose.NONE, false);
    }

    void dropBasket(CopperGolem golem) {
        if (golem.level() instanceof ServerLevel server) {
            for (ItemStack stack : pouch) {
                golem.spawnAtLocation(server, stack);
            }
            for (ItemStack stack : basket) {
                golem.spawnAtLocation(server, stack);
            }
        }
        pouch.clear();
        basket.clear();
    }

    private void hold(String reason) {
        waiting = reason;
        retry = RETRY_TICKS;
    }

    // ---------------------------------------------------------------- 排工

    private void decide(PillFurnaceBlockEntity furnace, PillFurnaceForm.Formed formed, CopperGolem golem) {
        if (!basket.isEmpty()) {
            task = Task.DELIVER;
            return;
        }
        if (!carrying && !golem.getMainHandItem().isEmpty()) {
            // 原版大脑手上有它自己的货时不接管，等它放下。
            return;
        }
        if (golem.getState() != CopperGolemState.IDLE) {
            return;
        }
        PillFurnace batch = furnace.furnace().orElse(null);
        if (batch == null) {
            // 还没起火（或刚开完炉）：没活，交回原版。袋里剩的药（上一炉没投成的）放回药箱。
            waiting = "";
            if (carrying || !pouch.isEmpty()) {
                startReturn(formed, golem);
            }
            return;
        }
        List<String> missing = missing(batch, golem);
        if (!missing.isEmpty() && fetchable(batch)) {
            if (available(furnace, formed, missing)) {
                startFetch(formed, golem, missing);
                return;
            }
            hold("missing:" + missing.getFirst());
            return;
        }
        waiting = "";
        task = Task.CLIMB_UP;
    }

    /** 起火以后、武火走完以前才去取药；武火过了时窗的那一味就不要了。 */
    private static boolean fetchable(PillFurnace batch) {
        return batch.state() == PillFurnace.State.GENTLE_FIRE || batch.state() == PillFurnace.State.STRONG_FIRE;
    }

    /** 这一炉还要投、袋里又没有的辅药和引药。 */
    private List<String> missing(PillFurnace batch, CopperGolem golem) {
        List<String> wanted = new ArrayList<>();
        PillFurnace.Snapshot now = batch.snapshot();
        PillRecipe recipe = batch.recipe();
        boolean strong = batch.state() == PillFurnace.State.STRONG_FIRE;
        if (now.accessory() == null && !(strong && now.stageSeconds() >= recipe.accessoryWindow().endSeconds())) {
            wanted.add(recipe.accessory());
        }
        if (now.catalyst() == null && !(strong && now.stageSeconds() >= recipe.catalystWindow().endSeconds())) {
            wanted.add(recipe.catalyst());
        }
        wanted.removeIf(id -> has(id, golem));
        return wanted;
    }

    /** 手里或袋里有这一味。 */
    private boolean has(String id, CopperGolem golem) {
        return pouch.stream().anyMatch(stack -> FurnaceWorker.id(stack).equals(id))
                || carrying && FurnaceWorker.id(golem.getMainHandItem()).equals(id);
    }

    private boolean available(PillFurnaceBlockEntity furnace, PillFurnaceForm.Formed formed, List<String> items) {
        ServerLevel level = (ServerLevel) furnace.getLevel();
        return formed.inputs().stream().anyMatch(pos -> container(level, pos)
                .filter(box -> items.stream().anyMatch(id -> holds(box, id))).isPresent());
    }

    private static boolean holds(Container container, String id) {
        for (ItemStack stack : container) {
            if (!stack.isEmpty() && FurnaceWorker.id(stack).equals(id)) {
                return true;
            }
        }
        return false;
    }

    private static Optional<Container> container(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof Container container ? Optional.of(container) : Optional.empty();
    }

    // ---------------------------------------------------------------- 取药、放回

    private List<String> errand = List.of();
    private boolean returning;

    private void startFetch(PillFurnaceForm.Formed formed, CopperGolem golem, List<String> items) {
        errand = List.copyOf(items);
        returning = false;
        chest = nearest(formed.inputs(), golem);
        chestTicks = 0;
        navTicks = 0;
        task = Task.FETCH;
    }

    private void startReturn(PillFurnaceForm.Formed formed, CopperGolem golem) {
        errand = List.of();
        returning = true;
        chest = nearest(formed.inputs(), golem);
        chestTicks = 0;
        navTicks = 0;
        task = Task.FETCH;
    }

    private static BlockPos nearest(List<BlockPos> chests, CopperGolem golem) {
        return chests.stream().min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(golem.position())))
                .orElseThrow();
    }

    private void fetch(PillFurnaceBlockEntity furnace, PillFurnaceForm.Formed formed, CopperGolem golem) {
        ServerLevel level = (ServerLevel) furnace.getLevel();
        var found = container(level, chest);
        if (found.isEmpty()) {
            task = Task.IDLE;
            hold("chest");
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
        Container box = found.orElseThrow();
        chestTicks++;
        if (chestTicks == 1) {
            open(golem, box, chest, returning ? CopperGolemState.DROPPING_ITEM : CopperGolemState.GETTING_ITEM);
        }
        if (chestTicks == CHEST_SOUND_TICK) {
            golem.playSound(returning ? SoundEvents.COPPER_GOLEM_ITEM_DROP : SoundEvents.COPPER_GOLEM_ITEM_GET);
        }
        if (chestTicks < FurnaceWorker.CHEST_TICKS) {
            return;
        }
        if (returning) {
            pocket(golem);
            List<ItemStack> left = new ArrayList<>();
            for (ItemStack stack : pouch) {
                ItemStack rest = insert(box, stack);
                if (!rest.isEmpty()) {
                    left.add(rest);
                }
            }
            pouch.clear();
            pouch.addAll(left);
        } else {
            // 一炉只要辅药、引药各一份：一次开箱把两样都拿上（各取一个），免得武火里来回跑两趟赶不上时窗。
            for (String id : errand) {
                ItemStack taken = take(box, id);
                if (!taken.isEmpty()) {
                    pouch.add(taken);
                }
            }
            if (!pouch.isEmpty()) {
                draw(golem, FurnaceWorker.id(pouch.getFirst()));
            }
        }
        close(golem, box);
        errand = List.of();
        task = Task.IDLE;
        if (returning && !pouch.isEmpty()) {
            hold("input_full");
        }
        returning = false;
    }

    private static ItemStack take(Container box, String id) {
        for (int slot = 0; slot < box.getContainerSize(); slot++) {
            ItemStack stack = box.getItem(slot);
            if (!stack.isEmpty() && FurnaceWorker.id(stack).equals(id)) {
                ItemStack one = stack.split(1);
                box.setChanged();
                return one;
            }
        }
        return ItemStack.EMPTY;
    }

    private static final int CHEST_SOUND_TICK = 9;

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

    private boolean walkTo(CopperGolem golem, BlockPos target) {
        if (new AABB(target).inflate(REACH, REACH_UP, REACH).intersects(golem.getBoundingBox())) {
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

    // ---------------------------------------------------------------- 爬上去挂住

    private void climbUp(PillFurnaceForm.Formed formed, CopperGolem golem) {
        var climb = CopperClimb.of(golem);
        if (climb.atTarget()) {
            if (formed.station().isPresent() && !settled(golem, formed.station().orElseThrow().at())) {
                return;
            }
            task = Task.HANG;
            outFromWall = false;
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
        if (formed.station().isPresent()) {
            // 整座放下的炉四面是台阶，从站着的地方一路走上去。
            golem.getNavigation().stop();
            if (climb.start(golem, formed.station().orElseThrow().cell()).failed()) {
                hold("route");
            }
            return;
        }
        // 先走到那一列底下（炉心正前方的地面），再贴墙往上爬。
        BlockPos foot = formed.foot();
        if (!golem.blockPosition().equals(foot)) {
            // moveTo(x, y, z) 的路径只要求走到一格以内，傀儡会停在这一列旁边不进去；
            // 所以按「正好走进这一格」求路，剩最后一格时直接让移动控制把它带到格心。
            double dx = foot.getX() + 0.5 - golem.getX();
            double dz = foot.getZ() + 0.5 - golem.getZ();
            if (golem.getBlockY() == foot.getY() && dx * dx + dz * dz < FINAL_STEP * FINAL_STEP) {
                golem.getNavigation().stop();
                golem.getMoveControl().setWantedPosition(foot.getX() + 0.5, foot.getY(), foot.getZ() + 0.5, WALK_SPEED);
            } else if (golem.getNavigation().isDone()) {
                var path = golem.getNavigation().createPath(foot, 0);
                if (path != null) {
                    golem.getNavigation().moveTo(path, WALK_SPEED);
                }
            }
            navTicks++;
            if (navTicks > NAV_GIVE_UP_TICKS) {
                navTicks = 0;
                golem.getNavigation().stop();
                hold("unreachable");
            }
            return;
        }
        navTicks = 0;
        golem.getNavigation().stop();
        var result = climb.startHang(golem, formed.hangPoint(golem.getBbWidth() / 2));
        if (result.failed()) {
            hold("route");
        }
    }

    /** 从踏台边挪到该站的点上；到了，或被挡住挪不过去，返回 true。 */
    private static boolean settled(CopperGolem golem, Vec3 spot) {
        Vec3 left = spot.subtract(golem.position()).multiply(1, 0, 1);
        if (left.length() <= ARRIVED) {
            return true;
        }
        double step = CopperClimb.speed(golem);
        Vec3 move = left.length() <= step ? left : left.normalize().scale(step);
        if (!golem.level().noCollision(golem, golem.getBoundingBox().move(move))) {
            return true;
        }
        golem.setPos(golem.position().add(move));
        golem.calculateEntityAnimation(false /* includeHeight */);
        return false;
    }

    // ---------------------------------------------------------------- 守在炉前：挂在炉心前，或站在踏台上

    private void hang(PillFurnaceBlockEntity furnace, PillFurnaceForm.Formed formed, CopperGolem golem) {
        var climb = CopperClimb.of(golem);
        if (!climb.atTarget()) {
            outFromWall = false;
            task = Task.CLIMB_UP;
            return;
        }
        faceWall(formed, golem);
        PillFurnace batch = furnace.furnace().orElse(null);
        if (batch == null) {
            leave(golem);
            return;
        }
        switch (PillKeeperPlan.next(batch)) {
            case FEED_ACCESSORY -> feedOrFetch(formed, golem, batch.recipe().accessory());
            case FEED_CATALYST -> feedOrFetch(formed, golem, batch.recipe().catalyst());
            case SEAL -> {
                begin(formed, golem, Action.SEAL, SEAL_TICKS, GolemWorkPose.ALCHEMY_SEAL);
                if (furnace.lid() != PillFurnaceBlock.Lid.CLOSED) {
                    furnace.playLid(PillFurnaceLid.Clip.CLOSE, LID_CLOSES / SEAL_CLOSE, Direction.EAST);
                }
            }
            case OPEN -> {
                begin(formed, golem, Action.TAKE, TAKE_TICKS, GolemWorkPose.ALCHEMY_TAKE);
                if (furnace.lid() == PillFurnaceBlock.Lid.CLOSED) {
                    furnace.playLid(PillFurnaceLid.Clip.TAKE, 1, Direction.EAST);
                }
            }
            case WAIT -> {
                List<String> missing = missing(batch, golem);
                if (!missing.isEmpty() && fetchable(batch) && available(furnace, formed, missing)) {
                    // 上一趟药箱里缺的那一味后来补上了：下去拿。
                    leave(golem);
                }
            }
        }
    }

    private void feedOrFetch(PillFurnaceForm.Formed formed, CopperGolem golem, String id) {
        if (!draw(golem, id)) {
            leave(golem);
            return;
        }
        begin(formed, golem, Action.FEED, FEED_TICKS, GolemWorkPose.ALCHEMY_FEED);
    }

    /** 手里换成袋里的这一味（手上原来的放回袋里）；袋里没有返回 false。 */
    private boolean draw(CopperGolem golem, String id) {
        if (carrying && FurnaceWorker.id(golem.getMainHandItem()).equals(id)) {
            return true;
        }
        for (int i = 0; i < pouch.size(); i++) {
            if (FurnaceWorker.id(pouch.get(i)).equals(id)) {
                ItemStack next = pouch.remove(i);
                pocket(golem);
                golem.setItemSlot(EquipmentSlot.MAINHAND, next);
                golem.setGuaranteedDrop(EquipmentSlot.MAINHAND);
                carrying = true;
                return true;
            }
        }
        return false;
    }

    /** 手里守炉的东西放回袋里。 */
    private void pocket(CopperGolem golem) {
        if (carrying && !golem.getMainHandItem().isEmpty()) {
            pouch.add(golem.getMainHandItem().copy());
        }
        golem.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        carrying = false;
    }

    private void leave(CopperGolem golem) {
        var climb = CopperClimb.of(golem);
        GolemWorkPose.set(golem, climb.hanging() ? GolemWorkPose.CLIMB : GolemWorkPose.NONE, false);
        backToWall(golem);
        task = Task.CLIMB_DOWN;
        climb.descend(golem);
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
            task = basket.isEmpty() ? Task.IDLE : Task.DELIVER;
        }
    }

    private void faceWall(PillFurnaceForm.Formed formed, CopperGolem golem) {
        float yaw = formed.front().getOpposite().toYRot();
        golem.setYRot(yaw);
        golem.setYBodyRot(yaw);
        golem.setYHeadRot(yaw);
    }

    /** 动作前从贴墙处往外挪到 {@link #WORK_GAP}；外面堵着就贴墙做。 */
    private void outFromWall(PillFurnaceForm.Formed formed, CopperGolem golem) {
        if (outFromWall) {
            return;
        }
        Vec3 wall = CopperClimb.of(golem).hangPoint();
        if (wall == null) {
            return;
        }
        double push = WORK_GAP - golem.getBbWidth() / 2;
        Vec3 out = wall.add(Vec3.atLowerCornerOf(formed.front().getUnitVec3i()).scale(push));
        if (push > 0 && golem.level().noCollision(golem, golem.getBoundingBox().move(out.subtract(golem.position())))) {
            golem.setPos(out);
        }
        outFromWall = true;
    }

    /** 下来之前挪回贴墙的点，爬墙路线从那里接着走。 */
    private void backToWall(CopperGolem golem) {
        Vec3 wall = CopperClimb.of(golem).hangPoint();
        if (outFromWall && wall != null) {
            golem.setPos(wall);
        }
        outFromWall = false;
    }

    // ---------------------------------------------------------------- 三段动作

    private void begin(PillFurnaceForm.Formed formed, CopperGolem golem, Action next, int ticks, GolemWorkPose pose) {
        outFromWall(formed, golem);
        action = next;
        actionTicks = 0;
        actionLength = ticks;
        GolemWorkPose.set(golem, pose, true);
    }

    private int actionLength;

    private void act(PillFurnaceBlockEntity furnace, PillFurnaceForm.Formed formed, CopperGolem golem) {
        actionTicks++;
        faceWall(formed, golem);
        switch (action) {
            case FEED -> {
                if (actionTicks == FEED_RELEASE) {
                    feed(furnace, golem);
                }
            }
            case SEAL -> {
                if (actionTicks == SEAL_CLOSE) {
                    furnace.keeperSeal();
                    furnace.lid(PillFurnaceBlock.Lid.CLOSED);
                } else if (actionTicks == SEAL_TAP_1 || actionTicks == SEAL_TAP_2) {
                    golem.playSound(SoundEvents.COPPER_HIT, 0.5F, actionTicks == SEAL_TAP_1 ? 1.1F : 0.9F);
                }
            }
            case TAKE -> {
                if (actionTicks == TAKE_LIFT) {
                    // 掀盖那一刻开炉：丹（或丹渣）拿在右手里，第 22 刻放进背篮。
                    pocket(golem);
                    List<ItemStack> taken = new ArrayList<>();
                    furnace.keeperOpen(taken::addAll);
                    if (!taken.isEmpty()) {
                        golem.setItemSlot(EquipmentSlot.MAINHAND, taken.removeFirst());
                        golem.setGuaranteedDrop(EquipmentSlot.MAINHAND);
                        carrying = true;
                        basket.addAll(taken);
                    }
                } else if (actionTicks == TAKE_RELEASE && carrying) {
                    basket.addFirst(golem.getMainHandItem().copy());
                    golem.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                    carrying = false;
                    golem.playSound(SoundEvents.COPPER_GOLEM_ITEM_GET, 0.6F, 1.2F);
                }
            }
            case NONE -> { }
        }
        if (actionTicks >= actionLength) {
            Action done = action;
            action = Action.NONE;
            // 剪辑停在末帧（贴壁待命），pose 不清，挂着等下一步；取完丹就下去送。
            if (done == Action.TAKE) {
                leave(golem);
            }
        }
    }

    private void feed(PillFurnaceBlockEntity furnace, CopperGolem golem) {
        ItemStack hand = golem.getMainHandItem();
        if (!carrying || hand.isEmpty()) {
            return;
        }
        // 炉子不收（时窗刚过、玩家抢先投了）就留在手上，回头放回药箱。
        if (furnace.keeperFeed(hand.copyWithCount(1)).accepted()) {
            hand.shrink(1);
            if (hand.isEmpty()) {
                golem.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                carrying = false;
            }
        }
    }

    // ---------------------------------------------------------------- 送丹

    private void deliver(ServerLevel level, PillFurnaceForm.Formed formed, CopperGolem golem) {
        if (basket.isEmpty()) {
            task = Task.IDLE;
            return;
        }
        if (chest == null || !formed.outputs().contains(chest)) {
            chest = formed.outputs().stream()
                    .filter(pos -> container(level, pos).filter(c -> room(c, basket.getFirst())).isPresent())
                    .min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(golem.position())))
                    .orElse(null);
            chestTicks = 0;
            navTicks = 0;
            if (chest == null) {
                hold("output_full");
                return;
            }
        }
        var found = container(level, chest);
        if (found.isEmpty()) {
            chest = null;
            return;
        }
        if (chestTicks == 0) {
            if (!walkTo(golem, chest)) {
                return;
            }
            if (occupied(level, chest, golem)) {
                waiting = "queue";
                return;
            }
        }
        waiting = "";
        Container box = found.orElseThrow();
        chestTicks++;
        if (chestTicks == 1) {
            open(golem, box, chest, CopperGolemState.DROPPING_ITEM);
        }
        if (chestTicks == CHEST_SOUND_TICK) {
            golem.playSound(SoundEvents.COPPER_GOLEM_ITEM_DROP);
        }
        if (chestTicks < FurnaceWorker.CHEST_TICKS) {
            return;
        }
        List<ItemStack> left = new ArrayList<>();
        for (ItemStack stack : basket) {
            ItemStack rest = insert(box, stack);
            if (!rest.isEmpty()) {
                left.add(rest);
            }
        }
        close(golem, box);
        basket.clear();
        basket.addAll(left);
        chest = null;
        if (left.isEmpty()) {
            task = Task.IDLE;
        } else {
            hold("output_full");
        }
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
        if (core == null && pouch.isEmpty() && basket.isEmpty()) {
            return;
        }
        ValueOutput value = output.child(KEY);
        if (core != null) {
            value.store("core", BlockPos.CODEC, core);
        }
        value.putString("task", task.name());
        value.putBoolean("carrying", carrying);
        value.store("pouch", ItemStack.CODEC.listOf(), List.copyOf(pouch));
        value.store("basket", ItemStack.CODEC.listOf(), List.copyOf(basket));
    }

    void load(ValueInput input) {
        core = null;
        task = Task.IDLE;
        action = Action.NONE;
        pouch.clear();
        basket.clear();
        carrying = false;
        outFromWall = false;
        input.child(KEY).ifPresent(value -> {
            core = value.read("core", BlockPos.CODEC).orElse(null);
            value.read("pouch", ItemStack.CODEC.listOf()).ifPresent(pouch::addAll);
            value.read("basket", ItemStack.CODEC.listOf()).ifPresent(basket::addAll);
            carrying = value.getBooleanOr("carrying", false);
            try {
                task = Task.valueOf(value.getStringOr("task", Task.IDLE.name()));
            } catch (IllegalArgumentException invalid) {
                task = Task.IDLE;
            }
            // 开箱、动作这种几十刻的事不跨存档：取药从头再走；挂墙的由爬墙存档接着，动作没做完的下一刻按炉况重来。
            if (task == Task.FETCH || task == Task.DELIVER) {
                task = Task.IDLE;
            }
        });
    }
}
