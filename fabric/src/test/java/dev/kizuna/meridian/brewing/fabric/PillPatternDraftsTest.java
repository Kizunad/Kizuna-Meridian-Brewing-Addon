package dev.kizuna.meridian.brewing.fabric;


import static org.junit.Assert.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

/**
 * 二、三阶丹炉的角色格草稿（Agent 搭好 nbt 前放在测试资源里，nbt 到了再挪进 furnace_pattern 并按模板校）。
 * 这里只校草稿自身：格式、一格不兼两职、炉心是锚点、炉心背后是炉膛空腔、盖上出气孔、上方留空、火位数、三阶有药箱丹盒和傀儡站位。
 */
public class PillPatternDraftsTest {
    private static final List<String> ROLES = List.of("body", "fires", "inputs", "outputs", "clear", "hearth", "lid",
            "vent");

    @Test
    public void tierTwoDraftIsConsistent() throws IOException {
        Map<List<Integer>, String> cells = check("pill-v1-lv2", 2, 2, new int[] {5, 6, 5});
        ok(cells.values().stream().noneMatch(role -> role.equals("inputs") || role.equals("outputs")),
                "二阶是手炼，不该有药箱丹盒");
    }

    @Test
    public void tierThreeDraftHasChestsAndGolemSpot() throws IOException {
        Map<List<Integer>, String> cells = check("pill-v1-lv3-auto", 3, 4, new int[] {7, 7, 7});
        eq(1, count(cells, "inputs"), "三阶该有一个药箱");
        eq(1, count(cells, "outputs"), "三阶该有一个丹盒");
        JsonObject json = load("pill-v1-lv3-auto");
        List<Integer> core = anchor(json);
        // 傀儡站在炉心正前方（南一格）的地面两格高空当里，手够得着炉心。
        eq("clear", cells.get(List.of(core.get(0), 1, core.get(2) + 1)), "炉心前方地面没留傀儡站位");
        // 傀儡贴炉心正前方那面墙爬上去挂在炉心前：那一列从地面一直空到炉心上面一格。
        for (int y = 1; y <= core.get(1) + 1; y++) {
            eq("clear", cells.get(List.of(core.get(0), y, core.get(2) + 1)), "傀儡那一列第 " + y + " 层没留空");
        }
    }

    private static Map<List<Integer>, String> check(String name, int tier, int minFires, int[] size) throws IOException {
        JsonObject json = load(name);
        eq("meridian_brewing:" + name, json.get("id").getAsString());
        eq("pill", json.get("kind").getAsString());
        eq(tier, json.get("tier").getAsInt());
        Map<List<Integer>, String> cells = new HashMap<>();
        for (String role : ROLES) {
            if (!json.has(role)) {
                continue;
            }
            for (var element : json.getAsJsonArray(role)) {
                JsonArray row = element.getAsJsonArray();
                eq(4, row.size(), name + " 行宽不是 4：" + row);
                int y = row.get(0).getAsInt();
                int z = row.get(1).getAsInt();
                ok(row.get(2).getAsInt() <= row.get(3).getAsInt(), name + " 起止列颠倒：" + row);
                for (int x = row.get(2).getAsInt(); x <= row.get(3).getAsInt(); x++) {
                    ok(x >= 0 && x < size[0] && y >= 0 && y < size[1] && z >= 0 && z < size[2],
                            name + " 出界：" + List.of(x, y, z));
                    String before = cells.put(List.of(x, y, z), role);
                    isNull(before, name + " 一格兼两职：" + List.of(x, y, z) + " " + before + "/" + role);
                }
            }
        }
        List<Integer> core = anchor(json);
        eq("body", cells.get(core), name + " 锚点（炉心）不是炉身格");
        eq("clear", cells.get(List.of(core.get(0), core.get(1), core.get(2) - 1)),
                name + " 炉心背后不是炉膛空腔");
        ok(count(cells, "fires") >= minFires, name + " 火位不够 " + minFires);
        cells.forEach((pos, role) -> {
            if (role.equals("fires")) {
                eq(0, pos.get(1), name + " 火位不在底层：" + pos);
            }
        });
        ok(count(cells, "lid") > 0, name + " 没有炉盖");
        ok(count(cells, "vent") == 1, name + " 出气孔该恰有一个");
        cells.forEach((pos, role) -> {
            if (role.equals("vent")) {
                int y = pos.get(1);
                ok(cells.entrySet().stream().anyMatch(e -> e.getValue().equals("lid") && e.getKey().get(1) == y),
                        name + " 出气孔不在盖那一层");
                eq("clear", cells.get(List.of(pos.get(0), y + 1, pos.get(2))), name + " 出气孔上方没留空");
                eq("clear", cells.get(List.of(pos.get(0), y - 1, pos.get(2))), name + " 出气孔下面不是炉膛");
            }
        });
        return cells;
    }

    private static int count(Map<List<Integer>, String> cells, String role) {
        return (int) cells.values().stream().filter(role::equals).count();
    }

    private static List<Integer> anchor(JsonObject json) {
        JsonArray xyz = json.getAsJsonArray("anchor");
        return List.of(xyz.get(0).getAsInt(), xyz.get(1).getAsInt(), xyz.get(2).getAsInt());
    }

    private static JsonObject load(String name) throws IOException {
        // 三阶已转正成认炉规则（PillFurnaceForm 读的主资源），二阶还是测试资源里的草稿。
        InputStream found = PillPatternDraftsTest.class.getResourceAsStream("/pill_pattern_drafts/" + name + ".json");
        if (found == null) {
            found = PillPatternDraftsTest.class.getResourceAsStream("/meridian_brewing/pill_form/" + name + ".json");
        }
        try (InputStream input = found) {
            notNull(input, "缺草稿 " + name);
            return JsonParser.parseReader(new InputStreamReader(input, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static void eq(Object expected, Object actual, String message) {
        org.junit.Assert.assertEquals(message, expected, actual);
    }

    private static void eq(Object expected, Object actual) {
        org.junit.Assert.assertEquals(expected, actual);
    }

    private static void ok(boolean condition, String message) {
        assertTrue(message, condition);
    }

    private static void isNull(Object value, String message) {
        org.junit.Assert.assertNull(message, value);
    }

    private static void notNull(Object value, String message) {
        org.junit.Assert.assertNotNull(message, value);
    }
}
