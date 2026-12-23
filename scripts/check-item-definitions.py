#!/usr/bin/env python3
"""check-item-definitions.py — 物品模型定义与贴图引用门禁

26.x（MC 26.1+）把物品模型定义挪到了 `assets/<ns>/items/*.json`，旧时代读
`assets/<ns>/models/item/*.json`。两个目录各写一遍，漏一处就是：

- 26.x 某一平台缺 `items/<id>.json` → 该物品在 26.x 上无图标（紫黑块）；
- `items/*.json` 的 `model` 指向不存在的模型 → 同上；
- 26.x 有物品但 common 没有 `models/item/<id>.json` → 旧平台无图标；
- 模型 `textures` 指向不存在的 PNG → 紫黑块（新增物品忘带贴图的经典形态）。

检查项：

1. 五个 26.x 平台的 `items/` 文件名集合必须完全一致（家族镜像）；
2. 每个 `items/*.json` 的 `model.model` 必须解析到某个模块或 common 的
   `models/<path>.json`；
3. 每个 `items/<name>.json` 必须在 common 有 `models/item/<name>.json`；
4. 所有 `csgobox:` 贴图引用必须解析到 `.png`（跨模块或 common）；
5. 扫描到的 JSON 必须可解析。

退出码：0 = 全绿（含 SKIP）；1 = 失败；2 = 仓库根目录错误。

用法
----
python check-item-definitions.py
python check-item-definitions.py --json
"""
import argparse
import json
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
sys.stderr.reconfigure(encoding="utf-8")

ROOT = Path(__file__).resolve().parent.parent
ASSETS = Path("src") / "main" / "resources" / "assets" / "csgobox"
COMMON = ROOT / "common" / ASSETS

# MC 26.1+ 的五个平台（items/ 目录约定）
MODULES_26 = ["v26_1_2", "v26_2", "forge_26_1_2", "forge_26_2", "fabric_26_1_2"]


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
    return {p.stem for p in path.glob("*.json")} if path.is_dir() else set()


def model_candidates(module: str, path: str, kind: str) -> list:
    """模型路径（如 block/weapon_crate）在模块或 common 下的候选文件。"""
    return [
        ROOT / module / ASSETS / "models" / kind / f"{path}.json",
        COMMON / "models" / kind / f"{path}.json",
    ]


def texture_candidates(module: str, path: str) -> list:
    return [
        ROOT / module / ASSETS / "textures" / f"{path}.png",
        COMMON / "textures" / f"{path}.png",
    ]


def iter_textures(node):
    if isinstance(node, dict):
        for key, value in node.items():
            if key == "textures" and isinstance(value, dict):
                for tex in value.values():
                    yield tex
            else:
                yield from iter_textures(value)
    elif isinstance(node, list):
        for value in node:
            yield from iter_textures(value)


def main() -> int:
    ap = argparse.ArgumentParser(description="Item model definition and texture reference gate")
    ap.add_argument("--json", action="store_true", help="machine-readable output")
    args = ap.parse_args()

    if not COMMON.is_dir():
        print(f"ERROR: {COMMON} not found — run from the repository root", file=sys.stderr)
        return 2

    results = []
    failures = 0

    # 1. 五个 26.x 平台的 items/ 集合一致
    per_module = {m: names(ROOT / m / ASSETS / "items") for m in MODULES_26}
    if not any(per_module.values()):
        results.append(("SKIP", "no 26.x items/ directories found (not a full checkout?)"))
    else:
        reference = "v26_1_2" if per_module.get("v26_1_2") else next(m for m, s in per_module.items() if s)
        base = per_module[reference]
        for module, items in per_module.items():
            if module == reference:
                continue
            for name in sorted(base - items):
                results.append(("FAIL", f"{module}/items: missing {name}.json (present on {reference})"))
                failures += 1
            for name in sorted(items - base):
                results.append(("FAIL", f"{module}/items: orphan {name}.json (not on {reference})"))
                failures += 1
        if not failures:
            results.append(("OK", f"26.x items/ set parity: {len(base)} definitions across {len(MODULES_26)} platforms"))

    common_models = names(COMMON / "models" / "item")

    # 2. items/*.json 的 model 引用必须解析
    for module in MODULES_26:
        items_dir = ROOT / module / ASSETS / "items"
        for path in sorted(items_dir.glob("*.json")):
            doc = load_json(path, results)
            if not isinstance(doc, dict):
                failures += 1
                continue
            model = (doc.get("model") or {}).get("model") if isinstance(doc.get("model"), dict) else None
            if not isinstance(model, str):
                results.append(("FAIL", f"{path.relative_to(ROOT)}: missing model.model string"))
                failures += 1
                continue
            if not model.startswith("csgobox:"):
                continue
            rel = model.split(":", 1)[1]
            kind = "block" if rel.startswith("block/") else "item"
            rel = rel.split("/", 1)[1] if "/" in rel else rel
            if not any(p.is_file() for p in model_candidates(module, rel, kind)):
                results.append(("FAIL", f"{path.relative_to(ROOT)}: model '{model}' does not resolve"))
                failures += 1
        if items_dir.is_dir():
            missing_legacy = sorted(names(items_dir) - common_models)
            for name in missing_legacy:
                results.append(("FAIL", f"{module}/items/{name}.json has no common models/item/{name}.json (legacy platforms lose the icon)"))
                failures += 1

    # 3. 所有 csgobox: 贴图引用必须解析到 PNG
    texture_refs = 0
    model_roots = [("common", COMMON / "models")]
    model_roots += [(m, ROOT / m / ASSETS / "models") for m in MODULES_26]
    for module, models_dir in model_roots:
        if not models_dir.is_dir():
            continue
        for path in sorted(models_dir.rglob("*.json")):
            doc = load_json(path, results)
            if doc is None:
                failures += 1
                continue
            for tex in iter_textures(doc):
                if not isinstance(tex, str) or not tex.startswith("csgobox:"):
                    continue
                texture_refs += 1
                rel = tex.split(":", 1)[1]
                if not any(p.is_file() for p in texture_candidates(module, rel)):
                    results.append(("FAIL", f"{path.relative_to(ROOT)}: texture '{tex}' does not resolve to a PNG"))
                    failures += 1
    if texture_refs:
        results.append(("OK", f"texture references: {texture_refs} csgobox textures all resolve"))

    if args.json:
        print(json.dumps(
            {"failures": failures,
             "results": [{"status": s, "message": m} for s, m in results]},
            ensure_ascii=False, indent=2))
    else:
        for status, message in results:
            print(f"{status:4} {message}")

    if failures:
        print(f"\nITEM DEFINITIONS FAILURE: {failures} problem(s)")
        return 1
    print("\nITEM DEFINITIONS OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
