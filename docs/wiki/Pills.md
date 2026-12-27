# 丹方、丹药图鉴与来路

## 加一种丹

1. `data/meridian_brewing/pill_recipe/<id>.json`：照已有的写。主药组合不许和别的丹一样，起火按主药认丹方。
2. `PillOrder.IDS` 里排个位置：图鉴、创造栏都按这个次序。不在里头的数据包丹方排在最后。
3. 语言文件加 `pill.meridian_brewing.<id>` 和 `….description`，中英都要。
4. `items/pill.json` 加一个 case，配自己的 `models/item/pill_<id>.json` 和 16×16 贴图。

漏了哪样 `PillRecipeJsonTest`、`PillGuideGameTest` 会报。

## 给药效，不给成长

丹方可以多写一栏 `effects`，每条写 `type` 和自己的数；成长和药效合起来至少一项。字段多一个少一个都读不进来。

| `type` | 字段 | 做什么 |
|---|---|---|
| `oxygen_bonus` | `bonus`、`seconds` | 原版属性「氧气加成」加 `bonus` |
| `cure_and_ward` | `effects`、`seconds` | 移除列出的状态效果，之后这些效果加不上来 |
| `food` | `food`、`saturation` | 当场加饱食度、饱和度 |
| `hunger_rate` | `multiplier`、`seconds` | 走跑跳打的饥饿消耗乘这个数；自然回血付的不乘 |
| `natural_healing` | `multiplier`、`seconds` | 各部位自然回血乘这个数，和包扎连乘 |
| `fatigue_recovery` | `target`（`muscles`、`brain_and_attention`）、`half_life_seconds`、`seconds` | 疲劳额外按半衰期消退，动作占着时也退 |
| `tissue_healing` | `tissue_kinds`、`max_hp_ratio`、`seconds` | 列出的组织匀着各回上限的一份；归零的不回 |
| `qi_restore` | `attribute`、`amount`、`seconds` | 匀着往打通的经脉补真元；`meridian:none` 不挑经脉 |
| `clear_pill_toxin` | `levels`、`cooldown_seconds` | 五行丹毒各降几级，冷却内不能再服；只有带它的丹方 `toxin.levels` 可以写 0 |

- 有丹毒再服照成长的折数：管一段时间的折时长，当场的折量。解毒的「解」和清浊不折。
- 药性没散又服一颗：重新计时，不叠倍数，也不会缩短剩余时间。
- 每种药性挂一个状态效果 `meridian_brewing:pill_*`（`PillBoon`），数值每次现从丹方取（`PillBoons`）。清浊的药性在 `meridian_vanilla:incurable` 里，牛奶解不掉。

## 同一种丹的另一张丹方

别的附属也能给，文件放自己仓的 `data/meridian_brewing/pill_recipe/<丹方编号>.json`：

- 写 `"pill": "<原丹编号>"`，**不写** `growth`、`effects`、`toxin`，服下去怎样全照原丹；其余各栏照常写，`yield`、`sources`、火候时窗都可以和原方不同。
- 炼出来就是原丹，成长记在原丹名下，两张方子合起来一份上限。
- 主药组合要和所有丹方都不同。撞了、原丹不存在、多写了那三栏，都会在日志里报一句并跳过。
- 语言文件写 `pill.meridian_brewing.<丹方编号>`，丹方卷轴和图鉴用它，名字要分得开，例如「铁臂丹（虎骨方）」。不用另配图标。
- 图鉴里不另起一行，写在原丹那一行底下。

## 功效那几句

图鉴和丹丸、丹方的悬浮说明用同一份句子，由 `PillTexts` 从丹方的 `growth` 和 `effects` 拼出来，不手写。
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
| `shipwreck` | 沉船的宝藏箱 |
| `ocean_ruin` | 海底废墟大小两种箱子 |
| `witch` | 真炁境界的女巫 |
| `boss` | 凋灵、监守者、远古守卫者 |

各处掉不掉由 `meridian-brewing.properties` 的 `pill.scroll_chance.*` 定；掉的时候从写了这处的丹方里挑一张。
