#!/usr/bin/env python3
"""check-hot-class-refs.py — 热类可选模组引用门禁

把 2.1.0 的线上事故固化成门禁：**所有玩家都会加载的类**（屏幕、渲染门面、
策略链）不得携带 compileOnly 可选模组（TACZ / Curios 等）的类型引用。

背景（不可忘记）：JVM 在**类验证阶段**（方法执行之前）就会解析跨类型可赋值性
——`BedrockAmmoModel` 传给 `BedrockModel` 形参时验证器必须加载两个 TACZ 类。
所以方法体里写 `ModList.isLoaded("tacz") && ...` 完全无效：未装 TACZ 的客户端
一碰 `AnimRenderOps`（哪怕只是 `blitTextured`）就抛
`NoClassDefFoundError: com/tacz/guns/client/model/bedrock/BedrockModel`。

两类检查：

1. **字节码检查（权威）**：热类的编译产物不得含 `com/tacz` /
   `top/theillusivec4` 常量池字符串。读取 .class 原始字节搜索 modified-UTF8
   常量，比 javap 快且无 JDK 依赖；内部类（`AnimRenderOps$1`）一并扫描。
   编译产物不存在时 SKIP（CI 的 common-test job 未编译，preflight 在有产物时
   自动升级为权威检查）。

2. **源码检查（早期防线）**：任何 `import com.tacz.*` / `import
   top.theillusivec4.curios.*` 的文件必须落在显式白名单里（每个白名单项
   都记录了为什么安全），白名单之外的新文件一律 FAIL——阻止事故复发。

退出码：0 = 全绿（含 SKIP）；1 = 存在违规；2 = 仓库根目录/参数错误。

用法
----
python check-hot-class-refs.py                 # 源码 + 有产物时的字节码
python check-hot-class-refs.py --source-only   # 只跑源码检查（无构建环境）
python check-hot-class-refs.py --bytecode-only # 只跑字节码检查
python check-hot-class-refs.py --json          # 机器可读输出
"""
import argparse
import json
import os
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
sys.stderr.reconfigure(encoding="utf-8")

ROOT = Path(__file__).resolve().parent.parent

MODULES = [
    "forge_1_18_2", "forge_1_20_1", "v1_21_1",
    "v26_1_2", "v26_2", "forge_26_1_2", "forge_26_2",
    "fabric_1_21_1", "fabric_26_1_2",
]

# 热类：会被「每一个玩家」加载的入口类（屏幕、渲染门面、策略链、中立门面）。
# 只写类名，模块内按文件名匹配（含内部类）。
HOT_CLASSES = [
    "AnimRenderOps",
    "ItemPreviewStrategies",
    "TaczPreview",
    "CuriosPreview",
]

# 字节码里禁止出现的常量池前缀。
# 只查斜杠形态：JVM 的**类型引用**在常量池里一律写作 `com/tacz/...`；
# 点号形态只可能是源码里的字符串字面量（例如 forge_1_18_2 的
# `resolveTaczClass("com.tacz.guns.api.TimelessAPI")` 反射桥），字符串不参与
# 类验证，属安全写法，不得误判。
FORBIDDEN_MARKERS = [b"com/tacz", b"top/theillusivec4"]

# 源码引用白名单：允许出现该 import 的文件名 -> 允许原因。
# 新增条目必须在 PR 里说明为什么这个类不会在验证期被加载。
SOURCE_ALLOWLIST = {
    "com.tacz": {
        "TaczPreviewImpl.java": "TACZ 预览唯一实现，必须持有全部 TACZ 类型；经 TaczPreview 门面惰性加载",
        "TaczInspectViewportImpl.java": "TACZ 原生第一人称检视视口，只在检视路由命中且 TACZ 在场时装配",
        # BoxItemCodec 只用验证器安全形状（instanceof / 缺失 owner 调用 / 方法引用），
        # 2026-12-23 JVM 实跑 15 个形状实证；见 KEY-FILES.md「验证器规则」。
        "BoxItemCodec.java": "只用验证期安全形状（instanceof + 缺失 owner 调用），JVM 形状实验实证",
    },
    "top.theillusivec4.curios": {
        "CuriosPreviewImpl.java": "Curios 穿戴预览唯一实现，必须持有全部 Curios 类型；经 CuriosPreview 门面惰性加载",
    },
}


def source_root(module: str) -> Path:
    return ROOT / module / "src" / "main" / "java"


def bytecode_roots(module: str):
    """编译产物根（存在才返回）。不同管线输出目录不同。"""
    candidates = [
        ROOT / module / "build" / "classes" / "java" / "main",
        ROOT / module / "build" / "sourceSets" / "main",
    ]
    return [c for c in candidates if c.is_dir()]


def check_sources(results: list) -> int:
    """源码防线：白名单之外的 import 一律失败。"""
    violations = 0
    scanned = 0
    allowed_files = {name for group in SOURCE_ALLOWLIST.values() for name in group}
    for module in MODULES:
        root = source_root(module)
        if not root.is_dir():
            continue
        for java in root.rglob("*.java"):
            scanned += 1
            try:
                text = java.read_text(encoding="utf-8", errors="ignore")
            except OSError:
                continue
            if "import com.tacz" not in text and "import top.theillusivec4" not in text:
                continue
            if java.name in allowed_files:
                continue
            rel = java.relative_to(ROOT)
            results.append(("FAIL", f"optional-mod import outside allowlist: {rel}"))
            violations += 1
    if violations == 0:
        results.append(("OK", f"source scan: {scanned} java files, no optional-mod import outside the allowlist"))
    return violations


def hot_class_files(root: Path):
    """找到热类及其内部类的 .class 文件。"""
    found = []
    for cls in HOT_CLASSES:
        found.extend(root.rglob(f"{cls}.class"))
        found.extend(root.rglob(f"{cls}$*.class"))
    return sorted(set(found))


def check_bytecode(results: list):
    """字节码防线：热类常量池不得含可选模组包名。返回 (violations, scanned)。"""
    violations = 0
    scanned = 0
    missing = []
    for module in MODULES:
        roots = bytecode_roots(module)
        if not roots:
            continue
        module_found = 0
        for root in roots:
            for class_file in hot_class_files(root):
                module_found += 1
                scanned += 1
                data = class_file.read_bytes()
                hit = [m.decode() for m in FORBIDDEN_MARKERS if m in data]
                if hit:
                    rel = class_file.relative_to(ROOT)
                    results.append(("FAIL", f"{rel} references {sorted(set(hit))}"))
                    violations += 1
        if module_found == 0:
            missing.append(module)
    if scanned == 0:
        results.append(("SKIP", "bytecode scan: no compiled hot classes on disk (run a module compile first)"))
    elif violations == 0:
        results.append(("OK", f"bytecode scan: {scanned} hot-class files carry zero optional-mod references"))
    if missing:
        results.append(("SKIP", f"bytecode scan skipped for modules without compiled hot classes: {', '.join(missing)}"))
    return violations, scanned


def main() -> int:
    ap = argparse.ArgumentParser(description="Hot-class optional-mod reference gate")
    ap.add_argument("--source-only", action="store_true", help="skip the bytecode scan")
    ap.add_argument("--bytecode-only", action="store_true", help="skip the source scan")
    ap.add_argument("--json", action="store_true", help="machine-readable output")
    args = ap.parse_args()

    if not (ROOT / "gradle.properties").is_file():
        print("ERROR: run from the repository root (gradle.properties not found)", file=sys.stderr)
        return 2

    results = []
    violations = 0
    if not args.bytecode_only:
        violations += check_sources(results)
    if not args.source_only:
        v, _ = check_bytecode(results)
        violations += v

    if args.json:
        print(json.dumps(
            {"violations": violations,
             "results": [{"status": s, "message": m} for s, m in results]},
            ensure_ascii=False, indent=2))
    else:
        for status, message in results:
            print(f"{status:4} {message}")

    if violations:
        print(f"\nHOT-CLASS REFS FAILURE: {violations} violation(s)")
        return 1
    print("\nHOT-CLASS REFS OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
