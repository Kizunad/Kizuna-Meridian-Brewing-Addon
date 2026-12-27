package dev.kizuna.meridian.brewing.client;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

/** 用法底下那排各阶按钮的宽：短字不变窄，长字按字放宽，一排放不下时先保证两行字放得下。 */
public final class FurnaceBuildTabsTest {
    @Test
    public void shortLabelsKeepTheOldWidth() {
        // 中文「一阶药炉」宽 36：仍是原来的 76。
        assertArrayEquals(new int[] {76, 76, 76},
                FurnaceBuildPane.tabWidths(new int[] {36, 36, 36}, new int[] {36, 36, 36}, 328));
    }

    @Test
    public void longLabelsGetTheirOwnWidth() {
        // 英文「Tier 3 automatic boiler」约 113 宽：按钮放到字宽加两边留白。
        assertArrayEquals(new int[] {87, 87, 131},
                FurnaceBuildPane.tabWidths(new int[] {69, 69, 113}, new int[] {41, 41, 80}, 328));
    }

    @Test
    public void sixEnglishTabsFitInTwoLinesOnTheSmallestScreen() {
        // 854×480、比例 2 的英文界面：不对的格子、三阶药炉、两座丹炉共六个，一共只有 312 宽。
        int[] twoLines = {32, 41, 41, 41, 48, 48};
        int[] widths = FurnaceBuildPane.tabWidths(new int[] {66, 75, 75, 75, 93, 93}, twoLines, 312);
        assertTrue(Arrays.toString(widths), Arrays.stream(widths).sum() <= 312);
        for (int index = 0; index < widths.length; index++) {
            assertTrue(Arrays.toString(widths), widths[index] - GlassButton.LABEL_MARGIN * 2 >= twoLines[index]);
        }
    }

    @Test
    public void oneLongHalfLineIsNotCutShort() {
        // 有一个按钮的半行字特别长：只按整行字宽比例分时它会不够宽，字被截断。
        int[] twoLines = {32, 41, 41, 80, 48};
        int[] widths = FurnaceBuildPane.tabWidths(new int[] {66, 75, 75, 113, 93}, twoLines, 316);
        for (int index = 0; index < widths.length; index++) {
            assertTrue(Arrays.toString(widths), widths[index] - GlassButton.LABEL_MARGIN * 2 >= twoLines[index]);
        }
    }

    @Test
    public void tooNarrowForTwoLinesStillStaysInTheRow() {
        int[] widths = FurnaceBuildPane.tabWidths(new int[] {113, 113}, new int[] {80, 80}, 100);
        assertArrayEquals(new int[] {50, 50}, widths);
    }

    @Test
    public void labelsBreakAtTheSpaceThatKeepsBothLinesShort() {
        // 每个字母算 1 宽：「Tier 3 automatic boiler」折在 boiler 前，「一阶药炉」没有空格不折。
        assertEquals("Tier 3 automatic".length(),
                FurnaceBuildPane.twoLineWidth("Tier 3 automatic boiler", String::length));
        assertEquals("Tier 2 pill".length(), FurnaceBuildPane.twoLineWidth("Tier 2 pill furnace", String::length));
        assertEquals(4, FurnaceBuildPane.twoLineWidth("一阶药炉", String::length));
    }
}
