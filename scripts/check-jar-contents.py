#!/usr/bin/env python3
"""check-jar-contents.py — 发布 jar 内容完整性门禁

dev 环境读的是 `build/resources/main` 目录，玩家读的是 jar。两者不一致时
dev 永远绿、玩家拿到空壳——2026-12-23 就出现过 `fabric_1_21_1` 的
`build/libs` 里是一份 12-13 的旧 jar（`jar` 任务只写 `build/devlibs/`），
武器箱资源整体缺失。

本门禁对每个平台的最新 `build/libs/*.jar` 检查：

1. **mod 元数据**：`META-INF/neoforge.mods.toml` / `META-INF/mods.toml` /
   `fabric.mod.json` 至少一份。
2. **版本注入**：元数据里的 `${mod_version}` 必须已被替换成
   `gradle.properties` 的 `mod_version`（残留模板变量 = 玩家看到未解析版本号）。
3. **平台类**：`com/reclizer/csgobox/<module>/` 下至少有一个 `.class`
   （防止把 common 的空壳打进去）。
4. **共享资源**：中英 lang、终端机模型与图集、武器箱的模型/配方/战利品表
   （配方与战利品表允许单数或复数路径，兼容各时代）。
5. **陈旧检测**：jar 的 mtime 必须晚于 `module/src/main` 与 `common/src/main`
   各源码根的最新 mtime（`--strict` 时失败，默认只告警）。

编译产物不存在时 SKIP（CI 的 common-test job 不产 jar；发布前 preflight 用
`--require-all` 强制要求九个平台都有 jar）。

退出码：0 = 全绿（含 SKIP）；1 = 失败；2 = 仓库根目录错误。

用法
----
python check-jar-contents.py                     # 扫描已有 jar
python check-jar-contents.py --strict            # 陈旧也判失败
python check-jar-contents.py --module v1_21_1
python check-jar-contents.py --require-all       # 缺 jar 判失败
python check-jar-contents.py --json
"""
import argparse
import json
import re
import sys
import zipfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
sys.stderr.reconfigure(encoding="utf-8")

ROOT = Path(__file__).resolve().parent.parent

MODULES = [
    "forge_1_18_2", "forge_1_20_1", "v1_21_1",
    "v26_1_2", "v26_2", "forge_26_1_2", "forge_26_2",
    "fabric_1_21_1", "fabric_26_1_2",
]

METADATA = [
    "META-INF/neoforge.mods.toml",
    "META-INF/mods.toml",
    "fabric.mod.json",
]

# 共享资源：名字 -> 允许的路径集合（任一存在即通过）
REQUIRED_RESOURCES = {
    "lang/zh_cn": {"assets/csgobox/lang/zh_cn.json"},
    "lang/en_us": {"assets/csgobox/lang/en_us.json"},
    "terminal model": {"assets/csgobox/models/item/terminal.json"},
    "terminal texture": {"assets/csgobox/textures/item/terminal_palette.png"},
    "weapon_crate model": {
        "assets/csgobox/models/item/weapon_crate.json",
        "assets/csgobox/items/weapon_crate.json",
    },
    "weapon_crate recipe": {
        "data/csgobox/recipe/weapon_crate.json",
        "data/csgobox/recipes/weapon_crate.json",
    },
    "weapon_crate loot": {
        "data/csgobox/loot_table/blocks/weapon_crate.json",
        "data/csgobox/loot_tables/blocks/weapon_crate.json",
    },
}

COMMON_SOURCE_ROOTS = [
    "common/src/main/java",
    "common/src/main/resources",
    "common/src/main/mcshared",
    "common/src/main/mcshared26",
]


def read_mod_version() -> str:
    text = (ROOT / "gradle.properties").read_text(encoding="utf-8", errors="ignore")
    m = re.search(r"^mod_version=(.+)$", text, re.M)
    return m.group(1).strip() if m else ""


def newest_mtime(paths) -> float:
    newest = 0.0
    for base in paths:
        p = ROOT / base
        if not p.exists():
            continue
        if p.is_file():
            newest = max(newest, p.stat().st_mtime)
            continue
        for child in p.rglob("*"):
            try:
                if child.is_file():
                    newest = max(newest, child.stat().st_mtime)
            except OSError:
                continue
    return newest


def latest_jar(module: str):
    libs = ROOT / module / "build" / "libs"
    if not libs.is_dir():
        return None
    jars = [p for p in libs.glob("*.jar")
            if not p.name.endswith(("-sources.jar", "-javadoc.jar", "-dev.jar"))]
    return max(jars, key=lambda p: p.stat().st_mtime) if jars else None


def check_jar(module: str, jar: Path, mod_version: str, strict: bool, results: list) -> int:
    failures = 0
    try:
        with zipfile.ZipFile(jar) as zf:
            names = set(zf.namelist())
            meta = next((m for m in METADATA if m in names), None)
            if meta is None:
                results.append(("FAIL", f"{module}: jar has no mod metadata ({', '.join(METADATA)})"))
                return failures + 1
            results.append(("OK", f"{module}: metadata {meta}"))

            text = zf.read(meta).decode("utf-8", errors="ignore")
            if "${mod_version}" in text:
                results.append(("FAIL", f"{module}: metadata still contains ${{mod_version}} (version not injected)"))
                failures += 1
            elif mod_version and mod_version not in text:
                results.append(("FAIL", f"{module}: metadata does not mention mod_version {mod_version}"))
                failures += 1
            else:
                results.append(("OK", f"{module}: metadata carries version {mod_version}"))

            prefix = f"com/reclizer/csgobox/{module}/"
            if any(n.startswith(prefix) and n.endswith(".class") for n in names):
                results.append(("OK", f"{module}: platform classes present ({prefix})"))
            else:
                results.append(("FAIL", f"{module}: no class under {prefix} (wrong or empty jar)"))
                failures += 1

            for label, candidates in REQUIRED_RESOURCES.items():
                if names & candidates:
                    continue
                results.append(("FAIL", f"{module}: missing resource {label} (looked for {sorted(candidates)})"))
                failures += 1
    except (zipfile.BadZipFile, OSError) as e:
        results.append(("FAIL", f"{module}: cannot read jar {jar.name}: {e}"))
        return failures + 1

    source_mtime = newest_mtime([f"{module}/src/main", *COMMON_SOURCE_ROOTS])
    jar_mtime = jar.stat().st_mtime
    if source_mtime > jar_mtime:
        status = "FAIL" if strict else "WARN"
        results.append((status, f"{module}: {jar.name} is older than its sources — rebuild before shipping"))
        if strict:
            failures += 1
    else:
        results.append(("OK", f"{module}: {jar.name} newer than all sources"))
    return failures


def main() -> int:
    ap = argparse.ArgumentParser(description="Release jar content gate")
    ap.add_argument("--module", action="append", default=None,
                    help="module to check (repeatable; default: all nine)")
    ap.add_argument("--strict", action="store_true", help="treat stale jars as failures")
    ap.add_argument("--require-all", action="store_true", help="missing jar is a failure")
    ap.add_argument("--json", action="store_true", help="machine-readable output")
    args = ap.parse_args()

    if not (ROOT / "gradle.properties").is_file():
        print("ERROR: run from the repository root (gradle.properties not found)", file=sys.stderr)
        return 2

    mod_version = read_mod_version()
    modules = args.module or MODULES
    results = []
    failures = 0
    checked = 0

    for module in modules:
        jar = latest_jar(module)
        if jar is None:
            status = "FAIL" if args.require_all else "SKIP"
            results.append((status, f"{module}: no built jar under build/libs"))
            if args.require_all:
                failures += 1
            continue
        checked += 1
        failures += check_jar(module, jar, mod_version, args.strict, results)

    if args.json:
        print(json.dumps(
            {"failures": failures, "jars_checked": checked,
             "results": [{"status": s, "message": m} for s, m in results]},
            ensure_ascii=False, indent=2))
    else:
        for status, message in results:
            print(f"{status:4} {message}")

    if failures:
        print(f"\nJAR CONTENTS FAILURE: {failures} problem(s)")
        return 1
    print(f"\nJAR CONTENTS OK ({checked} jar(s))")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
