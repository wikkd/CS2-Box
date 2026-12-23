#!/usr/bin/env python3
"""Bootstrap the CS2-Box livecheck dedicated NeoForge 1.21.1 server.

Target: ``D:\\minceraft\\server`` (outside the repo, same machine as the real client
``D:\\minceraft\\.minecraft\\versions\\1.21.1-NeoForge``).  The installer needs network
to maven.neoforged.net, which is unreachable here (bmclapi2 works for the installer
jar and artifacts, but the installer\'s ``--mirror`` flag does not rewrite library
download URLs for 21.1.268).  So this script pre-seeds everything the installer
would download:

  * libraries from the real client\'s ``.minecraft/libraries`` (only the profile\'s 70
    artifacts; missing ones fall back to https://bmclapi2.bangbang93.com/maven/);
  * the vanilla 1.21.1 ``server.jar`` (local Gradle cache, else bmclapi), sha1 checked;
  * then runs ``neoforge-21.1.268-installer.jar --installServer <dir>``.

It is idempotent: if the NeoForge server jar + args files already exist the expensive
installer step is skipped.  Afterwards it always writes server.properties / eula.txt /
user_jvm_args.txt and stages exactly csgobox + cloth-config (+ optional --extra-mod)
into server/mods (no TLM or other optional mods by default).

Examples::

    python scripts/livecheck/setup_server.py                 # install/reuse, default 2.1.0 jar
    python scripts/livecheck/setup_server.py --port 25575
    python scripts/livecheck/setup_server.py --csgobox-jar v1_21_1/build/libs/csgobox-1.21.1-2.1.1.jar
    python scripts/livecheck/setup_server.py --with-fixtures # also copy fixtures/*.json to config/csbox
    python scripts/livecheck/setup_server.py --check-only
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import time
import urllib.request
import zipfile
from pathlib import Path
from typing import Any, Sequence

_HERE = Path(__file__).resolve().parent
if str(_HERE) not in sys.path:
    sys.path.insert(0, str(_HERE))

import server_session as ss
from server_session import (
    CLIENT_LIBRARIES_DIR, CLIENT_MODS_DIR, CLIENT_ROOT, DEFAULT_SERVER_DIR,
    FIXTURES_DIR, ROOT, SERVER_STATE_DIR, DedicatedServer, find_java,
    read_properties, read_text_tolerant,
)

NEOFORGE_VERSION = '21.1.268'
MC_VERSION = '1.21.1'
INSTALLER_URL = ('https://bmclapi2.bangbang93.com/maven/net/neoforged/neoforge/'
                 f'{NEOFORGE_VERSION}/neoforge-{NEOFORGE_VERSION}-installer.jar')
BMCLAPI_MAVEN = 'https://bmclapi2.bangbang93.com/maven/'
VANILLA_SERVER_URL = f'https://bmclapi2.bangbang93.com/version/{MC_VERSION}/server'
VANILLA_SERVER_SHA1 = '59353fb40c36d304f2035d51e7d6e6baa98dc05c'
LOCAL_SERVER_JAR = ROOT / 'v1_21_1' / '.gradle' / 'caches' / 'minecraft' / 'versions' / '1.21.1' / 'server.jar'
SERVER_JAR_REL = Path('libraries/net/minecraft/server') / MC_VERSION / f'server-{MC_VERSION}.jar'
NEOFORGE_DIR_REL = Path('libraries/net/neoforged/neoforge') / NEOFORGE_VERSION

# Values required by the task, plus a few harmless livecheck-friendly extras.
REQUIRED_PROPERTIES: dict[str, str] = {
    'online-mode': 'false',
    'server-port': '25565',
    'enable-rcon': 'false',
    'level-name': 'world',
    'max-players': '8',
    'difficulty': 'normal',
    'spawn-protection': '0',
    'allow-nether': 'false',
    'view-distance': '6',
    'simulation-distance': '6',
    'enable-command-block': 'true',
    'motd': 'CS2-Box LiveCheck Dedicated Server',
    'enforce-secure-profile': 'false',
    'allow-flight': 'true',
    'white-list': 'false',
    'enable-status': 'true',
}

CLOTH_DEFAULT = 'cloth-config-15.0.166-neoforge.jar'
CSGOBOX_DEFAULT = 'csgobox-1.21.1-2.1.0.jar'


def sha1_of(path: str | os.PathLike) -> str:
    h = hashlib.sha1()
    with open(path, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def download(url: str, dest: str | os.PathLike, *, timeout: float = 120.0) -> Path:
    dest = Path(dest)
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_name(dest.name + '.part')
    req = urllib.request.Request(url, headers={'User-Agent': 'CS2-Box-livecheck-setup/1.0'})
    print(f'  downloading {url}')
    with urllib.request.urlopen(req, timeout=timeout) as r, open(tmp, 'wb') as f:
        shutil.copyfileobj(r, f, length=1 << 20)
    os.replace(tmp, dest)
    return dest


def maven_relpath(name: str) -> str:
    """net.neoforged:bus:8.0.5 -> net/neoforged/bus/8.0.5/bus-8.0.5.jar"""
    ext = 'zip' if name.endswith('@zip') else 'jar'
    if name.endswith('@zip'):
        name = name[:-4]
    parts = name.split(':')
    group, art, ver = parts[0], parts[1], parts[2]
    classifier = parts[3] if len(parts) > 3 else None
    fn = f'{art}-{ver}' + (f'-{classifier}' if classifier else '') + '.' + ext
    return Path(*group.split('.'), art, ver, fn).as_posix()


def installer_profile(installer: str | os.PathLike) -> dict[str, Any]:
    with zipfile.ZipFile(installer) as z:
        return json.loads(z.read('install_profile.json').decode('utf-8-sig'))


def _installer_matches(path: Path) -> bool:
    try:
        with zipfile.ZipFile(path) as z:
            data = json.loads(z.read('install_profile.json').decode('utf-8-sig'))
            return str(data.get('version', '')).endswith(NEOFORGE_VERSION)
    except Exception:
        return False


def ensure_installer(path: str | os.PathLike | None = None) -> Path:
    """Locate a matching installer jar (temp cache, explicit path) or download it."""
    if path:
        p = Path(path).expanduser()
        if not p.is_file():
            raise FileNotFoundError(f'installer not found: {p}')
        if not _installer_matches(p):
            raise ValueError(f'installer is not NeoForge {NEOFORGE_VERSION}: {p}')
        return p
    env = os.environ.get('CSBOX_NEOFORGE_INSTALLER')
    candidates: list[Path] = []
    if env:
        candidates.append(Path(env).expanduser())
    candidates.append(SERVER_STATE_DIR / f'neoforge-{NEOFORGE_VERSION}-installer.jar')
    tmp = os.environ.get('TEMP') or os.environ.get('TMP')
    if tmp:
        candidates.append(Path(tmp) / 'neoforge-installer-afec00.jar')
        candidates.extend(sorted(Path(tmp).glob('neoforge-installer-*.jar')))
    for c in candidates:
        if c.is_file() and _installer_matches(c):
            return c
    dest = SERVER_STATE_DIR / f'neoforge-{NEOFORGE_VERSION}-installer.jar'
    download(INSTALLER_URL, dest)
    if not _installer_matches(dest):
        raise RuntimeError(f'downloaded installer is not NeoForge {NEOFORGE_VERSION}: {dest}')
    return dest


def server_is_installed(server_dir: str | os.PathLike) -> bool:
    d = Path(server_dir)
    args = d / NEOFORGE_DIR_REL / ('win_args.txt' if os.name == 'nt' else 'unix_args.txt')
    return (args.is_file()
            and (d / NEOFORGE_DIR_REL / f'neoforge-{NEOFORGE_VERSION}-server.jar').is_file()
            and (d / 'run.bat').is_file())


def seed_libraries(server_dir: Path, profile: dict[str, Any], client_libs: Path,
                   *, quiet: bool = False) -> int:
    """Copy the profile libraries from the client cache; download any still missing."""
    dst_root = server_dir / 'libraries'
    copied = present = downloaded = 0
    missing: list[tuple[str, str]] = []
    for entry in profile.get('libraries', []):
        rel = maven_relpath(entry['name'])
        dst = dst_root / rel
        if dst.is_file() and dst.stat().st_size > 0:
            present += 1
            continue
        src = client_libs / rel
        if src.is_file() and src.stat().st_size > 0:
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)
            copied += 1
        else:
            missing.append((str(entry['name']), rel))
    for name, rel in missing:
        download(BMCLAPI_MAVEN + rel, dst_root / rel)
        downloaded += 1
    if not quiet:
        print(f'  libraries: {present} already present, {copied} copied from client, '
              f'{downloaded} downloaded from bmclapi')
    return copied + downloaded


def ensure_server_jar(server_dir: Path, server_jar: str | os.PathLike | None = None) -> Path:
    """Make sure libraries/net/minecraft/server/1.21.1/server-1.21.1.jar is the right one."""
    dst = server_dir / SERVER_JAR_REL
    if dst.is_file() and dst.stat().st_size > 0 and sha1_of(dst) == VANILLA_SERVER_SHA1:
        print('  server.jar: already present (sha1 OK)')
        return dst
    cands: list[Path] = []
    if server_jar:
        cands.append(Path(server_jar).expanduser())
    cands.append(LOCAL_SERVER_JAR)
    for c in cands:
        if c.is_file() and c.stat().st_size > 0 and sha1_of(c) == VANILLA_SERVER_SHA1:
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(c, dst)
            print(f'  server.jar: copied from {c} (sha1 OK)')
            return dst
    download(VANILLA_SERVER_URL, dst)
    got = sha1_of(dst)
    if got != VANILLA_SERVER_SHA1:
        dst.unlink(missing_ok=True)
        raise RuntimeError(f'vanilla server.jar sha1 mismatch: got {got}, expected {VANILLA_SERVER_SHA1}')
    print('  server.jar: downloaded via bmclapi (sha1 OK)')
    return dst


def run_installer(server_dir: Path, installer: Path, *, timeout: float = 1800.0) -> int:
    log_dir = SERVER_STATE_DIR
    log_dir.mkdir(parents=True, exist_ok=True)
    log_path = log_dir / f'install-neoforge-{NEOFORGE_VERSION}.log'
    cmd = [str(find_java()), '-jar', str(installer), '--installServer', str(server_dir)]
    print('  running: ' + subprocess.list2cmdline(cmd))
    print(f'  installer log -> {log_path}')
    with open(log_path, 'wb') as f:
        f.write(('$ ' + subprocess.list2cmdline(cmd) + '\n\n').encode('utf-8'))
        f.flush()
        try:
            proc = subprocess.run(cmd, cwd=str(server_dir), stdout=f, stderr=subprocess.STDOUT,
                                  timeout=timeout)
            rc = proc.returncode
        except subprocess.TimeoutExpired:
            raise RuntimeError(f'installer timed out after {timeout:.0f}s; see {log_path}') from None
    tail = read_text_tolerant(log_path).splitlines()[-25:]
    if rc != 0 or 'The server installed successfully' not in read_text_tolerant(log_path):
        raise RuntimeError('NeoForge installer failed (rc={}); log tail:\n{}'.format(rc, '\n'.join(tail)))
    print('  installer finished successfully')
    return rc


def install_server(server_dir: Path, *, installer: str | os.PathLike | None = None,
                   client_root: Path = CLIENT_ROOT, server_jar: str | os.PathLike | None = None,
                   force: bool = False) -> None:
    """Install NeoForge 21.1.268 into server_dir if needed (idempotent)."""
    if server_is_installed(server_dir) and not force:
        print(f'NeoForge {NEOFORGE_VERSION} server already installed in {server_dir} (skipping installer)')
        return
    server_dir.mkdir(parents=True, exist_ok=True)
    installer_path = ensure_installer(installer)
    profile = installer_profile(installer_path)
    client_libs = client_root / '.minecraft' / 'libraries'
    if not client_libs.is_dir():
        raise FileNotFoundError(f'client libraries directory missing: {client_libs}')
    print(f'pre-seeding libraries for NeoForge {NEOFORGE_VERSION} installer...')
    seed_libraries(server_dir, profile, client_libs)
    ensure_server_jar(server_dir, server_jar)
    run_installer(server_dir, installer_path)
    if not server_is_installed(server_dir):
        raise RuntimeError(f'installer returned 0 but server does not look installed: {server_dir}')


def write_server_properties(server_dir: Path, *, port: int = 25565) -> Path:
    """Merge the required livecheck settings into server.properties (keeps other keys)."""
    path = server_dir / 'server.properties'
    existing = read_text_tolerant(path).splitlines() if path.is_file() else []
    updates = dict(REQUIRED_PROPERTIES)
    updates['server-port'] = str(int(port))
    out: list[str] = []
    seen: set[str] = set()
    for line in existing:
        s = line.strip()
        if s and not s.startswith('#') and not s.startswith('!') and '=' in s:
            key = s.split('=', 1)[0].strip()
            if key in updates:
                out.append(f'{key}={updates[key]}')
                seen.add(key)
                continue
        out.append(line)
    remaining = [k for k in updates if k not in seen]
    if remaining:
        if out and out[-1].strip():
            out.append('')
        out.append('# --- CS2-Box livecheck required settings (setup_server.py) ---')
        for k in remaining:
            out.append(f'{k}={updates[k]}')
    path.write_text('\n'.join(out).rstrip('\n') + '\n', encoding='utf-8')
    return path


def write_eula(server_dir: Path) -> Path:
    path = server_dir / 'eula.txt'
    text = (
        '#By changing the setting below to TRUE you are indicating your agreement to our EULA '
        '(https://aka.ms/MinecraftEULA).\n'
        'eula=true\n'
    )
    path.write_text(text, encoding='utf-8')
    return path


def write_user_jvm_args(server_dir: Path, *, memory: str = '2G') -> Path:
    """Write a modest JVM args file (backup previous content once when it differs)."""
    if not re.fullmatch(r'\d+[kKmMgG]', memory):
        raise ValueError(f'memory must look like 2G / 2048M, got {memory!r}')
    path = server_dir / 'user_jvm_args.txt'
    lines = [
        '# CS2-Box livecheck server JVM args (written by scripts/livecheck/setup_server.py)',
        '-Xms512M',
        f'-Xmx{memory}',
        '-Dfile.encoding=UTF-8',
        '-Dstdout.encoding=UTF-8',
        '-Dstderr.encoding=UTF-8',
        '-Djava.awt.headless=true',
    ]
    text = '\n'.join(lines) + '\n'
    if path.is_file():
        old = path.read_text(encoding='utf-8', errors='replace')
        if old == text:
            return path
        bdir = SERVER_STATE_DIR / 'backups'
        bdir.mkdir(parents=True, exist_ok=True)
        shutil.copy2(path, bdir / f'user_jvm_args-{time.strftime("%Y%m%d-%H%M%S")}.bak')
    path.write_text(text, encoding='utf-8')
    return path


def _pick_jar(explicit: str | os.PathLike | None, default_name: str, pattern: str,
              mods_dir: Path, what: str) -> Path:
    if explicit:
        p = Path(explicit).expanduser().resolve()
        if not p.is_file():
            raise FileNotFoundError(f'{what} jar not found: {p}')
        return p
    p = mods_dir / default_name
    if p.is_file():
        return p
    cands = sorted(mods_dir.glob(pattern), key=lambda x: x.stat().st_mtime, reverse=True)
    if cands:
        return cands[0]
    raise FileNotFoundError(f'{what} jar not found: expected {p} or {pattern} in {mods_dir}')


def resolve_mod_jars(*, csgobox_jar: str | os.PathLike | None = None,
                     cloth_config_jar: str | os.PathLike | None = None,
                     extra_mods: Sequence[str | os.PathLike] = (),
                     client_mods: Path = CLIENT_MODS_DIR) -> list[Path]:
    """csgobox (client-installed 2.1.0 by default) + cloth-config + extra mods."""
    csbox = _pick_jar(csgobox_jar, CSGOBOX_DEFAULT, 'csgobox-1.21.1-*.jar', client_mods, 'csgobox')
    cloth = _pick_jar(cloth_config_jar, CLOTH_DEFAULT, 'cloth-config-*.jar', client_mods, 'cloth-config')
    jars = [csbox, cloth] + [Path(p).expanduser().resolve() for p in extra_mods]
    for j in jars:
        if not j.is_file():
            raise FileNotFoundError(f'mod jar not found: {j}')
    return jars


def install_mods(server_dir: Path, jars: Sequence[Path], *, backup: bool = True) -> list[str]:
    """Stage exactly ``jars`` in server/mods (via DedicatedServer.install_mods)."""
    srv = DedicatedServer(server_dir)
    names = srv.install_mods(jars, backup=backup)
    print('  mods: ' + ', '.join(names))
    if srv.last_mods_backup is not None:
        print(f'  previous mods backup -> {srv.last_mods_backup}')
    return names


def copy_fixtures(server_dir: Path) -> list[str]:
    """Copy scripts/livecheck/fixtures/*.json into server config/csbox."""
    dst = Path(server_dir) / 'config' / 'csbox'
    dst.mkdir(parents=True, exist_ok=True)
    names: list[str] = []
    for fp in sorted(FIXTURES_DIR.glob('*.json')):
        shutil.copy2(fp, dst / fp.name)
        names.append(fp.name)
    return names


def verify(server_dir: Path) -> dict[str, Any]:
    """Return a machine-readable state snapshot for --check-only / final summary."""
    props = read_properties(server_dir / 'server.properties')
    eula = read_text_tolerant(server_dir / 'eula.txt')
    out: dict[str, Any] = {
        'server_dir': str(server_dir),
        'neoForge_installed': server_is_installed(server_dir),
        'neoforge_server_jar': str(server_dir / NEOFORGE_DIR_REL / f'neoforge-{NEOFORGE_VERSION}-server.jar'),
        'server_jar': str(server_dir / SERVER_JAR_REL),
        'server_properties_exists': (server_dir / 'server.properties').is_file(),
        'eula': 'eula=true' in eula.replace(' ', '').lower(),
        'properties': {k: props.get(k) for k in REQUIRED_PROPERTIES},
        'mods': DedicatedServer(server_dir).list_mods(),
        'configs': DedicatedServer(server_dir).list_configs(),
        'world_exists': (server_dir / 'world').is_dir(),
    }
    missing = [k for k, v in REQUIRED_PROPERTIES.items() if props.get(k) != (str(25565) if k == 'server-port' else v)]
    out['missing_or_mismatched_properties'] = missing
    return out


def main(argv: Sequence[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description='Bootstrap the CS2-Box livecheck NeoForge 1.21.1 server')
    ap.add_argument('--server-dir', default=str(DEFAULT_SERVER_DIR))
    ap.add_argument('--client-root', default=str(CLIENT_ROOT),
                    help='Minecraft root containing .minecraft (default D:\\minceraft)')
    ap.add_argument('--installer', default=None, help='neoforge-21.1.268-installer.jar path (auto: temp cache/bmclapi)')
    ap.add_argument('--server-jar', default=None, help='local vanilla 1.21.1 server.jar (sha1 verified)')
    ap.add_argument('--port', type=int, default=25565)
    ap.add_argument('--memory', default='2G', help='-Xmx value written to user_jvm_args.txt (default 2G)')
    ap.add_argument('--csgobox-jar', default=None,
                    help='override csgobox jar (default: client-installed csgobox-1.21.1-2.1.0.jar; '
                         'e.g. v1_21_1/build/libs/csgobox-1.21.1-2.1.1.jar)')
    ap.add_argument('--cloth-config-jar', default=None)
    ap.add_argument('--extra-mod', action='append', default=[], help='extra jar to add to server/mods (repeatable)')
    ap.add_argument('--with-fixtures', action='store_true', help='copy scripts/livecheck/fixtures/*.json to config/csbox')
    ap.add_argument('--force-install', action='store_true', help='rerun the NeoForge installer even if installed')
    ap.add_argument('--check-only', action='store_true', help='print state JSON and exit (no writes)')
    args = ap.parse_args(argv)

    server_dir = Path(args.server_dir).expanduser().resolve()
    client_root = Path(args.client_root).expanduser().resolve()
    if args.check_only:
        print(json.dumps(verify(server_dir), ensure_ascii=False, indent=2))
        return 0

    print(f'server dir: {server_dir}')
    install_server(server_dir, installer=args.installer, client_root=client_root,
                   server_jar=args.server_jar, force=args.force_install)

    write_server_properties(server_dir, port=args.port)
    write_eula(server_dir)
    write_user_jvm_args(server_dir, memory=args.memory)
    print(f'  server.properties / eula.txt / user_jvm_args.txt written (port {args.port}, Xmx {args.memory})')

    client_mods = client_root / '.minecraft' / 'versions' / '1.21.1-NeoForge' / 'mods'
    jars = resolve_mod_jars(csgobox_jar=args.csgobox_jar, cloth_config_jar=args.cloth_config_jar,
                            extra_mods=args.extra_mod, client_mods=client_mods)
    install_mods(server_dir, jars)

    if args.with_fixtures:
        names = copy_fixtures(server_dir)
        print('  fixtures copied -> config/csbox: ' + ', '.join(names))

    state = verify(server_dir)
    print('--- state ---')
    print(json.dumps(state, ensure_ascii=False, indent=2))
    if not state['neoForge_installed'] or not state['eula'] or state['missing_or_mismatched_properties']:
        print('setup incomplete: see state above', file=sys.stderr)
        return 1
    print('server ready; smoke test: python scripts/livecheck/server_session.py --smoke')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
