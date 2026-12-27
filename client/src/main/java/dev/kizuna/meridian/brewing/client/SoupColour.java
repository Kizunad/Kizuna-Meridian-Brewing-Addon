package dev.kizuna.meridian.brewing.client;

import net.minecraft.util.Mth;

/**
 * 锅里的汤画成什么颜色。二阶药炉是青铜锅，蚀甲水、聚气汤这几种青绿的药色和锅身混在一起，有药没药看不出来：
 * 在这口锅里把色相从铜绿那一段挪开，再提亮、提艳；一、三阶的锅不是这个颜色，照药的本色画。只改画面，药瓶和药效的颜色不动。
 */
final class SoupColour {
    private static final int BRONZE_TIER = 2;
    /** 铜绿的色相和要离开它多远（一整圈是 1）。 */
    private static final float BRONZE_HUE = 157 / 360F;
    private static final float HUE_GAP = 48 / 360F;
    private static final float VIVID = 0.6F;
    private static final float BRIGHT = 0.97F;
    /** 比这还淡就当是白的，没有色相可言，只提亮。 */
    private static final float PALE = 0.12F;
    private static final int CHANNEL = 255;

    private SoupColour() {
    }

    /** {@code rgb} 是药的本色，返回在 {@code tier} 阶药炉里画的颜色。 */
    static int in(int tier, int rgb) {
        if (tier != BRONZE_TIER) {
            return rgb;
        }
        float red = (rgb >> 16 & CHANNEL) / (float) CHANNEL;
        float green = (rgb >> 8 & CHANNEL) / (float) CHANNEL;
        float blue = (rgb & CHANNEL) / (float) CHANNEL;
        float most = Math.max(red, Math.max(green, blue));
        float spread = most - Math.min(red, Math.min(green, blue));
        float saturation = most == 0 ? 0 : spread / most;
        float hue = spread == 0 ? 0 : hue(red, green, blue, most, spread);
        if (saturation > PALE) {
            float away = Mth.positiveModulo(hue - BRONZE_HUE + 0.5F, 1) - 0.5F;
            if (Math.abs(away) < HUE_GAP) {
                hue = Mth.positiveModulo(BRONZE_HUE + (away < 0 ? -HUE_GAP : HUE_GAP), 1);
            }
            saturation = Math.max(saturation, VIVID);
        }
        return Mth.hsvToRgb(hue, saturation, Math.max(most, BRIGHT)) & 0xFFFFFF;
    }

    private static float hue(float red, float green, float blue, float most, float spread) {
        // 看哪一路最亮，决定落在色环的哪三分之一。
        float turn;
        if (most == red) {
            turn = (green - blue) / spread;
        } else if (most == green) {
            turn = 2 + (blue - red) / spread;
        } else {
            turn = 4 + (red - green) / spread;
        }
        return Mth.positiveModulo(turn / 6, 1);
    }
}
