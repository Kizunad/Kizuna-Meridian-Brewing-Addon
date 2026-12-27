package dev.kizuna.meridian.brewing.clienttest;

import dev.kizuna.meridian.brewing.fabric.PillMotionScenes;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * 一阶小泥炉的静图：营火、灵魂营火、铁火盆（小火）、铁灶（旺火）上各一只，火都点着，正面和背面各拍一张；
 * 再拍一张没火的、一张直接放在地上的，另有一张拿在手里的。
 */
public final class ClayFurnaceClientTest implements FabricClientGameTest {
    private static final String SCENE = "clay_furnace";
    private static final int WINDOW_WIDTH = 1280;
    private static final int WINDOW_HEIGHT = 960;
    private static final int SPACING = 3;
    private static final int SMALL_FIRE = 1;
    private static final int BIG_FIRE = 4;
    /** 等服务端把火口的火告诉客户端。 */
    private static final int SETTLE = 20;
    private static final String FURNACE = "meridian_brewing:pill_furnace[facing=south]";
    private static final String[][] FIRES = {
            {"campfire", "minecraft:campfire[lit=true]"},
            {"soul_campfire", "minecraft:soul_campfire[lit=true]"},
            {"brazier_small", "meridian_brewing:iron_brazier[facing=south]"},
            {"stove_big", "meridian_brewing:iron_stove[facing=south]"},
            {"unlit", "minecraft:campfire[lit=false]"},
            {"ground", "minecraft:stone_bricks"},
    };
    private static final Vec3 FRONT = new Vec3(1.3, 1.9, 2.3);
    private static final Vec3 BACK = new Vec3(-0.6, 2.0, -1.4);

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Stage.selected(SCENE)) {
            return;
        }
        context.getInput().resizeWindow(WINDOW_WIDTH, WINDOW_HEIGHT);
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            Stage stage = Stage.prepare(context, world);
            stage.clear();
            for (int i = 0; i < FIRES.length; i++) {
                BlockPos fire = fire(i);
                stage.place(fire, FIRES[i][1]);
                stage.place(fire.above(), FURNACE);
            }
            stage.onServer(server -> PillMotionScenes.fire(server, stage.block(fire(2)), SMALL_FIRE));
            stage.onServer(server -> PillMotionScenes.fire(server, stage.block(fire(3)), BIG_FIRE));
            stage.pause(SETTLE);
            // 快捷栏里是图标，手里是立体的小泥炉。
            stage.play();
            stage.hand("weapon.mainhand", "meridian_brewing:pill_furnace");
            stage.look(stage.at(new Vec3(0.5, 1.62, 8.5)), stage.at(new Vec3(0.5, 0.9, 0.5)));
            stage.shoot("clay_item");
            stage.hand("weapon.mainhand", "air");
            stage.spectate();
            stage.look(stage.at(new Vec3(0.5, 3.2, 8.5)), stage.at(new Vec3(0.5, 0.9, 0.5)));
            stage.shoot("clay_all");
            for (int i = 0; i < FIRES.length; i++) {
                Vec3 base = Vec3.atLowerCornerOf(fire(i));
                Vec3 target = stage.at(base.add(0.5, 1.0, 0.5));
                stage.look(stage.at(base.add(FRONT)), target);
                stage.shoot("clay_" + FIRES[i][0]);
                stage.look(stage.at(base.add(BACK)), target);
                stage.shoot("clay_" + FIRES[i][0] + "_back");
            }
        }
    }

    private static BlockPos fire(int index) {
        // 六只一字排开，总图取正中。
        return new BlockPos((index * 2 - FIRES.length + 1) * SPACING / 2, 0, 0);
    }
}
