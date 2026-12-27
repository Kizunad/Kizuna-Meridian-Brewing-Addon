package dev.kizuna.meridian.brewing.client;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import dev.kizuna.meridian.brewing.server.BrewKind;
import org.junit.Test;

public class SoupColourTest {
    /** 二阶药炉锅身的三档铜绿，和模型贴图里的一样。 */
    private static final int[] BRONZE = {0x347060, 0x5CA48A, 0x96D6B8};
    /** 汤面贴图是灰度图，平均这么亮，乘上去才是画面里的颜色。 */
    private static final double SOUP_GREY = 200 / 255.0;
    private static final int WATER = 0x3F76E4;
    private static final double TOLD_APART = 80;

    @Test
    public void everySoupStandsOutInTheBronzePot() {
        // 每一种药、连同还没下料的清水，在青铜锅里都离锅身的颜色够远。
        for (BrewKind kind : BrewKind.values()) {
            if (!kind.qinggong()) {
                requireApart(kind.displayName(), kind.colorRgb());
            }
        }
        requireApart("清水", WATER);
    }

    @Test
    public void otherPotsKeepTheMedicineColour() {
        for (int tier : new int[] {1, 3}) {
            assertEquals(BrewKind.ARMOR_ROT.colorRgb(), SoupColour.in(tier, BrewKind.ARMOR_ROT.colorRgb()));
        }
    }

    private static void requireApart(String name, int rgb) {
        int shown = SoupColour.in(2, rgb);
        for (int pot : BRONZE) {
            double apart = distance(shown, pot);
            assertTrue(name + " 和锅身只差 " + Math.round(apart), apart >= TOLD_APART);
        }
    }

    /** 人眼对绿最敏感、对蓝最迟钝，按这个加权的颜色距离；两种完全相反的颜色约 765。 */
    private static double distance(int shown, int pot) {
        double red = (shown >> 16 & 255) * SOUP_GREY - (pot >> 16 & 255);
        double green = (shown >> 8 & 255) * SOUP_GREY - (pot >> 8 & 255);
        double blue = (shown & 255) * SOUP_GREY - (pot & 255);
        double warm = ((shown >> 16 & 255) * SOUP_GREY + (pot >> 16 & 255)) / 2 / 256;
        return Math.sqrt((2 + warm) * red * red + 4 * green * green + (3 - warm) * blue * blue);
    }
}
