package dev.kizuna.meridian.brewing.client;

import dev.kizuna.meridian.brewing.protocol.pb.FurnaceBlueprint;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 「药炉怎么放、怎么用」的独立画面：药方书末页的「用法」打开它；空手点到没成形的药炉时，服务端发来哪些格子不对，
 * 也是这个画面，先看「不对的格子」那一面（见 {@link FurnaceBuildPane}）。
 */
public final class FurnaceBuildScreen extends GlassSubviewScreen<FurnaceBuildPane> {
    private static final int FIRST_TIER = 1;

    /** 从别的画面打开，先看一阶。 */
    FurnaceBuildScreen(Screen parent) {
        this(FIRST_TIER, Optional.empty(), parent);
    }

    private FurnaceBuildScreen(int tier, Optional<FurnaceBlueprint> blueprint, Screen parent) {
        super(Component.translatable(BrewNames.SCREEN + "demo.build.title"),
                box -> new FurnaceBuildPane(box, tier, blueprint), parent);
    }

    static void register() {
        // 只在玩家还在世界里、没开着别的画面时弹出来；正开着背包之类就不打断，世界里的方块标记照旧有。
        FurnaceClientData.BLUEPRINT.register(blueprint -> {
            Minecraft client = Minecraft.getInstance();
            if (client.gui.screen() == null) {
                client.gui.setScreen(new FurnaceBuildScreen(blueprint.getTier(), Optional.of(blueprint),
                        null /* parent */));
            }
        });
    }

    public FurnaceBuildPane pane() {
        return view();
    }
}
