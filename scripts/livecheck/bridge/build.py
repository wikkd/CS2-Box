#!/usr/bin/env python3
"""Build csbox-livebridge-0.1.0.jar with plain javac (NO Gradle).

The LiveBridge mod is an independent NeoForge 1.21.1 client test-observation
mod. It is compiled against the real runtime jars found in the installed
Minecraft/NeoForge client (all jars under libraries/ plus the 1.21.1 client
SRG jar, the NeoForge 21.1.268 universal jar, Gson 2.10.1 and the installed
csgobox jar). Only the JDK's javac is used; no Gradle daemon is started.

Usage:
    python scripts/livecheck/bridge/build.py
    python scripts/livecheck/bridge/build.py --jdk <jdk-dir> --mc-root <minecraft-dir>

Env overrides: CSBOX_JDK, CSBOX_MC_ROOT, CSBOX_LIBRARIES, CSBOX_CSGOBOX_JAR.
"""
from __future__ import annotations

import argparse
import datetime as _dt
import hashlib
import json
import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
WORKSPACE = HERE.parents[2]  # .../scripts/livecheck/bridge -> workspace root
MOD_ID = "csbox_livebridge"
MOD_VERSION = "0.1.0"
ENTRY_CLASS = "com.csbox.livebridge.LiveBridge"
REQUIRED_ENTRIES = [
    "META-INF/neoforge.mods.toml",
    "com/csbox/livebridge/LiveBridge.class",
    "com/csbox/livebridge/BridgeHttp.class",
    "com/csbox/livebridge/StateCollector.class",
    "com/csbox/livebridge/ActionExecutor.class",
    "com/csbox/livebridge/Reflect.class",
    "com/csbox/livebridge/ItemSummary.class",
]
MC_VERSION = "1.21.1-20240808.144430"
NEOFORGE_VERSION = "21.1.268"
GSON_VERSION = "2.10.1"
LOADER_VERSION = "4.0.45"
MERTGETOOL_VERSION = "2.0.0"


def default_jdk() -> Path:
    candidates = [
        os.environ.get("CSBOX_JDK"),
        r"C:\Users\FrostStarInquire\.jdks\ms-21.0.9",
        os.environ.get("JAVA_HOME"),
    ]
    for c in candidates:
        if c and (Path(c) / "bin" / "javac.exe").exists():
            return Path(c)
    return Path(r"C:\Users\FrostStarInquire\.jdks\ms-21.0.9")


def parse_args() -> argparse.Namespace:
    mc_root = Path(os.environ.get("CSBOX_MC_ROOT", r"D:\minceraft\.minecraft"))
    p = argparse.ArgumentParser(description="Build csbox-livebridge jar with javac (no Gradle)")
    p.add_argument("--jdk", type=Path, default=default_jdk(), help="JDK home containing bin/javac.exe")
    p.add_argument("--mc-root", type=Path, default=mc_root, help="Minecraft game directory (contains libraries/ and versions/)")
    p.add_argument("--libraries", type=Path, default=None, help="libraries dir (default <mc-root>/libraries)")
    p.add_argument("--csgobox-jar", type=Path, default=None, help="installed csgobox jar (optional evidence; classes are accessed reflectively)")
    p.add_argument("--out", type=Path, default=None, help="output jar path")
    p.add_argument("--build-dir", type=Path, default=None, help="build directory (default <workspace>/build/livecheck/bridge)")
    return p.parse_args()


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def run_text(cmd: list[str], timeout: int = 300) -> tuple[int, str]:
    """Runs a subprocess, decodes output defensively, returns (rc, text)."""
    try:
        proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
    except subprocess.TimeoutExpired as e:
        out = e.stdout or b""
        return 124, (out.decode("utf-8", "replace") if isinstance(out, (bytes, bytearray)) else str(out)) + "\n<TIMEOUT>"
    raw = proc.stdout or b""
    for enc in ("utf-8", "gbk", "mbcs"):
        try:
            return proc.returncode, raw.decode(enc)
        except (UnicodeDecodeError, LookupError):
            continue
    return proc.returncode, raw.decode("utf-8", "replace")


def quote_arg(p: Path | str) -> str:
    return '"' + str(p).replace("\\", "/") + '"'


def assemble_classpath(args: argparse.Namespace, libraries: Path) -> tuple[list[Path], list[str]]:
    """Explicit priority jars first, then every other library jar (minus conflicting versions)."""
    client_jar = libraries / "net" / "minecraft" / "client" / MC_VERSION / f"client-{MC_VERSION}-srg.jar"
    neoforge_jar = libraries / "net" / "neoforged" / "neoforge" / NEOFORGE_VERSION / f"neoforge-{NEOFORGE_VERSION}-universal.jar"
    gson_jar = libraries / "com" / "google" / "code" / "gson" / "gson" / GSON_VERSION / f"gson-{GSON_VERSION}.jar"
    loader_jar = libraries / "net" / "neoforged" / "fancymodloader" / "loader" / LOADER_VERSION / f"loader-{LOADER_VERSION}.jar"
    mergetool_jar = libraries / "net" / "neoforged" / "mergetool" / MERTGETOOL_VERSION / f"mergetool-{MERTGETOOL_VERSION}-api.jar"
    if args.csgobox_jar is not None:
        csgobox_jar = args.csgobox_jar
    else:
        env_csgo = os.environ.get("CSBOX_CSGOBOX_JAR")
        csgobox_jar = Path(env_csgo) if env_csgo else (args.mc_root / "versions" / "1.21.1-NeoForge" / "mods" / "csgobox-1.21.1-2.1.0.jar")

    explicit = [client_jar, neoforge_jar, gson_jar, loader_jar, mergetool_jar, csgobox_jar]
    missing_required = [str(p) for p in explicit[:5] if not p.exists()]
    if missing_required:
        raise SystemExit("missing required runtime jar(s):\n  " + "\n  ".join(missing_required))

    def excluded(p: Path) -> bool:
        s = p.as_posix().lower()
        name = p.name.lower()
        if name.endswith(("-sources.jar", "-javadoc.jar")):
            return True
        if "/net/minecraft/client/" in s and f"/{MC_VERSION.lower()}/" not in s:
            return True
        if "/net/neoforged/neoforge/" in s and f"/{NEOFORGE_VERSION}/" not in s:
            return True
        if "/com/google/code/gson/" in s and f"/{GSON_VERSION}/" not in s:
            return True
        if "/net/neoforged/fancymodloader/loader/" in s and f"/{LOADER_VERSION}/" not in s:
            return True
        if "/net/neoforged/mergetool/" in s and f"/{MERTGETOOL_VERSION}/" not in s:
            return True
        return False

    cp: list[Path] = []
    seen: set[str] = set()

    def add(p: Path) -> None:
        if not p.exists():
            return
        key = str(p.resolve()).lower()
        if key in seen:
            return
        seen.add(key)
        cp.append(p.resolve())

    notes: list[str] = []
    for p in explicit:
        if p.exists():
            add(p)
        else:
            notes.append(f"optional explicit jar missing (skipped): {p}")

    libs = sorted((q for q in libraries.rglob("*.jar") if q.is_file()), key=lambda q: q.as_posix().lower())
    for p in libs:
        if excluded(p):
            continue
        add(p)
    return cp, notes


def write_argfile(path: Path, args: argparse.Namespace, cp: list[Path], sources: list[Path], classes_dir: Path) -> None:
    lines: list[str] = []
    lines.append("-d")
    lines.append(quote_arg(classes_dir))
    lines.append("-encoding")
    lines.append("UTF-8")
    lines.append("--release")
    lines.append("21")
    lines.append("-proc:none")
    lines.append("-Xlint:all,-processing,-serial,-classfile,-options,-path")
    lines.append("-cp")
    lines.append(quote_arg(";".join(str(p) for p in cp)))
    for s in sources:
        lines.append(quote_arg(s))
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


def build_jar(classes_dir: Path, out_jar: Path) -> list[str]:
    manifest = (
        "Manifest-Version: 1.0\r\n"
        "Implementation-Title: CS2 Box LiveBridge\r\n"
        f"Implementation-Version: {MOD_VERSION}\r\n"
        "Implementation-Vendor: CS2-Box livecheck\r\n"
        "Created-By: csbox-livebridge build.py (javac)\r\n"
        "\r\n"
    ).encode("utf-8")
    out_jar.parent.mkdir(parents=True, exist_ok=True)
    tmp = out_jar.with_suffix(out_jar.suffix + ".tmp")
    if tmp.exists():
        tmp.unlink()
    entries: list[str] = []
    with zipfile.ZipFile(tmp, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        z.writestr("META-INF/MANIFEST.MF", manifest)
        entries.append("META-INF/MANIFEST.MF")
        for f in sorted(classes_dir.rglob("*")):
            if not f.is_file():
                continue
            arc = f.relative_to(classes_dir).as_posix()
            if arc == "META-INF/MANIFEST.MF":
                continue
            z.write(f, arc)
            entries.append(arc)
    os.replace(tmp, out_jar)
    return entries


def main() -> int:
    args = parse_args()
    jdk: Path = args.jdk
    javac = jdk / "bin" / "javac.exe"
    if not javac.exists():
        javac = jdk / "bin" / "javac"
    if not javac.exists():
        raise SystemExit(f"javac not found under JDK: {jdk}")
    libraries: Path = args.libraries if args.libraries is not None else args.mc_root / "libraries"
    if not libraries.is_dir():
        raise SystemExit(f"libraries directory not found: {libraries}")
    build_dir: Path = args.build_dir if args.build_dir is not None else WORKSPACE / "build" / "livecheck" / "bridge"
    out_jar: Path = args.out if args.out is not None else build_dir / f"csbox-livebridge-{MOD_VERSION}.jar"
    src_java = HERE / "src" / "main" / "java"
    src_res = HERE / "src" / "main" / "resources"
    sources = sorted(src_java.rglob("*.java"))
    if not sources:
        raise SystemExit(f"no Java sources under {src_java}")

    build_dir.mkdir(parents=True, exist_ok=True)
    classes_dir = build_dir / "classes"
    if classes_dir.exists():
        shutil.rmtree(classes_dir)
    classes_dir.mkdir(parents=True)

    cp, notes = assemble_classpath(args, libraries)
    argfile = build_dir / "_javac.args"
    write_argfile(argfile, args, cp, sources, classes_dir)

    # English diagnostics regardless of the Windows code page.
    cmd = [str(javac), "-J-Duser.language=en", "-J-Duser.country=US", f"@{argfile}"]
    rc, out = run_text(cmd, timeout=300)
    print(f"[build] javac sources={len(sources)} classpath_entries={len(cp)} rc={rc}")
    if out.strip():
        print(out.rstrip())
    if rc != 0:
        print("[build] FAILED: javac reported errors", file=sys.stderr)
        return 1

    # Copy resources (META-INF/neoforge.mods.toml etc.) next to compiled classes.
    if src_res.is_dir():
        shutil.copytree(src_res, classes_dir, dirs_exist_ok=True)

    entries = build_jar(classes_dir, out_jar)

    # ---- validation: zip structure, mods.toml, entry class ----
    problems: list[str] = []
    with zipfile.ZipFile(out_jar) as z:
        names = set(z.namelist())
        for req in REQUIRED_ENTRIES:
            if req not in names:
                problems.append(f"missing jar entry: {req}")
        bad = z.testzip()
        if bad is not None:
            problems.append(f"corrupt zip entry: {bad}")
        if "META-INF/neoforge.mods.toml" in names:
            toml_text = z.read("META-INF/neoforge.mods.toml").decode("utf-8", "replace")
            if f'modId="{MOD_ID}"' not in toml_text:
                problems.append(f"mods.toml does not declare modId=\"{MOD_ID}\"")
            if "modLoader=\"javafml\"" not in toml_text:
                problems.append("mods.toml missing modLoader=javafml")
        if "com/csbox/livebridge/LiveBridge.class" in names:
            cls = z.read("com/csbox/livebridge/LiveBridge.class")
            if MOD_ID.encode("utf-8") not in cls:
                problems.append("LiveBridge.class does not reference mod id string")
            if b"net/neoforged/fml/common/Mod" not in cls:
                problems.append("LiveBridge.class missing @Mod annotation reference")
    if problems:
        print("[build] VALIDATION FAILED:", file=sys.stderr)
        for p in problems:
            print("  - " + p, file=sys.stderr)
        return 1

    # javap evidence (optional; jar is already validated)
    javap = jdk / "bin" / "javap.exe"
    javap_out = ""
    if javap.exists():
        rc_j, javap_out = run_text([str(javap), "-p", "-cp", str(out_jar), ENTRY_CLASS], timeout=60)
        if rc_j != 0:
            problems.append("javap failed on entry class")
    rc_v, javac_version = run_text([str(javac), "-version"], timeout=30)

    info = {
        "mod_id": MOD_ID,
        "version": MOD_VERSION,
        "entry_class": ENTRY_CLASS,
        "jar": str(out_jar.resolve()),
        "jar_size": out_jar.stat().st_size,
        "jar_sha256": sha256_file(out_jar),
        "jar_entry_count": len(entries),
        "jar_entries": entries,
        "built_at": _dt.datetime.now().astimezone().isoformat(timespec="seconds"),
        "jdk": str(jdk),
        "javac_version": javac_version.strip(),
        "workspace": str(WORKSPACE),
        "libraries": str(libraries.resolve()),
        "classpath_entries": len(cp),
        "explicit_jars": [str(p) for p in cp[:6]],
        "classpath_notes": notes,
        "sources": {s.relative_to(HERE).as_posix(): sha256_file(s) for s in sources},
        "resources": {f.relative_to(src_res).as_posix(): sha256_file(f) for f in sorted(src_res.rglob("*")) if f.is_file()},
        "validation": {"ok": not problems, "problems": problems},
        "javap_entry": javap_out.strip().splitlines(),
    }
    info_path = build_dir / "build-info.json"
    info_path.write_text(json.dumps(info, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

    print(f"[build] OK  {out_jar}  ({out_jar.stat().st_size} bytes, sha256={info['jar_sha256'][:16]}...)")
    print(f"[build] entries={len(entries)}  mods.toml=OK  entry={ENTRY_CLASS}=OK  info={info_path}")
    if javap_out.strip():
        for line in javap_out.strip().splitlines():
            print("[javap] " + line)
    return 0


if __name__ == "__main__":
    sys.exit(main())
