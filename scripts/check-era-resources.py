#!/usr/bin/env python3
"""check-era-resources.py — 配方/战利品表/成就的时代副本门禁

本仓的数据资源按 MC 时代分为三套目录约定，靠 `srcDir` 共享 `common` 资源：

| 时代 | 配方 | 战利品表 | 成就 |
|---|---|---|---|
| common（1.21.1 及旧 Forge 的基线） | `recipe/` | `loot_table/` | `advancement/` |
| Forge 1.18.2 / 1.20.1 | `recipes/` | `loot_tables/` | `advancements/` |
| 26.x（五个平台：v26_1_2 / v26_2 / forge_26_1_2 / forge_26_2 / fabric_26_1_2） | `recipe/` 裸串副本 | 复用 common 单数 | 复用 common 单数（fabric 可覆盖） |

旧 Forge 两代**读的是复数目录**，common 的单数文件对它们不可见——在 common
新增配方却忘了补旧线副本，会让 1.18.2/1.20.1 玩家静默缺少该配方（武器箱批次
就要求四份副本）。

26.x 的 vanilla `Ingredient` codec 只接受**裸 id 字符串或裸字符串数组**；
common 的 `{"item": ...}` 对象形态在 26.x 上解析失败——不只是 fabric：
2026-12-23 CI GameTest 实证 `v26_1_2` / `v26_2` 的 GameTest 服务器日志对 8 份
配方全部报 `Couldn't parse data file`，`forge_26_1_2` / `forge_26_2` 客户端
日志同样 8 份失败。因此**每个含材料槽位（`key` 或 smithing 的
`template`/`base`/`addition`）的 common 配方**，五个 26.x 模块都必须有一份
裸串副本；模块 `processResources` 的 `duplicatesStrategy = EXCLUDE` 让模块
副本压过 common 基线。

检查项：

1. common 的每个配方 / 战利品表 / 成就，在旧 Forge 两代必须有复数副本。
2. common 中含材料槽位的配方，五个 26.x 模块必须有裸串副本（不允许对象形态）。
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
MODULES_26 = ["v26_1_2", "v26_2", "forge_26_1_2", "forge_26_2", "fabric_26_1_2"]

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


def ingredient_slots(doc) -> list:
    """返回配方里所有材料槽位的 (槽位名, 值)：shaped 的 key + smithing 三槽。"""
    if not isinstance(doc, dict):
        return []
    slots = []
    key = doc.get("key")
    if isinstance(key, dict):
        slots.extend((f"key.{slot}", value) for slot, value in key.items())
    for field in ("template", "base", "addition"):
        if field in doc:
            slots.append((field, doc[field]))
    return slots


def bare_string_ingredients(doc) -> list:
    """返回不符合「裸字符串或裸字符串数组」的 (槽位, 值) 列表。"""
    bad = []
    for slot, value in ingredient_slots(doc):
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

    # 五个 26.x 模块：含材料槽位的 common 配方都必须有裸串副本。
    recipe_names = sorted(names(COMMON / "recipe"))
    common_docs = {}
    for name in recipe_names:
        common_docs[name] = load_json(COMMON / "recipe" / name, results)
    for module in MODULES_26:
        recipe_dir = ROOT / module / "src" / "main" / "resources" / "data" / "csgobox" / "recipe"
        module_files = names(recipe_dir)
        for name in sorted(module_files - set(recipe_names)):
            results.append(("FAIL", f"{module}/recipe: orphan copy {name} has no common/recipe source"))
            failures += 1
        for name in recipe_names:
            doc = common_docs.get(name)
            if doc is None or not ingredient_slots(doc):
                continue
            if name not in module_files:
                results.append(("FAIL", f"{module}/recipe: missing 26.x copy of recipe/{name} (vanilla codec needs bare strings)"))
                failures += 1
                continue
            module_doc = load_json(recipe_dir / name, results)
            if module_doc is None:
                failures += 1
                continue
            bad = bare_string_ingredients(module_doc)
            if bad:
                results.append(("FAIL",
                                f"{module}/recipe/{name}: non-string ingredient(s) {bad[:3]} "
                                f"(26.x vanilla Ingredient codec rejects object form)"))
                failures += 1
            else:
                results.append(("OK", f"{module}/recipe/{name}: bare-string ingredients"))

    # 26.x pack.mcmeta: 26.x requires `supported_formats` (min_format/max_format are
    # only valid from pack format 82+). Wrong metadata fails the Forge 26.x resource
    # reload and later surfaces as "Can not retrieve LootModifierManager until
    # resources have loaded once" (2026-12-23 forge_26_1_2/forge_26_2 livecheck crash).
    props = {}
    props_path = ROOT / "gradle.properties"
    if props_path.is_file():
        for line in props_path.read_text(encoding="utf-8", errors="ignore").splitlines():
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                props[k.strip()] = v.strip()
    for module in MODULES_26:
        meta_path = ROOT / module / "src" / "main" / "resources" / "pack.mcmeta"
        if not meta_path.is_file():
            results.append(("FAIL", f"{module}/pack.mcmeta: missing"))
            failures += 1
            continue
        pf_key = "pack_format_" + (module[1:] if module.startswith("v") else module)
        want = props.get(pf_key)
        raw = meta_path.read_text(encoding="utf-8", errors="replace")
        try:
            doc = json.loads(raw.replace("${pack_format}", str(want)))
        except json.JSONDecodeError as e:
            results.append(("FAIL", f"{module}/pack.mcmeta: line {e.lineno}: {e.msg}"))
            failures += 1
            continue
        pack = doc.get("pack") if isinstance(doc, dict) else None
        if not isinstance(pack, dict):
            results.append(("FAIL", f"{module}/pack.mcmeta: no pack object"))
            failures += 1
            continue
        problems = []
        if want is not None and str(pack.get("pack_format")) != want:
            problems.append(f"pack_format {pack.get('pack_format')} != gradle.properties {want}")
        if "supported_formats" not in pack:
            problems.append("missing supported_formats (26.x requirement)")
        for legacy in ("min_format", "max_format"):
            if legacy in pack:
                problems.append(f"{legacy} is invalid before pack format 82")
        if problems:
            results.append(("FAIL", f"{module}/pack.mcmeta: " + "; ".join(problems)))
            failures += 1
        else:
            results.append(("OK", f"{module}/pack.mcmeta: pack_format {pack.get('pack_format')} + supported_formats"))

    # fabric_26_1_2 的成就只允许是 common 已有文件的覆盖件
    common_adv = names(COMMON / "advancement")
    fabric_adv = ROOT / "fabric_26_1_2" / DATA / "advancement"
    for name in sorted(names(fabric_adv)):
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
