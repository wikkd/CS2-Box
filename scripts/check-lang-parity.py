#!/usr/bin/env python3
"""check-lang-parity.py — 语言文件一致性与占位符门禁

扫描 `common/src/main/resources/assets/<ns>/lang/*.json`，做四类检查：

1. **JSON 合法性**：任一行级语法错误（含行号）直接失败。
2. **重复键**：`json` 模块默认静默保留最后一个同名键——重复键会让翻译
   悄无声息地覆盖，这里用 `object_pairs_hook` 显式检出。
3. **键集一致**：各语言文件的键集合必须完全相同（以 `en_us` 为基准；没有
   `en_us` 时取字典序第一个）。缺键在多语言 fallback 下表现为显示原始键名。
4. **占位符一致**：同一 key 在各语言里的格式说明符数量与转换字符必须一致
   （`%s` / `%d` / `%1$s` 都算；位置索引与书写顺序不计，因为翻译允许重排）。
   历史事故形态：`flag_stock` 的记忆占位符与键文案对不上、少写一个 `%s`
   导致 `String.format` 运行时抛 `MissingFormatArgumentException`。

退出码：0 = 全绿；1 = 存在失败项；2 = 仓库根目录错误。

用法
----
python check-lang-parity.py                 # 扫描全部命名空间
python check-lang-parity.py --namespace csgobox
python check-lang-parity.py --json
"""
import argparse
import json
import re
import sys
from collections import Counter
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
sys.stderr.reconfigure(encoding="utf-8")

ROOT = Path(__file__).resolve().parent.parent
LANG_ROOT = ROOT / "common" / "src" / "main" / "resources" / "assets"

# %[argument_index$][flags][width][.precision]conversion
FORMAT_RE = re.compile(r"%(?:(\d+)\$)?([-+ 0,(]*)(\d+)?(\.\d+)?([a-zA-Z%])")


class DuplicateKey(Exception):
    pass


def load_lang(path: Path) -> dict:
    seen = []

    def hook(pairs):
        keys = [k for k, _ in pairs]
        dupes = [k for k, n in Counter(keys).items() if n > 1]
        if dupes:
            raise DuplicateKey(f"duplicate key(s): {', '.join(sorted(dupes))}")
        seen.extend(keys)
        return dict(pairs)

    return json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=hook)


def conversions(value: str) -> Counter:
    """格式说明符的转换字符计数；`%%` 是字面量，不计。"""
    out = Counter()
    for m in FORMAT_RE.finditer(value):
        conv = m.group(5)
        if conv == "%":
            continue
        out[conv] += 1
    return out


def check_namespace(ns_dir: Path, results: list) -> int:
    files = sorted(ns_dir.glob("*.json"))
    if not files:
        results.append(("SKIP", f"{ns_dir.name}: no lang files"))
        return 0

    loaded = {}
    failures = 0
    for path in files:
        try:
            loaded[path] = load_lang(path)
            results.append(("OK", f"{path.relative_to(ROOT)}: {len(loaded[path])} keys"))
        except DuplicateKey as e:
            results.append(("FAIL", f"{path.relative_to(ROOT)}: {e}"))
            failures += 1
        except json.JSONDecodeError as e:
            results.append(("FAIL", f"{path.relative_to(ROOT)}:{e.lineno}: {e.msg}"))
            failures += 1

    if len(loaded) < 2:
        return failures

    base_path = next((p for p in loaded if p.name == "en_us.json"), sorted(loaded)[0])
    base = loaded[base_path]
    for path, table in sorted(loaded.items()):
        if path is base_path:
            continue
        only_base = sorted(set(base) - set(table))
        only_this = sorted(set(table) - set(base))
        for key in only_base:
            results.append(("FAIL", f"{path.name}: missing key '{key}' (present in {base_path.name})"))
            failures += 1
        for key in only_this:
            results.append(("FAIL", f"{path.name}: extra key '{key}' (not in {base_path.name})"))
            failures += 1

    for key in sorted(set(base)):
        if not isinstance(base[key], str):
            continue
        want = conversions(base[key])
        for path, table in sorted(loaded.items()):
            if path is base_path or key not in table or not isinstance(table[key], str):
                continue
            got = conversions(table[key])
            if got != want:
                results.append((
                    "FAIL",
                    f"{path.name}: placeholder mismatch for '{key}': "
                    f"expected {dict(want) or '{}'} got {dict(got) or '{}'}",
                ))
                failures += 1
    return failures


def main() -> int:
    ap = argparse.ArgumentParser(description="Language file parity gate")
    ap.add_argument("--namespace", default=None, help="only check this asset namespace")
    ap.add_argument("--json", action="store_true", help="machine-readable output")
    args = ap.parse_args()

    if not LANG_ROOT.is_dir():
        print(f"ERROR: {LANG_ROOT} not found — run from the repository root", file=sys.stderr)
        return 2

    results = []
    failures = 0
    namespaces = sorted(p for p in LANG_ROOT.iterdir() if p.is_dir() and (p / "lang").is_dir())
    if args.namespace:
        namespaces = [p for p in namespaces if p.name == args.namespace]
    if not namespaces:
        results.append(("FAIL", "no assets/<namespace>/lang directory found"))
        failures += 1

    for ns_dir in namespaces:
        failures += check_namespace(ns_dir / "lang", results)

    if args.json:
        print(json.dumps(
            {"failures": failures,
             "results": [{"status": s, "message": m} for s, m in results]},
            ensure_ascii=False, indent=2))
    else:
        for status, message in results:
            print(f"{status:4} {message}")

    if failures:
        print(f"\nLANG PARITY FAILURE: {failures} problem(s)")
        return 1
    print("\nLANG PARITY OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
