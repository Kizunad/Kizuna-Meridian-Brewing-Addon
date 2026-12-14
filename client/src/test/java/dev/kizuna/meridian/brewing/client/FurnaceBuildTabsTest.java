package dev.kizuna.meridian.brewing.client;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

/** 搭法底下那排各阶按钮的宽：短字不变窄，长字按字放宽，一排放不下时按比例分。 */
public final class FurnaceBuildTabsTest {
    @Test
    public void shortLabelsKeepTheOldWidth() {
        // 中文「一阶药炉」宽 36：仍是原来的 76。
        assertArrayEquals(new int[] {76, 76, 76}, FurnaceBuildPane.tabWidths(new int[] {36, 36, 36}, 328));
    }

    @Test
    public void longLabelsGetTheirOwnWidth() {
        // 英文「Tier 3 automatic boiler」约 113 宽：按钮放到字宽加两边留白。
        assertArrayEquals(new int[] {87, 87, 131}, FurnaceBuildPane.tabWidths(new int[] {69, 69, 113}, 328));
    }

    @Test
    public void tooManyLabelsShareTheRowByWidth() {
        int[] widths = FurnaceBuildPane.tabWidths(new int[] {66, 81, 81, 113}, 320);
        assertTrue(Arrays.toString(widths), Arrays.stream(widths).sum() <= 320);
        assertTrue(Arrays.toString(widths), widths[3] > widths[1]);
    }
}
