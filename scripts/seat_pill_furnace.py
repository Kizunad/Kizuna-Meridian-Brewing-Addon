#!/usr/bin/env python3
"""按炉座、炉盖生成小铜炉的模型和方块状态（multipart：炉身一份、盖一份）。

小铜炉现在只在用方块搭的二、三阶炉里当炉心（housed=true）；单独放着的是小泥炉，由渲染器画，方块模型只管碎屑。

一阶丹炉坐在营火、铁火盆、铁灶上时，炉脚离火源顶沿还有半格多的空。这里把基础模型
pill_furnace.json、pill_furnace_lit.json 整体往下挪（下沉量和 PillFurnaceBlock.Seat 一致），
再在三足底下加一副横架（两根横杆，前一根托前足，后一根托两只后足），横架搭在火源顶沿上。

盖从基础模型里拆出来单做（PillFurnaceBlock.Lid）：
- closed：盖在炉口上，和基础模型一样。
- ajar：开炉取丹、出丹渣时左手提着盖钮把盖掀起悬着，盖整体抬高 LIFT 像素，炉口露出来。
- raised：炉心正上方被炉肩盖住（二、三阶）时用，只抬 LOW_LIFT 像素，刚离炉口、不进上面的方块；接着就斜放到一边。
- 斜放（north/east/south/west）：掀炉盖后盖斜靠在炉身这一侧，盖口朝外、盖钮朝炉身，底沿落在炉座上。
  模型按西侧做，其余三侧在方块状态里绕 y 转。
盖不在炉口上时炉口画一层：没烧是黑洞（vent），在烧是火光（vent_lit，自发光）。
炉脚直接站在炉膛地面上（ground）又在烧时，腹下铺一层发亮的炭火：二、三阶炉的营火埋在下面，从炉膛口看不见。

改了基础模型、Seat 的下沉量或盖的摆法后重跑：python3 scripts/seat_pill_furnace.py
"""
import copy
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "fabric/src/main/resources/assets/meridian_brewing"
MODELS = ASSETS / "models/block"

# 和 PillFurnaceBlock.Seat 的 drop 一一对应（像素）；ground 不沉。
SEATS = {"ground": 0.0, "campfire": 8.0, "brazier": 6.95, "stove": 3.32}
BASES = {False: "pill_furnace", True: "pill_furnace_lit"}
# 横杆：沿 x 通长，z 各对着前足和两只后足的足底，厚 1 像素。
BARS = [("seat_bar_back", 10.25, 13.25), ("seat_bar_front", 2.25, 4.75)]
# 盖：炉口沿 y=12 以上、x 落在盖宽 4.5–11.5 里的元素（两只耳在 x 3–4、12–13，不算）。
LID_BOTTOM = 12.0
LID_X = (4.5, 11.5)
LID_CENTER = 8.0
# 掀起悬着时抬多高（像素）。
LIFT = 4.0
# 上方有方块挡着时抬多高：盖连钮高到 y=15，抬这么多仍在本格里。
LOW_LIFT = 0.9
# 腹下的炭火：在三足中间，贴图取发亮的中间一块。
EMBERS = ([5.5, 0.0, 5.5], [10.5, 0.6, 11.5])
EMBERS_UV = [4, 4, 12, 12]
# 斜放：盖口所在平面离方块西沿多远（负数伸出方块外），往炉身倾斜的角度。
ASIDE_RIM_X = -2.0
ASIDE_LEAN = 22.5
MOUTH = ([5.5, 12.0, 5.5], [10.5, 12.02, 10.5])
# 方块状态里斜放的四侧各绕 y 转多少度（模型按西侧做）。
ASIDE_SIDES = {"west": 0, "north": 90, "east": 180, "south": 270}


def is_lid(element):
    return element["from"][1] >= LID_BOTTOM and element["from"][0] >= LID_X[0] and element["to"][0] <= LID_X[1]


def bar(name, z0, z1, drop):
    face = {"texture": "#leg"}
    return {
        "__comment": name,
        "from": [0.25, round(-drop - 1, 3), z0],
        "to": [15.75, round(-drop, 3), z1],
        "faces": {side: dict(face) for side in ("north", "south", "east", "west", "up", "down")},
    }


def shift(element, dy):
    element["from"][1] = round(element["from"][1] + dy, 3)
    element["to"][1] = round(element["to"][1] + dy, 3)
    rotation = element.get("rotation")
    if rotation and "origin" in rotation:
        rotation["origin"][1] = round(rotation["origin"][1] + dy, 3)
    return element


def part(model, elements):
    out = {key: copy.deepcopy(value) for key, value in model.items() if key != "elements"}
    out["elements"] = elements
    return out


def embers():
    faces = {side: {"uv": list(EMBERS_UV), "texture": "#glow"} for side in ("north", "south", "east", "west", "up")}
    return {"__comment": "embers", "from": list(EMBERS[0]), "to": list(EMBERS[1]), "faces": faces,
            "light_emission": 15, "shade": False}


def body(model, lit, drop):
    elements = [shift(copy.deepcopy(e), -drop) for e in model["elements"] if not is_lid(e)]
    if drop > 0:
        elements += [bar(name, z0, z1, drop) for name, z0, z1 in BARS]
    elif lit:
        elements.append(embers())
    return part(model, elements)


def lid_closed(model, drop):
    return part(model, [shift(copy.deepcopy(e), -drop) for e in model["elements"] if is_lid(e)])


def mouth(lit):
    face = {"texture": "#vent_lit" if lit else "#vent"}
    element = {"__comment": "open_mouth", "from": list(MOUTH[0]), "to": list(MOUTH[1]), "faces": {"up": face}}
    if lit:
        element["light_emission"] = 15
        element["shade"] = False
    return element


def lid_lifted(model, lit, drop, lift):
    lifted = [shift(copy.deepcopy(e), lift - drop) for e in model["elements"] if is_lid(e)]
    return part(model, lifted + [shift(mouth(lit), -drop)])


# 盖竖起来：原来朝上的一面朝东（炉身），原来朝东的一面朝上。
FACE_TURN = {"up": "east", "down": "west", "east": "up", "west": "down", "north": "north", "south": "south"}


def lid_aside(model, lit, drop):
    """盖口朝外竖在炉身西侧，底沿落在炉座上，绕底沿往炉身斜 ASIDE_LEAN 度。"""
    floor = -drop
    out = []
    for source in model["elements"]:
        if not is_lid(source):
            continue
        # 盖里的坐标：u 沿盖的直径（原 x），v 沿盖的厚度（原 y，从炉口沿起）。
        u0, u1 = source["from"][0] - LID_CENTER, source["to"][0] - LID_CENTER
        v0, v1 = source["from"][1] - LID_BOTTOM, source["to"][1] - LID_BOTTOM
        radius = LID_X[1] - LID_CENTER
        element = {key: copy.deepcopy(value) for key, value in source.items() if key not in ("from", "to", "faces")}
        element["from"] = [round(ASIDE_RIM_X + v0, 3), round(floor + radius + u0, 3), source["from"][2]]
        element["to"] = [round(ASIDE_RIM_X + v1, 3), round(floor + radius + u1, 3), source["to"][2]]
        element["faces"] = {FACE_TURN[side]: dict(face) for side, face in source["faces"].items()}
        # 斜靠：绕盖口底沿（z 轴）转，顶往炉身（+x）倒。
        element["rotation"] = {"origin": [ASIDE_RIM_X, round(floor, 3), LID_CENTER], "axis": "z",
                               "angle": -ASIDE_LEAN}
        out.append(element)
    return part(model, out + [shift(mouth(lit), -drop)])


def suffix(lit, seat):
    return ("_lit" if lit else "") + ("" if seat == "ground" else f"_{seat}")


def write(name, model):
    (MODELS / f"{name}.json").write_text(json.dumps(model, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return f"meridian_brewing:block/{name}"


def main():
    clay = write("pill_furnace_clay", {"textures": {"particle": "minecraft:block/packed_mud"}})
    parts = [{"when": {"housed": "false"}, "apply": {"model": clay}}]
    for lit, base in BASES.items():
        model = json.loads((MODELS / f"{base}.json").read_text(encoding="utf-8"))
        for seat, drop in SEATS.items():
            when = {"housed": "true", "lit": str(lit).lower(), "seat": seat}
            tail = suffix(lit, seat)
            shell = write(f"pill_furnace_body{tail}", body(model, lit, drop))
            parts.append({"when": dict(when), "apply": {"model": shell}})
            parts.append({"when": dict(when, lid="closed"),
                          "apply": {"model": write(f"pill_furnace_lid{tail}", lid_closed(model, drop))}})
            for lid, lift in (("ajar", LIFT), ("raised", LOW_LIFT)):
                lifted = write(f"pill_furnace_lid_{lid}{tail}", lid_lifted(model, lit, drop, lift))
                parts.append({"when": dict(when, lid=lid), "apply": {"model": lifted}})
            aside = write(f"pill_furnace_lid_aside{tail}", lid_aside(model, lit, drop))
            for side, turn in ASIDE_SIDES.items():
                apply = {"model": aside}
                if turn:
                    apply["y"] = turn
                parts.append({"when": dict(when, lid=side), "apply": apply})
    (ASSETS / "blockstates/pill_furnace.json").write_text(
        json.dumps({"multipart": parts}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
