package dev.kizuna.meridian.brewing.clienttest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * 一阶丹炉坐在三种火源上的近景静图：营火、铁火盆、铁灶各一只，炉脚立在横架上、横架搭在火源顶沿。
 * 每只拍两张：斜上方一张看全貌，平视一张看炉脚、横架和顶沿贴没贴上。另拍一张三只并排的总图。
 */
public final class FurnaceSeatsClientTest implements FabricClientGameTest {
    private static final String SCENE = "furnace_seats";
    private static final int WINDOW_WIDTH = 1280;
    private static final int WINDOW_HEIGHT = 960;
    private static final String FURNACE = "meridian_brewing:pill_furnace";
    private static final int SPACING = 3;
    private static final String[][] SEATS = {
            {"campfire", "minecraft:campfire[lit=true]"},
            {"brazier", "meridian_brewing:iron_brazier[facing=south]"},
            {"stove", "meridian_brewing:iron_stove[facing=south]"},
    };
    /** 斜上方：火源南边一格半、偏东半格，眼睛比炉心底面高一点。 */
    private static final Vec3 HIGH = new Vec3(1.1, 1.75, 2.0);
    /** 平视：眼睛和火源顶沿差不多高，看横架落没落在沿上。 */
    private static final Vec3 LEVEL = new Vec3(0.5, 0.75, 1.9);

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            stage.clear();
            for (int i = 0; i < SEATS.length; i++) {
                BlockPos fire = fire(i);
                stage.place(fire, SEATS[i][1]);
                stage.place(fire.above(), FURNACE);
            }
            stage.spectate();
            BlockPos middle = fire(1);
            stage.look(stage.at(new Vec3(middle.getX() + 0.5, 2.4, 5.5)), stage.center(middle));
            stage.shoot("furnace_seats_all");
            for (int i = 0; i < SEATS.length; i++) {
                BlockPos fire = fire(i);
                Vec3 base = Vec3.atLowerCornerOf(fire);
                Vec3 target = stage.at(base.add(0.5, 0.95, 0.5));
                stage.look(stage.at(base.add(HIGH)), target);
                stage.shoot("furnace_seat_" + SEATS[i][0]);
                stage.look(stage.at(base.add(LEVEL)), stage.at(base.add(0.5, 0.6, 0.5)));
                stage.shoot("furnace_seat_" + SEATS[i][0] + "_level");
            }
        }
    }

    private static BlockPos fire(int index) {
        return new BlockPos((index - 1) * SPACING, 0, 0);
    }
}
