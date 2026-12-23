#!/usr/bin/env python3
"""check-dev-cache.py — 开发运行时缓存完整性门禁

2026-12-23 实战：`forge_1_20_1` 的 GameTest 在 `FireBlock.bootStrap` 阶段崩于
ASM `ClassReader` 的 `IllegalArgumentException`，排查半小时后发现根因是
`.gradle/mavenizer/repo/.../forge-1.20.1-47.4.22.jar` 里
`DropperBlockEntity.class` 的 CRC 对不上（zip 条目字节损坏）——源码、测试、
Gradle 依赖全部无辜。这类「缓存坏一个字节、报错指向 vanilla 类」的故障
不查一圈根本定位不到。

本脚本在启动 dev run / GameTest 之前校验所有会被 launch classpath 引用的
本地 jar：

1. ForgeGradle：解析 `*/build/minecraftforge/**/slime-launcher/cache/**/
   minecraft_classpath.txt` 里列出的每个 jar；
2. mavenizer 仓库：`.gradle/mavenizer/repo/**/*.jar`（生成物，最容易在磁盘
   清理/生成中断后损坏）；
3. 逐个 zip 条目做 CRC 校验（`zipfile` 读取即校验），报出坏条目与所属 jar。

退出码：0 = 全部健康（或没有可检查的缓存）；1 = 发现损坏条目；2 = 仓库根错误。

用法
----
python check-dev-cache.py
python check-dev-cache.py --skip-mavenizer
python check-dev-cache.py --json
"""
import argparse
import json
import sys
import zipfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
sys.stderr.reconfigure(encoding="utf-8")

ROOT = Path(__file__).resolve().parent.parent


def classpath_jars() -> list:
    jars = []
    for txt in ROOT.glob("*/build/minecraftforge/**/slime-launcher/cache/**/minecraft_classpath.txt"):
        try:
            text = txt.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        for line in text.splitlines():
            line = line.strip().strip('"')
            if line.lower().endswith(".jar") and Path(line).is_file():
                jars.append(Path(line))
    return sorted(set(jars))


def mavenizer_jars() -> list:
    repo = ROOT / ".gradle" / "mavenizer" / "repo"
    return sorted(repo.rglob("*.jar")) if repo.is_dir() else []


def verify_jar(path: Path) -> list:
    """Return a list of (entry, reason) corrupt entries."""
    problems = []
    try:
        with zipfile.ZipFile(path) as zf:
            for info in zf.infolist():
                if info.is_dir():
                    continue
                try:
                    with zf.open(info) as fh:
                        while fh.read(1 << 16):
                            pass
                except (zipfile.BadZipFile, OSError, ValueError) as e:
                    problems.append((info.filename, str(e)))
    except (zipfile.BadZipFile, OSError) as e:
        problems.append(("<archive>", str(e)))
    return problems


def main() -> int:
    ap = argparse.ArgumentParser(description="Dev launch cache integrity gate")
    ap.add_argument("--skip-mavenizer", action="store_true", help="only check launch classpath jars")
    ap.add_argument("--json", action="store_true", help="machine-readable output")
    args = ap.parse_args()

    if not (ROOT / "gradle.properties").is_file():
        print("ERROR: run from the repository root (gradle.properties not found)", file=sys.stderr)
        return 2

    targets = classpath_jars()
    if not args.skip_mavenizer:
        targets += mavenizer_jars()
    targets = sorted(set(targets))

    results = []
    failures = 0
    if not targets:
        results.append(("SKIP", "no dev launch caches on disk (nothing to verify)"))
    for jar in targets:
        size_mb = jar.stat().st_size / 1e6
        problems = verify_jar(jar)
        if problems:
            failures += 1
            shown = ", ".join(f"{name} ({reason})" for name, reason in problems[:3])
            results.append(("FAIL", f"{jar} ({size_mb:.1f} MB): {len(problems)} corrupt entr(ies): {shown}"))
        else:
            results.append(("OK", f"{jar} ({size_mb:.1f} MB): zip CRCs verified"))
        print(f"checked {jar.name}", file=sys.stderr)

    if args.json:
        print(json.dumps(
            {"failures": failures, "checked": len(targets),
             "results": [{"status": s, "message": m} for s, m in results]},
            ensure_ascii=False, indent=2))
    else:
        for status, message in results:
            print(f"{status:4} {message}")

    if failures:
        print(f"\nDEV CACHE FAILURE: {failures} corrupt jar(s) — delete and let Gradle regenerate "
              f"(mavenizer artifacts regenerate on the next dependency resolution)", file=sys.stderr)
        return 1
    print(f"\nDEV CACHE OK ({len(targets)} jar(s))")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
