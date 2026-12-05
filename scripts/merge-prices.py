#!/usr/bin/env python3
"""merge-prices.py — 把 compat-pack 的 _prices.json 片段合并进全局价格表

用法
----
python scripts/merge-prices.py <source.json> [more.json ...] <target.json>

最后一个参数为目标文件（通常 config/csbox/_prices.json，不存在的则创建），
其余为来源片段（compat-packs/<mod>-pack/_prices.json）。合并规则与
superb-warfare-pack 的既有部署惯例一致：

- 幂等：重复执行不改变结果；
- 既有键优先：目标里已有的 id 定价不被来源覆盖（多包部署先到先得）；
- 键语法按 check-ids.py 的 PRICE_KEY_RE 校验（ns:path，可选 #variant），
  值必须是非负整数或 [min, max] 闭区间（与 PriceTable/PriceRange schema 一致），
  v2.1.1 起也接受多档价：{"price": ..., "scope": {...}} 对象，或含至少一个这种
  对象的列表（至多一档不带 scope，作为默认价）；
  来源中的非法条目报错退出，不写入；
- 合并后按键排序输出（2 空格缩进 + 尾换行）。

退出码：0 = 合并成功（含无变化），1 = 参数/解析/校验失败。
"""
import json
import re
import sys

sys.stdout.reconfigure(encoding="utf-8")
sys.stderr.reconfigure(encoding="utf-8")

PRICE_KEY_RE = re.compile(r"^[a-z0-9_.-]+:[a-z0-9_./-]+(#.+)?")


def _non_negative_int(value):
    return isinstance(value, int) and not isinstance(value, bool) and value >= 0


def _is_simple_price(value):
    """固定非负整数或 [min, max] 闭区间（PriceRange，v2.0.1 schema）。"""
    if _non_negative_int(value):
        return True
    return (isinstance(value, list) and len(value) == 2
            and _non_negative_int(value[0]) and _non_negative_int(value[1])
            and value[0] <= value[1])


def _scope_ok(scope):
    """与运行时 ScopeRule.parse 同口径：only / except 二选一，1..64 个非空
    字符串标识（去空白后），每个最长 128。"""
    if not isinstance(scope, dict) or any(f not in ("only", "except") for f in scope):
        return False
    if ("only" in scope) == ("except" in scope):
        return False
    keys = scope["only" if "only" in scope else "except"]
    if not isinstance(keys, list) or not 1 <= len(keys) <= 64:
        return False
    return all(isinstance(k, str) and k.strip() and len(k.strip()) <= 128 for k in keys)


def price_value_error(value):
    """价格表取值的校验错误；None = 合法。与运行时 PriceTable.parseValue 同口径。"""
    if _is_simple_price(value):
        return None
    if not (isinstance(value, dict) or (isinstance(value, list)
                                        and any(isinstance(x, dict) for x in value))):
        return "is not a non-negative int or [min, max] range"
    tiers = value if isinstance(value, list) else [value]
    defaults = 0
    for i, tier in enumerate(tiers):
        scoped = False
        if isinstance(tier, dict):
            if any(f not in ("price", "scope") for f in tier) or "price" not in tier:
                return f'tier {i + 1}: expected a {{"price", "scope"}} object'
            scoped = tier.get("scope") is not None
            if scoped and not _scope_ok(tier["scope"]):
                return f"tier {i + 1}: bad scope"
            if not _is_simple_price(tier["price"]):
                return f"tier {i + 1}: price must be a non-negative int or [min, max] range"
        elif not _is_simple_price(tier):
            return f"tier {i + 1}: price must be a non-negative int or [min, max] range"
        if not scoped:
            defaults += 1
    if defaults > 1:
        return "at most one tier may go without a scope (the default)"
    return None


def is_valid_price_value(value):
    return price_value_error(value) is None


def load_table(path):
    try:
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
    except FileNotFoundError:
        return {}
    except json.JSONDecodeError as e:
        print(f"ERROR: {path}: bad JSON (line {e.lineno})", file=sys.stderr)
        sys.exit(1)
    if not isinstance(data, dict):
        print(f"ERROR: {path}: price table must be a JSON object", file=sys.stderr)
        sys.exit(1)
    for key, value in data.items():
        if not PRICE_KEY_RE.match(key):
            print(f"ERROR: {path}: bad key {key!r}", file=sys.stderr)
            sys.exit(1)
        err = price_value_error(value)
        if err:
            print(f"ERROR: {path}: {key!r} = {value!r} {err}", file=sys.stderr)
            sys.exit(1)
    return data


def main():
    args = sys.argv[1:]
    if len(args) < 2:
        print(__doc__, file=sys.stderr)
        sys.exit(1)
    sources, target = args[:-1], args[-1]
    table = load_table(target)
    before = len(table)
    for source in sources:
        fragment = load_table(source)
        for key, value in fragment.items():
            if key in table:
                if table[key] != value:
                    print(f"keep {key} = {table[key]} (target already priced; "
                          f"source {source} wanted {value})")
            else:
                table[key] = value
        print(f"merged {source}: +{len(fragment)} keys")
    # 目标既有键已在 update 前占位，天然「既有键优先」；此处只统计净增。
    added = len(table) - before
    with open(target, "w", encoding="utf-8", newline="\n") as f:
        json.dump(dict(sorted(table.items())), f, ensure_ascii=False, indent=2)
        f.write("\n")
    print(f"{target}: {before} -> {len(table)} keys (+{added} new)")


if __name__ == "__main__":
    main()
