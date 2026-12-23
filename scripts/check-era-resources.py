#!/usr/bin/env python3
"""check-era-resources.py — 配方/战利品表/成就的时代副本门禁

本仓的数据资源按 MC 时代分为三套目录约定，靠 `srcDir` 共享 `common` 资源：

| 时代 | 配方 | 战利品表 | 成就 |
|---|---|---|---|
| common（1.21.1+ / 26.x 共享基线） | `recipe/` | `loot_table/` | `advancement/` |
| Forge 1.18.2 / 1.20.1 | `recipes/` | `loot_tables/` | `advancements/` |
| fabric_26_1_2（原版 codec） | `recipe/` | 复用 common 单数 | `advancement/` |

旧 Forge 两代**读的是复数目录**，common 的单数文件对它们不可见——在 common
新增配方却忘了补旧线副本，会让 1.18.2/1.20.1 玩家静默缺少该配方（武器箱批次
就要求四份副本）。fabric_26_1_2 的原版 `Ingredient` codec 只接受裸字符串，
NeoForge 的 `{"item": ...}` 写法在 26.x Fabric 上解析失败，因此**带 `key`
的配方**必须有一份裸串副本。

检查项：

1. common 的每个配方 / 战利品表 / 成就，在旧 Forge 两代必须有复数副本。
2. common 中带 `key` 的配方，fabric_26_1_2 必须有裸串副本（不允许 `{"item":..}`）。
3. 所有副本目录不得有 common 里不存在的孤儿文件（死副本会掩盖漏改）。
4. 扫描到的每个 JSON 必须可解析（报文件 + 行号）。

退出码：0 = 全绿；1 = 存在失败项；2 = 仓库根目录错误。

用法
----
python check-era-resources.py
python check-era-resources.py --json
"""
import argparse
import json
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
sys.stderr.reconfigure(encoding="utf-8")

ROOT = Path(__file__).resolve().parent.parent
DATA = Path("src") / "main" / "resources" / "data" / "csgobox"

COMMON = ROOT / "common" / DATA
LEGACY = ["forge_1_18_2", "forge_1_20_1"]
FABRIC26 = ROOT / "fabric_26_1_2" / DATA

# (common 子目录, 旧 Forge 复数子目录)
ERA_DIRS = [
    ("recipe", "recipes"),
    ("loot_table/blocks", "loot_tables/blocks"),
    ("advancement", "advancements"),
]


def load_json(path: Path, results: list):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as e:
        results.append(("FAIL", f"{path.relative_to(ROOT)}:{e.lineno}: {e.msg}"))
        return None
    except OSError as e:
        results.append(("FAIL", f"{path.relative_to(ROOT)}: {e}"))
        return None


def names(path: Path) -> set:
    return {p.name for p in path.glob("*.json")} if path.is_dir() else set()


def has_key_ingredients(doc) -> bool:
    return isinstance(doc, dict) and isinstance(doc.get("key"), dict)


def bare_string_ingredients(doc) -> list:
    """返回不符合「裸字符串或裸字符串数组」的 (槽位, 值) 列表。"""
    bad = []
    key = doc.get("key") if isinstance(doc, dict) else None
    if not isinstance(key, dict):
        return bad
    for slot, value in key.items():
        if isinstance(value, str):
            continue
        if isinstance(value, list) and all(isinstance(v, str) for v in value):
            continue
        bad.append((slot, value))
    return bad


def main() -> int:
    ap = argparse.ArgumentParser(description="Era-specific datapack resource gate")
    ap.add_argument("--json", action="store_true", help="machine-readable output")
    args = ap.parse_args()

    if not COMMON.is_dir():
        print(f"ERROR: {COMMON} not found — run from the repository root", file=sys.stderr)
        return 2

    results = []
    failures = 0

    for common_sub, legacy_sub in ERA_DIRS:
        common_dir = COMMON / common_sub
        common_files = names(common_dir)
        if not common_files:
            continue
        # 先解析 common 侧（后续 fabric 规则要用）
        docs = {}
        for name in sorted(common_files):
            docs[name] = load_json(common_dir / name, results)
        failures += sum(1 for s, _ in results if s == "FAIL")

        for module in LEGACY:
            legacy_dir = ROOT / module / "src" / "main" / "resources" / "data" / "csgobox" / legacy_sub
            legacy_files = names(legacy_dir)
            missing = sorted(common_files - legacy_files)
            orphan = sorted(legacy_files - common_files)
            for name in missing:
                results.append(("FAIL", f"{module}/{legacy_sub}: missing era copy of {common_sub}/{name}"))
                failures += 1
            for name in orphan:
                results.append(("FAIL", f"{module}/{legacy_sub}: orphan copy {name} has no common/{common_sub} source"))
                failures += 1
            for name in sorted(legacy_files):
                load_json(legacy_dir / name, results)
            if not missing and not orphan:
                results.append(("OK", f"{module}/{legacy_sub}: {len(legacy_files)} era copies match common/{common_sub}"))

    # fabric_26_1_2：只要求带 key 的配方有裸串副本
    fabric_recipe = FABRIC26 / "recipe"
    fabric_files = names(fabric_recipe)
    for name in sorted(names(COMMON / "recipe")):
        doc = load_json(COMMON / "recipe" / name, results)
        if not has_key_ingredients(doc):
            continue
        if name not in fabric_files:
            results.append(("FAIL", f"fabric_26_1_2/recipe: missing 26.x copy of recipe/{name} (vanilla codec needs bare strings)"))
            failures += 1
            continue
        fabric_doc = load_json(fabric_recipe / name, results)
        if fabric_doc is None:
            failures += 1
            continue
        bad = bare_string_ingredients(fabric_doc)
        if bad:
            results.append(("FAIL",
                            f"fabric_26_1_2/recipe/{name}: non-string ingredient(s) {bad[:3]} "
                            f"(26.x vanilla Ingredient codec rejects object form)"))
            failures += 1
        else:
            results.append(("OK", f"fabric_26_1_2/recipe/{name}: bare-string ingredients"))

    # fabric_26_1_2 的成就只允许是 common 已有文件的覆盖件
    common_adv = names(COMMON / "advancement")
    for name in sorted(names(FABRIC26 / "advancement")):
        if name not in common_adv:
            results.append(("FAIL", f"fabric_26_1_2/advancement: override {name} has no common/advancement source"))
            failures += 1

    if args.json:
        print(json.dumps(
            {"failures": failures,
             "results": [{"status": s, "message": m} for s, m in results]},
            ensure_ascii=False, indent=2))
    else:
        for status, message in results:
            print(f"{status:4} {message}")

    if failures:
        print(f"\nERA RESOURCES FAILURE: {failures} problem(s)")
        return 1
    print("\nERA RESOURCES OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
