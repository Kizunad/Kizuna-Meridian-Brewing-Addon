#!/usr/bin/env python3
"""按炉座生成丹炉的下沉模型和方块状态。

一阶丹炉坐在营火、铁火盆、铁灶上时，炉脚离火源顶沿还有半格多的空。这里把基础模型
pill_furnace.json、pill_furnace_lit.json 整体往下挪（下沉量和 PillFurnaceBlock.Seat 一致），
再在三足底下加一副横架（两根横杆，前一根托前足，后一根托两只后足），横架搭在火源顶沿上。
改了基础模型或 Seat 的下沉量后重跑：python3 scripts/seat_pill_furnace.py
"""
import copy
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "fabric/src/main/resources/assets/meridian_brewing"
MODELS = ASSETS / "models/block"

# 和 PillFurnaceBlock.Seat 的 drop 一一对应（像素）。
SEATS = {"campfire": 8.0, "brazier": 6.95, "stove": 3.32}
BASES = ["pill_furnace", "pill_furnace_lit"]
# 横杆：沿 x 通长，z 各对着前足和两只后足的足底，厚 1 像素。
BARS = [("seat_bar_back", 10.25, 13.25), ("seat_bar_front", 2.25, 4.75)]


def bar(name, z0, z1, drop):
    face = {"texture": "#leg"}
    return {
        "__comment": name,
        "from": [0.25, round(-drop - 1, 3), z0],
        "to": [15.75, round(-drop, 3), z1],
        "faces": {side: dict(face) for side in ("north", "south", "east", "west", "up", "down")},
    }


def sunk(model, drop):
    out = copy.deepcopy(model)
    for element in out["elements"]:
        element["from"][1] = round(element["from"][1] - drop, 3)
        element["to"][1] = round(element["to"][1] - drop, 3)
        rotation = element.get("rotation")
        if rotation and "origin" in rotation:
            rotation["origin"][1] = round(rotation["origin"][1] - drop, 3)
    out["elements"] += [bar(name, z0, z1, drop) for name, z0, z1 in BARS]
    return out


def main():
    variants = {}
    for base in BASES:
        model = json.loads((MODELS / f"{base}.json").read_text(encoding="utf-8"))
        lit = base.endswith("_lit")
        variants[f"lit={str(lit).lower()},seat=ground"] = {"model": f"meridian_brewing:block/{base}"}
        for seat, drop in SEATS.items():
            name = f"{base}_{seat}"
            (MODELS / f"{name}.json").write_text(
                json.dumps(sunk(model, drop), ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            variants[f"lit={str(lit).lower()},seat={seat}"] = {"model": f"meridian_brewing:block/{name}"}
    (ASSETS / "blockstates/pill_furnace.json").write_text(
        json.dumps({"variants": variants}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
