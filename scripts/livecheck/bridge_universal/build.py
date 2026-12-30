#!/usr/bin/env python3
"""Build the universal (reflective) CS2 Box LiveBridge for all nine MC platforms.

Pure Python: parses the exported runtime classpaths (build/livecheck/cp-<module>.txt),
compiles the shared core with JDK 17 (--release 17, Gson only classpath), compiles
one tiny loader bootstrap per platform with that platform's JDK, zips the classes
plus loader metadata and validates every jar. No Gradle is invoked.

Outputs:
  build/livecheck/bridge_universal/<module>/csbox-livebridge-universal-0.1.0.jar
  build/livecheck/bridge_universal/manifest.json   (module/loader/bootstrap/jar + checks)
  build/livecheck/bridge_universal/selftest.json    (fake-MC reflection selftest result)

Usage:
  python scripts/livecheck/bridge_universal/build.py
  python scripts/livecheck/bridge_universal/build.py --module v1_21_1
  python scripts/livecheck/bridge_universal/build.py --no-javap --no-selftest
"""
from __future__ import annotations

import argparse
import datetime as _dt
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
WORKSPACE = HERE.parents[2]
MOD_ID = 'csbox_livebridge'
MOD_VERSION = '0.1.0'
JAR_NAME = f'csbox-livebridge-universal-{MOD_VERSION}.jar'
BUILD_ROOT = WORKSPACE / 'build' / 'livecheck' / 'bridge_universal'
CP_DIR = WORKSPACE / 'build' / 'livecheck'

MODULES = [
    {'module': 'v1_21_1', 'loader': 'neoforge', 'release': 21, 'jdk': '17_21', 'metadata': 'META-INF/neoforge.mods.toml', 'kind': 'neoforge', 'loader_version': '[4,)'},
    {'module': 'v26_1_2', 'loader': 'neoforge', 'release': 25, 'jdk': '17_25', 'metadata': 'META-INF/neoforge.mods.toml', 'kind': 'neoforge', 'loader_version': '[11,)'},
    {'module': 'v26_2', 'loader': 'neoforge', 'release': 25, 'jdk': '17_25', 'metadata': 'META-INF/neoforge.mods.toml', 'kind': 'neoforge', 'loader_version': '[11,)'},
    {'module': 'forge_26_1_2', 'loader': 'forge', 'release': 25, 'jdk': '17_25', 'metadata': 'META-INF/mods.toml', 'kind': 'forge26', 'loader_version': '[64,)'},
    {'module': 'forge_26_2', 'loader': 'forge', 'release': 25, 'jdk': '17_25', 'metadata': 'META-INF/mods.toml', 'kind': 'forge26', 'loader_version': '[65,)'},
    {'module': 'forge_1_20_1', 'loader': 'forge', 'release': 17, 'jdk': '17_17', 'metadata': 'META-INF/mods.toml', 'kind': 'forgeLegacy', 'loader_version': '[47,)'},
    {'module': 'forge_1_18_2', 'loader': 'forge', 'release': 17, 'jdk': '17_17', 'metadata': 'META-INF/mods.toml', 'kind': 'forgeLegacy', 'loader_version': '[40,)'},
    {'module': 'fabric_1_21_1', 'loader': 'fabric', 'release': 21, 'jdk': '17_21', 'metadata': 'fabric.mod.json', 'kind': 'fabric'},
    {'module': 'fabric_26_1_2', 'loader': 'fabric', 'release': 25, 'jdk': '17_25', 'metadata': 'fabric.mod.json', 'kind': 'fabric'},
]
CORE_CLASSES = [
    'com/csbox/livebridge/universal/core/BridgeCore.class',
    'com/csbox/livebridge/universal/core/BridgeHttp.class',
    'com/csbox/livebridge/universal/core/StateCollector.class',
    'com/csbox/livebridge/universal/core/ActionExecutor.class',
    'com/csbox/livebridge/universal/core/Reflect.class',
    'com/csbox/livebridge/universal/core/ItemSummary.class',
]

DEFAULT_JDKS = {
    '17': r'C:\Users\FrostStarInquire\.jdks\ms-17.0.14',
    '21': r'C:\Users\FrostStarInquire\.jdks\ms-21.0.9',
    '25': r'C:\Users\FrostStarInquire\.jdks\ms-25.0.4.1',
}


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open('rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def run_text(cmd, timeout=600, cwd=None):
    try:
        proc = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout, cwd=cwd)
    except subprocess.TimeoutExpired as e:
        out = e.stdout or b''
        return 124, (out.decode('utf-8', 'replace') if isinstance(out, (bytes, bytearray)) else str(out)) + '\n<TIMEOUT>'
    raw = proc.stdout or b''
    for enc in ('utf-8', 'gbk', 'mbcs'):
        try:
            return proc.returncode, raw.decode(enc)
        except (UnicodeDecodeError, LookupError):
            continue
    return proc.returncode, raw.decode('utf-8', 'replace')


def quote_arg(p) -> str:
    return '"' + str(p).replace('\\', '/') + '"'


def parse_args():
    p = argparse.ArgumentParser(description='Build the universal LiveBridge jars (javac only, no Gradle)')
    p.add_argument('--module', action='append', default=None, help='build only this module (repeatable)')
    p.add_argument('--jdk17', type=Path, default=None)
    p.add_argument('--jdk21', type=Path, default=None)
    p.add_argument('--jdk25', type=Path, default=None)
    p.add_argument('--no-javap', action='store_true', help='skip javap API existence checks')
    p.add_argument('--no-selftest', action='store_true', help='skip the fake-MC reflection selftest')
    return p.parse_args()


def _tool(jdk: Path, name: str) -> Path:
    """Resolve a JDK tool (javac/javap/java) on Windows or POSIX."""
    exe = 'exe' if os.name == 'nt' else ''
    cand = jdk / 'bin' / (name + ('.' + exe if exe else ''))
    if cand.is_file():
        return cand
    return jdk / 'bin' / name


def _mac_jdk(major: str) -> Path | None:
    if sys.platform != 'darwin':
        return None
    patterns = [
        str(Path.home() / '.gradle' / 'jdks' / f'*{major}*' / 'Contents' / 'Home'),
        str(Path.home() / '.gradle' / 'jdks' / f'*{major}*' / 'Home'),
        '/Library/Java/JavaVirtualMachines/*/Contents/Home',
    ]
    for pat in patterns:
        root = Path('/') if pat.startswith('/') else Path('.')
        try:
            for p in root.glob(pat.lstrip('/')):
                if not _tool(p, 'javac').is_file():
                    continue
                try:
                    r = subprocess.run([str(_tool(p, 'javac')), '-version'],
                                       capture_output=True, text=True, timeout=15)
                    m = re.search(r'javac\s+(\d+)', (r.stdout or '') + (r.stderr or ''))
                except Exception:
                    m = None
                if m and m.group(1) == major:
                    return p
        except OSError:
            pass
    return None


def resolve_jdks(args):
    out = {}
    env = {'17': 'CSBOX_JDK17', '21': 'CSBOX_JDK21', '25': 'CSBOX_JDK25'}
    argmap = {'17': args.jdk17, '21': args.jdk21, '25': args.jdk25}
    for v in ('17', '21', '25'):
        cand = argmap[v] or (Path(os.environ[env[v]]) if os.environ.get(env[v]) else None)
        if cand is None:
            cand = _mac_jdk(v) or Path(DEFAULT_JDKS[v])
        if not _tool(cand, 'javac').is_file():
            raise SystemExit(f'JDK {v} javac not found under {cand} (use --jdk{v} or {env[v]})')
        out[v] = cand
    return out


def parse_cp(module: str):
    p = CP_DIR / f'cp-{module}.txt'
    if not p.exists():
        raise SystemExit(f'missing exported classpath: {p}')
    lines = p.read_text(encoding='utf-8', errors='replace').splitlines()
    try:
        i = lines.index('LC_CP_BEGIN')
    except ValueError:
        raise SystemExit(f'{p}: LC_CP_BEGIN marker not found')
    j = None
    for k in range(i + 1, min(i + 5, len(lines))):
        if 'LC_CP_END' in lines[k]:
            break
        if lines[k].strip():
            j = k
            break
    if j is None:
        raise SystemExit(f'{p}: no classpath line after LC_CP_BEGIN')
    sep = ';' if ';' in lines[j] else os.pathsep
    entries = [e.strip() for e in lines[j].split(sep) if e.strip()]
    if not entries:
        raise SystemExit(f'{p}: empty classpath literal')
    return entries


def write_argfile(path: Path, lines: list[str]):
    path.write_text('\n'.join(lines) + '\n', encoding='utf-8')


def compile_java(javac: Path, argfile: Path, timeout=600):
    cmd = [str(javac), '-J-Duser.language=en', '-J-Duser.country=US', f'@{argfile}']
    return run_text(cmd, timeout=timeout)


# ---------------------------------------------------------------------------
# javap API existence checks (real runtime jars, not fakes)
# ---------------------------------------------------------------------------

COMMON_API_CHECKS = [
    ('net.minecraft.client.Minecraft', [r'getInstance\(', r'getWindow\(', r'isRunning\(', r'stop\(',
                                       r'gameDirectory;', r'player;', r'level;', r'gameMode;']),
    ('net.minecraft.util.thread.BlockableEventLoop', [r'submit\(java\.util\.function\.Supplier', r'execute\(java\.lang\.Runnable\)']),
    ('net.minecraft.client.gui.components.events.GuiEventListener', [r'mouseMoved\(double, double\)', r'mouseClicked\(', r'mouseReleased\(',
                                                                r'mouseScrolled\(', r'keyPressed\(', r'keyReleased\(']),
    ('net.minecraft.client.gui.screens.Screen', [r'getTitle\(\)', r'onClose\(\)']),
    ('net.minecraft.world.entity.player.Inventory', [r'getNonEquipmentItems\(|items;', r'getSelectedSlot\(|selected;']),
    ('net.minecraft.resources.ResourceKey', [r'location\(\)|identifier\(\)']),
    ('net.minecraft.client.multiplayer.ClientPacketListener', [r'sendChat\(java\.lang\.String\)|sendCommand\(java\.lang\.String\)|send\(net\.minecraft\.network\.protocol\.Packet']),
    ('net.minecraft.client.multiplayer.MultiPlayerGameMode', [r'useItem\(', r'useItemOn\(', r'getPlayerMode\(']),
    ('net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket', [r'ServerboundSetCarriedItemPacket\(int\)']),
    ('net.minecraft.world.phys.BlockHitResult', [r'BlockHitResult\(net\.minecraft\.world\.phys\.Vec3, net\.minecraft\.core\.Direction, net\.minecraft\.core\.BlockPos, boolean\)']),
    ('com.mojang.blaze3d.platform.Window', [r'getGuiScale\(\)', r'getGuiScaledWidth\(\)', r'getWidth\(\)', r'getScreenWidth\(\)', r'getX\(\)', r'getY\(\)']),
]
EVENT26_API_CHECKS = [
    ('net.minecraft.client.input.MouseButtonEvent', [r'MouseButtonEvent\(double, double, net\.minecraft\.client\.input\.MouseButtonInfo\)']),
    ('net.minecraft.client.input.MouseButtonInfo', [r'MouseButtonInfo\(int, int\)']),
    ('net.minecraft.client.input.KeyEvent', [r'KeyEvent\(int, int, int\)']),
]


def javap_text(jdk: Path, cp: str, cls: str, cache: dict):
    key = (str(jdk), cls)
    if key in cache:
        return cache[key]
    javap = _tool(jdk, 'javap')
    rc, out = run_text([str(javap), '-p', '-J-Duser.language=en', '-cp', cp, cls], timeout=180)
    cache[key] = (rc, out)
    return rc, out


def javap_api_checks(mod: dict, jdk: Path, cp_entries: list[str], cache: dict):
    cp = os.pathsep.join(cp_entries)
    results = []
    problems = []

    def check(cls, patterns, optional=False):
        rc, out = javap_text(jdk, cp, cls, cache)
        if rc != 0:
            results.append({'class': cls, 'status': 'skipped' if optional else 'missing', 'patterns': patterns})
            if not optional:
                problems.append(f'javap failed for {cls}: {out.strip()[:180]}')
            return None
        miss = [p for p in patterns if not re.search(p, out)]
        results.append({'class': cls, 'status': 'ok' if not miss else 'missing_members', 'missing': miss})
        if miss:
            problems.append(f'{cls}: missing member pattern(s) {miss}')
        return out

    for cls, patterns in COMMON_API_CHECKS:
        check(cls, patterns)

    name = mod['module']
    out = javap_text(jdk, cp, 'net.minecraft.client.Minecraft', cache)[1]
    twoseven = name in ('v26_2', 'forge_26_2')
    if twoseven:
        for p in [r'gui;', r'setScreenAndShow\(']:
            if not re.search(p, out):
                problems.append(f'26.2 Minecraft missing {p}')
        for p in [r' public .* screen;', r' setScreen\(net\.minecraft\.client\.gui\.screens\.Screen\)']:
            if re.search(p, out):
                problems.append(f'26.2 Minecraft unexpectedly still has {p}')
        results.append({'class': 'net.minecraft.client.Minecraft', 'status': 'ok', 'note': 'gui.screen() + setScreenAndShow path'})
    elif mod['release'] == 25 or name == 'v1_21_1' or name == 'fabric_1_21_1':
        for p in [r'screen;', r'setScreen\(net\.minecraft\.client\.gui\.screens\.Screen\)']:
            if not re.search(p, out):
                problems.append(f'Minecraft missing {p}')
    else:
        for p in [r'screen;', r'setScreen\(net\.minecraft\.client\.gui\.screens\.Screen\)']:
            if not re.search(p, out):
                problems.append(f'Minecraft missing {p}')

    new_events = mod['release'] == 25
    for cls, patterns in EVENT26_API_CHECKS:
        if new_events:
            check(cls, patterns)
        else:
            rc, _ = javap_text(jdk, cp, cls, cache)
            results.append({'class': cls, 'status': 'absent_as_expected' if rc != 0 else 'unexpected_presence'})
            if rc == 0:
                problems.append(f'{cls} unexpectedly present on old-event platform {name}')

    # GuiEventListener scroll arity: 4 args on 1.21.1+, 3 args on 1.18.2/1.20.1
    gel = javap_text(jdk, cp, 'net.minecraft.client.gui.components.events.GuiEventListener', cache)[1]
    if mod['release'] == 17:
        if not re.search(r'mouseScrolled\(double, double, double\)', gel):
            problems.append('old GuiEventListener missing 3-arg mouseScrolled')
        if re.search(r'mouseScrolled\(double, double, double, double\)', gel):
            problems.append('old GuiEventListener unexpectedly has 4-arg mouseScrolled')
    else:
        if not re.search(r'mouseScrolled\(double, double, double, double\)', gel):
            problems.append('GuiEventListener missing 4-arg mouseScrolled')

    # csgobox reflective targets (skipped when the module has no compiled csgobox output in its CP right now)
    csgo = [
        (f'com.reclizer.csgobox.{name}.item.ItemCsgoBox', [r'getBoxId\(']),
        (f'com.reclizer.csgobox.{name}.box.BoxRegistry', [r'getAll\(\)']),
        ('com.reclizer.csgobox.box.PriceTableRegistry', [r' get\(\)', r'quoteCaps\(\)']),
        ('com.reclizer.csgobox.box.text.TextBlocksRegistry', [r' get\(\)']),
    ]
    for cls, patterns in csgo:
        check(cls, patterns, optional=True)
    return results, problems


# ---------------------------------------------------------------------------
# jar validation
# ---------------------------------------------------------------------------


def validate_jar(mod: dict, jar: Path, bootstrap: str, metadata: str):
    problems = []
    with zipfile.ZipFile(jar) as z:
        names = z.namelist()
        nameset = set(names)
        bad = z.testzip()
        if bad is not None:
            problems.append(f'corrupt zip entry: {bad}')
        if len(names) != len(nameset):
            problems.append('duplicate zip entries')
        for req in ['META-INF/MANIFEST.MF'] + CORE_CLASSES + [metadata, bootstrap.replace('.', '/') + '.class']:
            if req not in nameset:
                problems.append(f'missing jar entry: {req}')
        if 'META-INF/MANIFEST.MF' in nameset:
            mf = z.read('META-INF/MANIFEST.MF').decode('utf-8', 'replace')
            for needle in ['Implementation-Version: ' + MOD_VERSION, 'LiveBridge-Module: ' + mod['module'], 'LiveBridge-Loader: ' + mod['loader']]:
                if needle not in mf:
                    problems.append(f'MANIFEST missing: {needle}')
        meta_text = ''
        if metadata in nameset:
            meta_text = z.read(metadata).decode('utf-8', 'replace')
            if MOD_ID not in meta_text:
                problems.append(f'{metadata} does not declare {MOD_ID}')
            if metadata.endswith('.json'):
                try:
                    j = json.loads(meta_text)
                    if j.get('id') != MOD_ID:
                        problems.append('fabric.mod.json id mismatch')
                    if bootstrap not in (j.get('entrypoints', {}).get('client') or []):
                        problems.append('fabric.mod.json client entrypoint does not list bootstrap class')
                    if j.get('environment') != 'client':
                        problems.append('fabric.mod.json environment is not client')
                except Exception as e:
                    problems.append(f'fabric.mod.json invalid: {e}')
            else:
                if 'modLoader="javafml"' not in meta_text:
                    problems.append(f'{metadata} missing modLoader=javafml')
                if 'loaderVersion=' not in meta_text:
                    problems.append(f'{metadata} missing loaderVersion')
                lv = mod.get('loader_version')
                if lv and f'loaderVersion="{lv}"' not in meta_text:
                    problems.append(f'{metadata} loaderVersion is not expected {lv} (javafml loader version, not the MC/NeoForge version)')
                if '[[mods]]' not in meta_text:
                    problems.append(f'{metadata} missing [[mods]]')
        bcls = bootstrap.replace('.', '/') + '.class'
        if bcls in nameset:
            b = z.read(bcls)
            if mod['kind'] == 'neoforge':
                for needle in [b'net/neoforged/fml/common/Mod', b'net/neoforged/bus/api/IEventBus', MOD_ID.encode()]:
                    if needle not in b:
                        problems.append(f'bootstrap class missing constant: {needle!r}')
            elif mod['kind'] in ('forge26', 'forgeLegacy'):
                for needle in [b'net/minecraftforge/fml/common/Mod', MOD_ID.encode()]:
                    if needle not in b:
                        problems.append(f'bootstrap class missing constant: {needle!r}')
                if mod['kind'] == 'forge26' and b'FMLJavaModLoadingContext' not in b:
                    problems.append('forge 26 bootstrap missing FMLJavaModLoadingContext constructor')
            elif mod['kind'] == 'fabric':
                # fabric.mod.json carries the mod id; the class only needs the client entrypoint marker.
                for needle in [b'net/fabricmc/api/ClientModInitializer']:
                    if needle not in b:
                        problems.append(f'bootstrap class missing constant: {needle!r}')
        core = z.read('com/csbox/livebridge/universal/core/BridgeCore.class') if 'com/csbox/livebridge/universal/core/BridgeCore.class' in nameset else b''
        if MOD_ID.encode() not in core:
            problems.append('BridgeCore.class does not reference the mod id')
        if mod['module'].encode() not in z.read(bcls if bcls in nameset else 'META-INF/MANIFEST.MF'):
            if mod['module'].encode() not in (meta_text.encode() if metadata in nameset else b''):
                problems.append(f'jar does not reference module id {mod["module"]}')
    return {'ok': not problems, 'problems': problems, 'entries': len(names)}


# ---------------------------------------------------------------------------
# build
# ---------------------------------------------------------------------------


def build_core(args, jdks, cp_v1_21_1):
    core_out = BUILD_ROOT / '_core' / 'classes'
    if core_out.exists():
        shutil.rmtree(core_out)
    core_out.mkdir(parents=True)
    gson = next((e for e in cp_v1_21_1 if 'gson' in e.lower()), None)
    if not gson:
        raise SystemExit('no gson jar found in cp-v1_21_1.txt')
    sources = sorted((HERE / 'src' / 'core').rglob('*.java'))
    argfile = BUILD_ROOT / '_core' / '_javac.args'
    lines = ['-d', quote_arg(core_out), '-encoding', 'UTF-8', '--release', '17', '-proc:none',
             '-Xlint:all,-processing,-serial,-classfile,-options,-path', '-cp', quote_arg(gson)]
    lines += [quote_arg(s) for s in sources]
    argfile.parent.mkdir(parents=True, exist_ok=True)
    write_argfile(argfile, lines)
    rc, out = compile_java(_tool(jdks['17'], 'javac'), argfile)
    (BUILD_ROOT / '_core' / 'javac.log').write_text(out, encoding='utf-8', errors='replace')
    if rc != 0:
        print(out)
        raise SystemExit('[build] core compile FAILED')
    return core_out, gson, sources, out


def main():
    args = parse_args()
    jdks = resolve_jdks(args)
    BUILD_ROOT.mkdir(parents=True, exist_ok=True)
    selected = [m for m in MODULES if not args.module or m['module'] in args.module]
    if not selected:
        raise SystemExit('no matching modules: ' + str(args.module))

    cp_cache = {m['module']: parse_cp(m['module']) for m in selected}
    cp_v1_21_1 = cp_cache.get('v1_21_1') or parse_cp('v1_21_1')
    core_out, gson, core_sources, core_log = build_core(args, jdks, cp_v1_21_1)
    print(f'[build] core compiled: {len(core_sources)} sources, gson-only classpath, JDK17 --release 17 -> {core_out}')

    mod_reports = []
    any_fail = False
    for mod in selected:
        name = mod['module']
        out_dir = BUILD_ROOT / name
        if out_dir.exists():
            # only remove our own generated sub-dirs/files; never touch sibling build/livecheck content
            for p in ['classes', '_javac.args', 'bootstrap-javac.log']:
                q = out_dir / p
                if q.is_dir():
                    shutil.rmtree(q)
                elif q.exists():
                    q.unlink()
        out_dir.mkdir(parents=True, exist_ok=True)
        classes = out_dir / 'classes'
        if classes.exists():
            shutil.rmtree(classes)
        shutil.copytree(core_out, classes)

        boot_src = HERE / 'src' / 'bootstrap' / name
        boot_files = sorted(boot_src.rglob('*.java'))
        if not boot_files:
            raise SystemExit(f'no bootstrap sources under {boot_src}')
        bootstrap = 'com.csbox.livebridge.universal.bootstrap.' + name + '.BridgeBootstrap'
        jdk = jdks[str(mod['release'])]
        javac = _tool(jdk, 'javac')
        cp = [str(classes)] + cp_cache[name]
        argfile = out_dir / '_javac.args'
        lines = ['-d', quote_arg(classes), '-encoding', 'UTF-8', '--release', str(mod['release']), '-proc:none',
                 '-Xlint:all,-processing,-serial,-classfile,-options,-path', '-cp', quote_arg(os.pathsep.join(cp))]
        lines += [quote_arg(s) for s in boot_files]
        write_argfile(argfile, lines)
        rc, out = compile_java(javac, argfile)
        (out_dir / 'bootstrap-javac.log').write_text(out, encoding='utf-8', errors='replace')
        if rc != 0:
            print(f'[build] {name}: bootstrap compile FAILED')
            print(out[-6000:])
            any_fail = True
            mod_reports.append({'module': name, 'ok': False, 'stage': 'compile', 'javac_output': out[-4000:]})
            continue

        res_src = HERE / 'src' / 'resources' / name
        if not res_src.is_dir():
            raise SystemExit(f'no resources for {name}: {res_src}')
        shutil.copytree(res_src, classes, dirs_exist_ok=True)
        metadata = mod['metadata']

        jar = out_dir / JAR_NAME
        if jar.exists():
            jar.unlink()
        manifest = (
            'Manifest-Version: 1.0\r\n'
            'Implementation-Title: CS2 Box LiveBridge (Universal)\r\n'
            f'Implementation-Version: {MOD_VERSION}\r\n'
            'Implementation-Vendor: CS2-Box livecheck\r\n'
            'Created-By: csbox-livebridge-universal build.py (javac)\r\n'
            f'LiveBridge-Module: {name}\r\n'
            f'LiveBridge-Loader: {mod["loader"]}\r\n'
            f'LiveBridge-Bootstrap: {bootstrap}\r\n'
            '\r\n'
        ).encode('utf-8')
        entries = []
        tmp = jar.with_suffix(jar.suffix + '.tmp')
        if tmp.exists():
            tmp.unlink()
        with zipfile.ZipFile(tmp, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=9) as z:
            z.writestr('META-INF/MANIFEST.MF', manifest)
            entries.append('META-INF/MANIFEST.MF')
            for f in sorted(classes.rglob('*')):
                if not f.is_file():
                    continue
                arc = f.relative_to(classes).as_posix()
                if arc == 'META-INF/MANIFEST.MF':
                    continue
                z.write(f, arc)
                entries.append(arc)
        os.replace(tmp, jar)

        val = validate_jar(mod, jar, bootstrap, metadata)
        if not val['ok']:
            any_fail = True

        api = {'checks': [], 'problems': []}
        if not args.no_javap:
            cache = {}
            checks, probs = javap_api_checks(mod, jdk, cp_cache[name], cache)
            api = {'checks': checks, 'problems': probs}
            if probs:
                any_fail = True

        # javap evidence on the bootstrap class
        boot_javap = ''
        rcj, boot_javap = run_text([str(_tool(jdk, 'javap')), '-p', '-cp', str(jar), bootstrap], timeout=90)
        report = {
            'module': name,
            'loader': mod['loader'],
            'bootstrap': bootstrap,
            'metadata': metadata,
            'java_release': mod['release'],
            'jdk': str(jdk),
            'jar': str(jar),
            'jar_rel': jar.relative_to(WORKSPACE).as_posix(),
            'jar_size': jar.stat().st_size,
            'jar_sha256': sha256_file(jar),
            'jar_entries': entries,
            'validation': val,
            'javap_bootstrap': boot_javap.strip().splitlines(),
            'javap_api_checks': api['checks'],
            'javap_api_problems': api['problems'],
            'bootstrap_javac_output': out.strip()[-2000:],
        }
        mod_reports.append(report)
        status = 'OK' if (val['ok'] and not api['problems']) else 'PROBLEMS'
        print(f'[build] {status:9s} {name:14s} {mod["loader"]:8s} release={mod["release"]:2d} jar={jar.stat().st_size} bytes entries={len(entries)} api_checks={len(api["checks"])} problems={len(val["problems"]) + len(api["problems"])}')

    # selftest
    selftest_report = None
    if not args.no_selftest:
        st_py = HERE / 'selftest' / 'run_selftest.py'
        if st_py.exists():
            rc, out = run_text([sys.executable, str(st_py), '--jdk17', str(jdks['17'])], timeout=300)
            print(out.rstrip())
            st_path = BUILD_ROOT / 'selftest.json'
            if st_path.exists():
                try:
                    selftest_report = json.loads(st_path.read_text(encoding='utf-8'))
                except Exception:
                    selftest_report = {'ok': False, 'error': 'unreadable selftest.json'}
            if rc != 0 or not (selftest_report or {}).get('ok'):
                any_fail = True

    # manifest (always written; merge with previous if --module subset)
    manifest_path = BUILD_ROOT / 'manifest.json'
    previous = {}
    if args.module and manifest_path.exists():
        try:
            previous = json.loads(manifest_path.read_text(encoding='utf-8'))
        except Exception:
            previous = {}
    prev_by_module = {m['module']: m for m in previous.get('modules', []) if isinstance(m, dict)}
    for r in mod_reports:
        prev_by_module[r['module']] = r
    ordered = [prev_by_module[m['module']] for m in MODULES if m['module'] in prev_by_module]
    manifest = {
        'generated_at': _dt.datetime.now().astimezone().isoformat(timespec='seconds'),
        'mod_id': MOD_ID,
        'mod_version': MOD_VERSION,
        'bridge': 'CS2 Box LiveBridge — universal reflective build (shared core + per-loader bootstrap)',
        'build_root': str(BUILD_ROOT),
        'jar_name': JAR_NAME,
        'jdk': {k: str(v) for k, v in jdks.items()},
        'core': {
            'compiled_with': 'JDK17 --release 17, Gson-only classpath (no MC/loader references)',
            'gson_jar': gson,
            'sources': {s.relative_to(HERE).as_posix(): sha256_file(s) for s in core_sources},
        },
        'modules': ordered,
        'selftest': selftest_report,
    }
    manifest_path.write_text(json.dumps(manifest, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
    print(f'[build] manifest: {manifest_path}')
    if any_fail:
        print('[build] FAILED: see problems above / manifest.json', file=sys.stderr)
        return 1
    print(f'[build] ALL {len(ordered)} module jars built and validated.')
    return 0


if __name__ == '__main__':
    sys.exit(main())