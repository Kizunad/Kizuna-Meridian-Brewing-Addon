# 丹方、丹药图鉴与来路

## 加一种丹

1. `data/meridian_brewing/pill_recipe/<id>.json`：照已有的写。主药组合不许和别的丹一样，起火按主药认丹方。
2. `PillOrder.IDS` 里排个位置：图鉴、创造栏都按这个次序。不在里头的数据包丹方排在最后。
3. 语言文件加 `pill.meridian_brewing.<id>` 和 `….description`，中英都要。
4. `items/pill.json` 加一个 case，配自己的 `models/item/pill_<id>.json` 和 16×16 贴图。

漏了哪样 `PillRecipeJsonTest`、`PillGuideGameTest` 会报。

## 功效那几句

图鉴和丹丸、丹方的悬浮说明用同一份句子，由 `PillTexts` 从丹方的 `growth` 拼出来，不手写。
同样的数值并成一句，左右成对写「两侧」，凑齐一整片写「全身各部位」「两臂肌肉」。
上限取丹方写的和成长账许丹药给的（`meridian-human-growth.toml` 的 `pill` 份额）里小的那个。

丹方只在服务端，客户端进服和重载时由 `PillNotes` 收一份拼好的句子。

## 图鉴「丹药」一节

暂停菜单的炼药图鉴页点「丹药」，客户端发 `meridian_brewing:pill_guide`，服务端当场拼一页发回（`PillGuide`），所以 `/reload` 后跟着变。没学会的丹也列出来。

## 来路

写在丹方的 `sources`，可写几处：

| 值 | 哪里 |
|---|---|
| `apothecary` | 药铺。商人仓 `merchant/apothecary.json` 的 `pill_formulas` 要一致，那边有用例核对 |
| `witch_hut` | 沼泽小屋的箱子 |
| `stronghold_library`、`jungle_temple`、`desert_pyramid` | 要塞图书馆、丛林神庙、沙漠神殿的箱子 |
| `witch` | 真炁境界的女巫 |
| `boss` | 凋灵、监守者、远古守卫者 |

各处掉不掉由 `meridian-brewing.properties` 的 `pill.scroll_chance.*` 定；掉的时候从写了这处的丹方里挑一张。
