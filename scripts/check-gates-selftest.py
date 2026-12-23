#!/usr/bin/env python3
"""check-gates-selftest.py — 静态门禁的负向自测（meta-test）

一个无法失败的「门禁」只是装饰。本脚本在 `build/tmp/preflight-selftest/`
里搭一个一次性夹具仓库，把 `scripts/` 下四个新门禁复制进去，然后对每个门禁
分别喂「干净夹具」（期望 rc=0）与「故意破坏的夹具」（期望 rc=1）：

- 热类门禁：白名单外的 TACZ import、字节码斜杠形态类型引用、反射字符串放行；
- lang 门禁：缺键、占位符数量漂移、JSON 重复键；
- 时代副本门禁：旧 Forge 缺复数副本、26.x 副本用了对象形 ingredient；
- jar 门禁：缺资源、`${mod_version}` 未注入、`--strict` 下陈旧 jar 失败。

CI 里与门禁同 job 运行；门禁脚本改动后必须连同本自测一起过，否则新增的
检查可能从未真正生效。

用法
----
python check-gates-selftest.py
python check-gates-selftest.py --keep   # 保留夹具目录供排查

退出码：0 = 全部用例符合预期；1 = 有门禁没有按预期失败/放行。
"""
import argparse
import json
import os
import shutil
import subprocess
import sys
import time
import zipfile
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
sys.stderr.reconfigure(encoding="utf-8")

ROOT = Path(__file__).resolve().parent.parent
FIX = ROOT / "build" / "tmp" / "preflight-selftest"

GATES = [
    "check-hot-class-refs.py",
    "check-lang-parity.py",
    "check-era-resources.py",
    "check-jar-contents.py",
    "check-item-definitions.py",
    "check-dev-cache.py",
]

JAR_RESOURCES = (
    "assets/csgobox/lang/zh_cn.json",
    "assets/csgobox/lang/en_us.json",
    "assets/csgobox/models/item/terminal.json",
    "assets/csgobox/textures/item/terminal_palette.png",
    "assets/csgobox/models/item/weapon_crate.json",
    "data/csgobox/recipe/weapon_crate.json",
    "data/csgobox/loot_table/blocks/weapon_crate.json",
)


def write(path: Path, content):
    path.parent.mkdir(parents=True, exist_ok=True)
    if isinstance(content, (dict, list)):
        path.write_text(json.dumps(content, ensure_ascii=False), encoding="utf-8")
    else:
        path.write_text(content, encoding="utf-8")


def write_jar(path: Path, version: str):
    with zipfile.ZipFile(path, "w") as zf:
        zf.writestr("META-INF/neoforge.mods.toml", f'version="{version}"\n')
        zf.writestr("com/reclizer/csgobox/v1_21_1/CsgoBox.class", b"x")
        for name in JAR_RESOURCES:
            zf.writestr(name, "{}")


def build_fixture():
    if FIX.exists():
        shutil.rmtree(FIX)
    write(FIX / "gradle.properties",
          "mod_version=9.9.9\n"
          "pack_format_26_1_2=80\npack_format_26_2=81\n"
          "pack_format_forge_26_1_2=80\npack_format_forge_26_2=81\n")
    (FIX / "scripts").mkdir(parents=True)
    for name in GATES:
        shutil.copy(ROOT / "scripts" / name, FIX / "scripts" / name)

    lang = FIX / "common" / "src" / "main" / "resources" / "assets" / "csgobox" / "lang"
    write(lang / "en_us.json", {"a": "Box %s", "b": "Open"})
    write(lang / "zh_cn.json", {"a": "箱子 %s", "b": "开启"})

    data = FIX / "common" / "src" / "main" / "resources" / "data" / "csgobox"
    write(data / "recipe" / "thing.json",
          {"key": {"I": {"item": "minecraft:iron_block"}}, "result": {"id": "csgobox:thing"}})
    write(data / "recipe" / "smither.json",
          {"type": "minecraft:smithing_transform",
           "template": {"item": "minecraft:netherite_upgrade_smithing_template"},
           "base": {"item": "csgobox:thing"},
           "addition": {"item": "minecraft:netherite_ingot"}})
    write(data / "loot_table" / "blocks" / "thing.json", {"type": "minecraft:block"})
    write(data / "advancement" / "first.json", {"display": {}})

    for module in ("forge_1_18_2", "forge_1_20_1"):
        base = FIX / module / "src" / "main" / "resources" / "data" / "csgobox"
        write(base / "recipes" / "thing.json", {"result": {"item": "csgobox:thing"}})
        write(base / "recipes" / "smither.json", {"result": {"item": "csgobox:thing"}})
        write(base / "loot_tables" / "blocks" / "thing.json", {"type": "minecraft:block"})
        write(base / "advancements" / "first.json", {"display": {}})

    for module in ("v26_1_2", "v26_2", "forge_26_1_2", "forge_26_2", "fabric_26_1_2"):
        recipe = FIX / module / "src" / "main" / "resources" / "data" / "csgobox" / "recipe"
        write(recipe / "thing.json",
              {"key": {"I": "minecraft:iron_block"}, "result": {"id": "csgobox:thing"}})
        write(recipe / "smither.json",
              {"type": "minecraft:smithing_transform",
               "template": "minecraft:netherite_upgrade_smithing_template",
               "base": "csgobox:thing",
               "addition": "minecraft:netherite_ingot"})
        pf = 81 if module in ("v26_2", "forge_26_2") else 80
        write(FIX / module / "src" / "main" / "resources" / "pack.mcmeta",
              {"pack": {"description": "fixture", "pack_format": pf,
                        "supported_formats": [pf, pf]}})

    # 物品模型门禁：common 模型 + 贴图 + 五个 26.x items/ 定义齐全
    assets = FIX / "common" / "src" / "main" / "resources" / "assets" / "csgobox"
    write(assets / "models" / "item" / "thing.json",
          {"parent": "minecraft:item/generated", "textures": {"layer0": "csgobox:item/thing"}})
    (assets / "textures" / "item").mkdir(parents=True, exist_ok=True)
    (assets / "textures" / "item" / "thing.png").write_bytes(b"\x89PNG\r\n\x1a\n")
    for module in ("v26_1_2", "v26_2", "forge_26_1_2", "forge_26_2", "fabric_26_1_2"):
        write(FIX / module / "src" / "main" / "resources" / "assets" / "csgobox" / "items" / "thing.json",
              {"model": {"type": "minecraft:model", "model": "csgobox:item/thing"}})

    # 热类门禁：一个干净的平台源码 + 一个干净的假 class
    utils = FIX / "v1_21_1" / "src" / "main" / "java" / "com" / "reclizer" / "csgobox" / "v1_21_1" / "utils"
    write(utils / "AnimRenderOps.java", "package x;\npublic final class AnimRenderOps {}\n")
    classes = FIX / "v1_21_1" / "build" / "classes" / "java" / "main" / "com" / "reclizer" / "csgobox" / "v1_21_1" / "utils"
    classes.mkdir(parents=True)
    (classes / "AnimRenderOps.class").write_bytes(b"\xca\xfe\xba\xbe clean class body")

    # jar 门禁：一个资源齐全、比源码新的假 jar
    libs = FIX / "v1_21_1" / "build" / "libs"
    libs.mkdir(parents=True)
    jar = libs / "csgobox-1.21.1-9.9.9.jar"
    write_jar(jar, "9.9.9")
    future = time.time() + 5
    os.utime(jar, (future, future))


def run_gate(script: str, *extra) -> int:
    """跑一个夹具里的门禁（脚本被复制到 FIX/scripts，ROOT 自然解析到 FIX）。"""
    return subprocess.run(
        [sys.executable, "-I", str(FIX / "scripts" / script), *extra],
        capture_output=True, text=True, encoding="utf-8", errors="replace",
    ).returncode


def expect(label: str, got: int, want: int, failures: list):
    ok = got == want
    print(f"{'PASS' if ok else 'FAIL'}  {label}: rc={got} want={want}")
    if not ok:
        failures.append(label)


def main() -> int:
    ap = argparse.ArgumentParser(description="Negative self-test for the static gates")
    ap.add_argument("--keep", action="store_true", help="keep the fixture tree for inspection")
    args = ap.parse_args()

    if not (ROOT / "gradle.properties").is_file():
        print("ERROR: run from the repository root (gradle.properties not found)", file=sys.stderr)
        return 2

    build_fixture()
    failures = []

    for gate in GATES:
        extra = ("--module", "v1_21_1") if gate == "check-jar-contents.py" else ()
        expect(f"clean fixture / {gate}", run_gate(gate, *extra), 0, failures)

    # 1. 热类门禁：白名单外的 TACZ import
    stray = FIX / "v1_21_1" / "src" / "main" / "java" / "Screen.java"
    write(stray, "import com.tacz.guns.api.item.IGun;\npublic class Screen {}\n")
    expect("hot gate catches stray TACZ import", run_gate("check-hot-class-refs.py"), 1, failures)
    stray.unlink()

    # 2. 热类门禁：字节码斜杠形态类型引用 / 反射字符串放行
    cls = (FIX / "v1_21_1" / "build" / "classes" / "java" / "main" / "com" / "reclizer"
           / "csgobox" / "v1_21_1" / "utils" / "AnimRenderOps.class")
    cls.write_bytes(b"\xca\xfe\xba\xbe com/tacz/guns/client/model/bedrock/BedrockModel")
    expect("hot gate catches bytecode type reference", run_gate("check-hot-class-refs.py"), 1, failures)
    cls.write_bytes(b"\xca\xfe\xba\xbe com.tacz.Gun (reflection string only)")
    expect("hot gate ignores reflection string literals", run_gate("check-hot-class-refs.py"), 0, failures)

    # 3. lang 门禁：缺键 / 占位符漂移 / 重复键
    lang = FIX / "common" / "src" / "main" / "resources" / "assets" / "csgobox" / "lang"
    write(lang / "zh_cn.json", {"a": "箱子", "c": "多余"})
    expect("lang gate catches key drift", run_gate("check-lang-parity.py"), 1, failures)
    write(lang / "zh_cn.json", {"a": "箱子 %s %s", "b": "开启"})
    expect("lang gate catches placeholder drift", run_gate("check-lang-parity.py"), 1, failures)
    (lang / "zh_cn.json").write_text('{"a": "箱子 %s", "b": "开启", "a": "重复"}', encoding="utf-8")
    expect("lang gate catches duplicate keys", run_gate("check-lang-parity.py"), 1, failures)
    write(lang / "zh_cn.json", {"a": "箱子 %s", "b": "开启"})

    # 4. 时代副本门禁：旧 Forge 缺复数副本 / 26.x 缺副本 / 26.x 对象形 ingredient
    missing = FIX / "forge_1_20_1" / "src" / "main" / "resources" / "data" / "csgobox" / "recipes" / "thing.json"
    missing.unlink()
    expect("era gate catches missing legacy recipe", run_gate("check-era-resources.py"), 1, failures)
    write(missing, {"result": {"item": "csgobox:thing"}})
    r26 = FIX / "v26_1_2" / "src" / "main" / "resources" / "data" / "csgobox" / "recipe"
    thing26 = r26 / "thing.json"
    thing26.unlink()
    expect("era gate catches missing 26.x recipe copy", run_gate("check-era-resources.py"), 1, failures)
    write(thing26, {"key": {"I": "minecraft:iron_block"}, "result": {"id": "csgobox:thing"}})
    fabric = (FIX / "fabric_26_1_2" / "src" / "main" / "resources" / "data" / "csgobox"
              / "recipe" / "thing.json")
    write(fabric, {"key": {"I": {"item": "minecraft:iron_block"}}, "result": {"id": "csgobox:thing"}})
    expect("era gate catches object ingredient in 26.x copy", run_gate("check-era-resources.py"), 1, failures)
    write(fabric, {"key": {"I": "minecraft:iron_block"}, "result": {"id": "csgobox:thing"}})
    smither26 = (FIX / "v26_2" / "src" / "main" / "resources" / "data" / "csgobox"
                 / "recipe" / "smither.json")
    write(smither26, {"type": "minecraft:smithing_transform",
                      "template": "minecraft:netherite_upgrade_smithing_template",
                      "base": {"item": "csgobox:thing"},
                      "addition": "minecraft:netherite_ingot"})
    expect("era gate catches object smithing slot in 26.x copy",
           run_gate("check-era-resources.py"), 1, failures)
    write(smither26, {"type": "minecraft:smithing_transform",
                      "template": "minecraft:netherite_upgrade_smithing_template",
                      "base": "csgobox:thing",
                      "addition": "minecraft:netherite_ingot"})
    packmeta = FIX / "v26_1_2" / "src" / "main" / "resources" / "pack.mcmeta"
    write(packmeta, {"pack": {"description": "fixture", "pack_format": 80,
                          "min_format": 80, "max_format": 80}})
    expect("era gate catches min_format pack.mcmeta in 26.x",
           run_gate("check-era-resources.py"), 1, failures)
    write(packmeta, {"pack": {"description": "fixture", "pack_format": 80,
                             "supported_formats": [80, 80]}})

    # 5. jar 门禁：缺资源 / 版本未注入 / --strict 下的陈旧 jar
    jar = FIX / "v1_21_1" / "build" / "libs" / "csgobox-1.21.1-9.9.9.jar"
    with zipfile.ZipFile(jar, "w") as zf:
        zf.writestr("META-INF/neoforge.mods.toml", 'version="9.9.9"\n')
        zf.writestr("com/reclizer/csgobox/v1_21_1/CsgoBox.class", b"x")
    expect("jar gate catches missing resources",
           run_gate("check-jar-contents.py", "--module", "v1_21_1"), 1, failures)

    write_jar(jar, "${mod_version}")
    expect("jar gate catches un-injected version",
           run_gate("check-jar-contents.py", "--module", "v1_21_1"), 1, failures)

    write_jar(jar, "9.9.9")
    past = time.time() - 3600
    os.utime(jar, (past, past))
    write(FIX / "v1_21_1" / "src" / "main" / "java" / "Fresh.java", "class Fresh {}\n")
    expect("jar gate catches stale jar under --strict",
           run_gate("check-jar-contents.py", "--module", "v1_21_1", "--strict"), 1, failures)
    expect("jar gate treats stale jar as warning by default",
           run_gate("check-jar-contents.py", "--module", "v1_21_1"), 0, failures)

    # 6. 物品定义门禁：26.x 平台集合漂移 / 贴图缺失 / 模型指向不存在
    dropped = FIX / "v26_2" / "src" / "main" / "resources" / "assets" / "csgobox" / "items" / "thing.json"
    dropped.unlink()
    expect("item gate catches 26.x items drift",
           run_gate("check-item-definitions.py"), 1, failures)
    write(dropped, {"model": {"type": "minecraft:model", "model": "csgobox:item/thing"}})
    write(FIX / "common" / "src" / "main" / "resources" / "assets" / "csgobox" / "models" / "item" / "thing.json",
          {"parent": "minecraft:item/generated", "textures": {"layer0": "csgobox:item/ghost"}})
    expect("item gate catches missing texture",
           run_gate("check-item-definitions.py"), 1, failures)
    write(FIX / "common" / "src" / "main" / "resources" / "assets" / "csgobox" / "models" / "item" / "thing.json",
          {"parent": "minecraft:item/generated", "textures": {"layer0": "csgobox:item/thing"}})
    write(dropped, {"model": {"type": "minecraft:model", "model": "csgobox:item/ghost"}})
    expect("item gate catches dangling model reference",
           run_gate("check-item-definitions.py"), 1, failures)
    write(dropped, {"model": {"type": "minecraft:model", "model": "csgobox:item/thing"}})

    # 7. dev 缓存门禁：坏 zip 条目必须被抓到（干净夹具无缓存 → SKIP → rc 0）
    repo = FIX / ".gradle" / "mavenizer" / "repo" / "net" / "example" / "thing"
    repo.mkdir(parents=True, exist_ok=True)
    bad_jar = repo / "thing-1.0.jar"
    with zipfile.ZipFile(bad_jar, "w") as zf:
        zf.writestr("good.txt", "fine")
        zf.writestr("broken/Entry.class", b"original bytes")
    # Corrupt one byte in the compressed payload of the second entry.
    raw = bytearray(bad_jar.read_bytes())
    idx = raw.find(b"original")
    if idx < 0:  # stored uncompressed
        idx = raw.find(b"original bytes")
    raw[idx] ^= 0xFF
    bad_jar.write_bytes(bytes(raw))
    expect("dev cache gate catches corrupt zip entry",
           run_gate("check-dev-cache.py"), 1, failures)
    shutil.rmtree(FIX / ".gradle", ignore_errors=True)
    expect("dev cache gate passes with no caches", run_gate("check-dev-cache.py"), 0, failures)

    if not args.keep and FIX.exists():
        shutil.rmtree(FIX, ignore_errors=True)

    print()
    if failures:
        print(f"SELFTEST FAILED: {len(failures)} case(s)")
        return 1
    print("SELFTEST OK: every gate rejects its broken fixture and accepts the clean one")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
