package dev.kizuna.meridian.brewing.client;

import dev.kizuna.meridian.brewing.protocol.pb.BrewTimeline;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 药方书末页「炼法」打开的独立演示：没有炉子，只有本机的演示游标，画法和炉窗里的步骤视图是同一套
 * （见 {@link BrewStepsPane}）。「返回」或 Esc 回到来时的那本书，书还停在原来那一页。
 */
public final class BrewStepsScreen extends GlassSubviewScreen<BrewStepsPane> {
    /** @param parent 返回时回到哪个画面；传 null 就回到游戏 */
    public BrewStepsScreen(BrewTimeline timeline, Screen parent) {
        super(Component.translatable(BrewNames.SCREEN + "furnace.steps"), box -> new BrewStepsPane(box, timeline),
                parent);
    }

    public BrewStepsPane pane() {
        return view();
    }
}
