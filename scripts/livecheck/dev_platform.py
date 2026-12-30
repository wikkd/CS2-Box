#!/usr/bin/env python3
"""CS2-Box LiveCheck -- dev-platform orchestrator for all 9 Minecraft platforms.

Hybrid launcher (launch_mode='auto' by default):
  * DIRECT java.exe launch from the runconf exported by
    build/livecheck/print_run.gradle (printLivecheckRun) -- used for the three NeoForge
    platforms (v1_21_1, v26_1_2, v26_2) and fabric_26_1_2 (runconf complete enough:
    executable falls back to the platform JDK, cwd is the platform run dir, jvmArgs
    include Loom's @argfile + -Dfabric.dli.*).
  * GRADLE FALLBACK (cmd /c gradlew.bat :module:runClient|runServer
    -Pactive_versions=<active> --max-workers=2 --no-daemon --console=plain
    [--args="..."] [-PgameDir=<dir>]) -- used when the runconf is missing/incomplete:
    the four Forge modules (ForgeGradle SlimeLauncherExec builds args lazily in exec())
    and fabric_1_21_1 (Loom 1.17.21 builds DLI args lazily).  launch_mode='direct'
    forces runconf-only; launch_mode='gradle' forces the fallback.

Rationale for direct mode: v26_1_2/v26_2 Gradle runClient/runServer re-trigger NeoForm
pipelines when the NeoForm patched output is not cached; direct launch uses the
already-patched neoforge-*.jar + build/classes + build/resources (MOD_CLASSES), so it
works even when neoFormPatch fails.  Forge Gradle run tasks do not use NeoForm; the
fallback is only used for platforms whose runconf lacks launch args.

Runconf format (per module):
    LC_RUN_JSON_BEGIN
    {"runClient": {"mainClass": ..., "executable": ..., "workingDir": ..., "jvmArgs": [...],
                   "args": [...], "systemProperties": {...}, "env": {"MOD_CLASSES": ...},
                   "classpath": "..."},
     "runServer": {...}}
    LC_RUN_JSON_END

Runconf lookup order (per platform):
    build/livecheck/runconf/<platform>.json       (normalized cache)
    build/livecheck/runconf/<platform>.txt
    build/livecheck/runconf-<platform>.json
    build/livecheck/runconf-<platform>.txt        (raw printLivecheckRun stdout)
Use import_runconf() / CLI --import-runconf FILE to normalize raw logs to JSON.

Responsibilities
----------------
* PLATFORMS metadata: module, active version, JDK, run directories, ports, capabilities.
* backup() / restore(): idempotent snapshots of mods/, config/csbox/, server.properties
  and eula.txt under build/livecheck/dev-backups/<platform>/ (optional world snapshot).
* install_mods(), list_original_mods(), install_mods_split(): stage mod jars.
* install_config(), write_config(): stage livecheck fixtures (boot / sync decoys).
* configure_server(): patch server.properties (keep unknown keys) for RCON + offline mode.
* start_server()/stop_server()/rcon(): launch runServer (direct or Gradle fallback),
  wait for Done + RCON auth, send commands, graceful RCON stop with a taskkill
  process-tree fallback.
* start_client()/stop_client(): launch runClient (direct or Gradle fallback) with
  quick-play args, wait for the login marker (client log, server log when this
  instance owns the server, bridge /health + /state; auto-dismisses NeoForge
  LoadingErrorScreen via bridge click), stop via bridge POST /action or taskkill.
* cleanup()/kill_all_mc(): only ever terminate process trees spawned by this module
  (never taskkill /IM java.exe).
* probe_build_safe(): detect foreign Gradle JVMs, fresh Gradle daemon logs and batch
  source edits.  For the Gradle fallback backend start_* runs it by default
  (check_concurrency=None -> True for Gradle, False for direct launch); pass
  check_concurrency=True/False explicitly or call probe_build_safe() yourself before
  compiling/dumping.
* Ports: test defaults are server=25566, RCON=25577 (password csboxdev),
  bridge=41522 (also exported to the client as CSBOX_LIVEBRIDGE_PORT); override via
  constructor args / start_client(game_dir=...).  This keeps clear of the 25565 /
  41521 ports used by the 1.21.1 production LiveCheck suite.

Quick start
-----------
    from dev_platform import DevPlatform, probe_build_safe

    # runconf must exist (lead dumps it; import_runconf() can cache raw logs)
    p = DevPlatform('v26_1_2', run_id='livecheck-20261223')
    p.backup()
    p.install_mods(['v26_1_2/build/libs/csgobox-26.1.2-2.1.1.jar', ...])
    p.install_config('fixtures', mode='boot', client=True, server=True)
    p.configure_server()
    ready = p.start_server(timeout=300)
    print(p.rcon('csbox info'))
    p.stop_server()
    p.restore()

Inspect paths / metadata / runconf without launching Java:

    python scripts/livecheck/dev_platform.py --platform v26_1_2
    python scripts/livecheck/dev_platform.py            # all 9 platforms
    python scripts/livecheck/dev_platform.py --platform v26_1_2 --import-runconf build/livecheck/runconf-v26_1_2.txt

Smoke tests (launch the real server/client; Gradle fallback platforms invoke Gradle):

    python scripts/livecheck/dev_platform.py --platform v26_1_2 --smoke-server
    python scripts/livecheck/dev_platform.py --platform v26_1_2 --smoke-client --quick-play singleplayer
    python scripts/livecheck/dev_platform.py --platform forge_1_20_1 --smoke-server --bridge-port 41523

Notes / conventions
-------------------
* Windows is the supported launcher platform (java.exe command lines are built from
  the runconf; >30000-char command lines fall back to a Java @argfile).  All relative
  paths are resolved against the repository root unless stated otherwise.
* The runconf's executable (per-platform JDK 17/21/25) is used directly; when a
  dump has executable=null (Forge/Fabric tasks) the platform JDK from PLATFORMS is
  used.  Constructor java_exe=... overrides it for debugging.  env from runconf
  (MOD_CLASSES etc.) is merged over the inherited environment.  --enable-preview is
  injected for v26_1_2 and v26_2 only (NeoForge 26.x preview classes);
  fabric_26_1_2 deliberately does not get it.
* Constructor overrides client_dir / server_dir (or start_client(game_dir=...)) change
  the direct process working directory (and any --gameDir argument already present in
  the runconf args), so isolated run dirs work without -PgameDir.  For the Gradle
  fallback they are passed as -PgameDir only where the module/task implements it
  (client: forge_1_20_1, forge_1_18_2, forge_26_1_2, forge_26_2; server: forge_1_20_1),
  otherwise a non-default dir raises NotSupportedError.  backup()/install_mods()/
  install_config()/configure_server() all use the overridden game directories.
* Only one platform may be active at a time, at most one server and one client
  process (the server + paired client is the intentional overlap).  Starting a second
  server/client or another platform's process is refused.
* The first mutating call lazily calls backup() if no manifest exists, so the
  original run directory state is preserved even if the caller forgets backup().
  Call backup() explicitly when you want the snapshot before any other operation.
* fabric_1_21_1 has supports_server=False: upstream fabric-resource-loader's
  LanguageMixin crashes dedicated servers ("Scanned 0 target(s)").  Only runClient
  (or GameTest) is available there.
* EULA: configure_server() ensures eula.txt contains eula=true (backed up/restored
  together with server.properties) so automated dev servers can start.
"""
from __future__ import annotations

import argparse
import collections.abc
import hashlib
import json
import logging
import os
import re
import shutil
import signal
import socket
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path
from typing import Any, Iterable, Mapping, Optional, Sequence

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
BUILD_DIR = ROOT / 'build' / 'livecheck'
RUNS_DIR = BUILD_DIR / 'runs'
BACKUP_ROOT = BUILD_DIR / 'dev-backups'
FIXTURES_DIR = HERE / 'fixtures'

# LiveCheck test ports (avoid the 25565/25576 used by the 1.21.1 production suite
# and the 41521 bridge used by other sessions).
DEFAULT_SERVER_PORT = 25566
DEFAULT_RCON_PORT = 25577
DEFAULT_RCON_PASSWORD = 'csboxdev'
DEFAULT_LEVEL_NAME = 'livecheck_world'
DEFAULT_USERNAME = 'LiveTest'
DEFAULT_BRIDGE_PORT = 41522

DEFAULT_DAEMON_WINDOW = 120.0
DEFAULT_SOURCE_WINDOW = 60.0
DEFAULT_SOURCE_BATCH_THRESHOLD = 3

log = logging.getLogger('csbox.livecheck.dev_platform')
if not log.handlers:
    log.addHandler(logging.NullHandler())

try:  # imported as a top-level module (scripts/livecheck on sys.path)
    from rcon_client import RconError, rcon_command, rcon_ready as _rcon_ping
except ImportError:  # pragma: no cover - imported as scripts.livecheck.dev_platform
    from .rcon_client import RconError, rcon_command, rcon_ready as _rcon_ping


# ---------------------------------------------------------------------------
# Small utilities
# ---------------------------------------------------------------------------

def _iso_now() -> str:
    return datetime.now().astimezone().isoformat(timespec='seconds')


def _safe_id(text: str) -> str:
    return re.sub(r'[^A-Za-z0-9._-]+', '-', str(text)).strip('-') or 'run'


def _decode_bytes(raw: bytes) -> str:
    if raw.startswith(b'\xff\xfe') or raw.startswith(b'\xfe\xff'):
        try:
            return raw.decode('utf-16')
        except UnicodeDecodeError:
            pass
    for enc in ('utf-8-sig', 'utf-8', 'gb18030', 'gbk'):
        try:
            return raw.decode(enc)
        except UnicodeDecodeError:
            continue
    return raw.decode('utf-8', errors='replace')


def read_text_tolerant(path: str | os.PathLike) -> str:
    """Read a text/log/properties file tolerating UTF-8, GBK and GB18030."""
    p = Path(path)
    try:
        raw = p.read_bytes()
    except OSError:
        return ''
    return _decode_bytes(raw)


_ANSI_RE = re.compile(r'\x1b\[[0-9;?]*[ -/]*[@-~]')


def strip_ansi(text: str) -> str:
    return _ANSI_RE.sub('', text or '')


def port_open(port: int, host: str = '127.0.0.1', timeout: float = 0.4) -> bool:
    try:
        with socket.create_connection((host, int(port)), timeout=timeout):
            return True
    except OSError:
        return False


def read_properties(path: str | os.PathLike) -> dict[str, str]:
    """Parse a Java .properties file (enough for server.properties)."""
    out: dict[str, str] = {}
    for line in read_text_tolerant(path).splitlines():
        s = line.strip()
        if not s or s.startswith('#') or s.startswith('!'):
            continue
        if '=' in s:
            k, v = s.split('=', 1)
            out[k.strip()] = v.strip()
        elif ':' in s:
            k, v = s.split(':', 1)
            out[k.strip()] = v.strip()
    return out


def _update_properties_text(original: str, updates: Mapping[str, str]) -> str:
    """Return properties text with updates applied, preserving all other lines."""
    seen: set[str] = set()
    out_lines: list[str] = []
    for line in (original or '').splitlines():
        stripped = line.lstrip()
        if stripped and not stripped.startswith(('#', '!')):
            sep_idx = -1
            for sep in ('=', ':'):
                idx = line.find(sep)
                if idx >= 0 and (sep_idx < 0 or idx < sep_idx):
                    sep_idx = idx
            if sep_idx > 0:
                key = line[:sep_idx].strip()
                if key in updates:
                    out_lines.append(f'{key}={updates[key]}')
                    seen.add(key)
                    continue
        out_lines.append(line)
    for key, value in updates.items():
        if key not in seen:
            out_lines.append(f'{key}={value}')
    return '\n'.join(out_lines) + '\n'


def _fresh_server_properties(port: int, rcon_port: int, rcon_password: str,
                             level_name: str, online_mode: bool) -> str:
    pairs = [
        ('server-port', str(port)),
        ('server-ip', ''),
        ('enable-rcon', 'true'),
        ('broadcast-rcon-to-ops', 'false'),
        ('rcon.port', str(rcon_port)),
        ('rcon.password', rcon_password),
        ('level-name', level_name),
        ('online-mode', 'true' if online_mode else 'false'),
        ('enforce-secure-profile', 'true' if online_mode else 'false'),
        ('motd', 'CS2-Box LiveCheck'),
        ('max-players', '8'),
        ('difficulty', 'normal'),
        ('gamemode', 'survival'),
        ('allow-nether', 'false'),
        ('spawn-protection', '0'),
    ]
    return '#Minecraft server properties (created by LiveCheck dev_platform)\n' + \
        ''.join(f'{k}={v}\n' for k, v in pairs)


def _eula_accepted(server_dir: Path) -> bool:
    text = read_text_tolerant(Path(server_dir) / 'eula.txt')
    return re.search(r'^\s*eula\s*=\s*true\s*$', text, re.IGNORECASE | re.MULTILINE) is not None


def _ensure_eula_accepted(server_dir: Path) -> Path:
    """Ensure eula.txt says eula=true (needed for automated dedicated-server runs)."""
    path = Path(server_dir) / 'eula.txt'
    header = ('#By changing the setting below to TRUE you are indicating your agreement to our EULA '
              '(https://aka.ms/MinecraftEULA).\n')
    if path.is_file():
        text = read_text_tolerant(path)
        if re.search(r'^\s*eula\s*=\s*true\s*$', text, re.IGNORECASE | re.MULTILINE):
            return path
        if re.search(r'^\s*eula\s*=', text, re.IGNORECASE | re.MULTILINE):
            text = re.sub(r'^\s*eula\s*=.*$', 'eula=true', text, flags=re.IGNORECASE | re.MULTILINE)
        else:
            if text and not text.endswith('\n'):
                text += '\n'
            text += 'eula=true\n'
        path.write_text(text, encoding='utf-8')
        return path
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(header + 'eula=true\n', encoding='utf-8')
    return path


def _write_json(path: Path, data: Any) -> None:
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_name(f'{path.name}.tmp-{os.getpid()}')
    tmp.write_text(json.dumps(data, ensure_ascii=False, indent=2, default=str) + '\n', encoding='utf-8')
    os.replace(tmp, path)


def _is_safe_to_remove(path: Path) -> bool:
    """Refuse recursive deletes that would wipe the repo, home or filesystem root."""
    try:
        p = Path(path).resolve()
    except OSError:
        return False
    protected = {
        Path(p.anchor),
        Path.home().resolve(),
        ROOT.resolve(),
        (ROOT / 'build').resolve(),
        (ROOT / 'build' / 'livecheck').resolve(),
    }
    for keep in protected:
        if p == keep:
            return False
        try:
            keep.relative_to(p)
        except ValueError:
            continue
        return False  # p is an ancestor of something protected
    return True


def _remove_tree(path: Path) -> None:
    path = Path(path)
    if not (path.exists() or path.is_symlink()):
        return
    if not _is_safe_to_remove(path):
        raise DevPlatformError(f'refusing to recursively delete unsafe path: {path}')
    if path.is_symlink() or path.is_file():
        path.unlink()
    else:
        shutil.rmtree(path)


def _remove_path(path: Path) -> None:
    path = Path(path)
    if not (path.exists() or path.is_symlink()):
        return
    if path.is_dir() and not path.is_symlink():
        _remove_tree(path)
    else:
        path.unlink()


def _move_aside(path: Path, backup_root: Path) -> None:
    """Move a directory out of the way instead of bulk-deleting it on restore.

    Safer than rmtree (no irreversible deletion), and avoids bulk-delete guards
    when config/csbox holds many files. Previous staged copies stay under
    build/livecheck/dev-backups/<platform>/stale/ for manual inspection.
    """
    path = Path(path)
    if not (path.exists() or path.is_symlink()):
        return
    if not (path.is_dir() and not path.is_symlink()):
        path.unlink()
        return
    if not _is_safe_to_remove(path):
        raise DevPlatformError(f'refusing to move unsafe path: {path}')
    stale = Path(backup_root) / 'stale' / time.strftime('%Y%m%d-%H%M%S')
    tag = hashlib.md5(str(path.resolve()).encode('utf-8')).hexdigest()[:6]
    target = stale / f'{path.name}-{tag}'
    i = 1
    while target.exists():
        target = stale / f'{path.name}-{tag}-{i}'
        i += 1
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.move(str(path), str(target))


def _copy_item(src: Path, dst: Path) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    if src.is_dir():
        shutil.copytree(src, dst)
    else:
        shutil.copy2(src, dst)


def _tree_files(root: Path) -> list[str]:
    root = Path(root)
    if not root.is_dir():
        return []
    out = []
    for p in sorted(root.rglob('*')):
        if p.is_file():
            out.append(str(p.relative_to(root)).replace(os.sep, '/'))
    return out


def _read_log_delta(path: Path, offset: int, max_bytes: int = 1_600_000) -> str:
    """Read log text from byte offset (tail-capped); safe for ASCII marker polling."""
    try:
        with open(path, 'rb') as f:
            f.seek(0, os.SEEK_END)
            size = f.tell()
            start = max(0, min(int(offset), size))
            if size - start > max_bytes:
                start = size - max_bytes
            f.seek(start)
            raw = f.read()
        return strip_ansi(raw.decode('utf-8', errors='replace'))
    except OSError:
        return ''


def _http_json(url: str, *, method: str = 'GET', payload: Any = None,
               timeout: float = 5.0) -> Optional[dict]:
    data = None
    headers = {}
    if payload is not None:
        data = json.dumps(payload, ensure_ascii=False).encode('utf-8')
        headers['Content-Type'] = 'application/json'
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            body = resp.read().decode('utf-8', 'replace')
        if not body.strip():
            return {}
        parsed = json.loads(body)
        return parsed if isinstance(parsed, dict) else {'data': parsed}
    except Exception:
        return None


# ---------------------------------------------------------------------------
# Platform metadata
# ---------------------------------------------------------------------------

def _jdk_dir(preferred: str, major: int) -> Path:
    base = Path.home() / '.jdks'
    cand = base / preferred
    if cand.is_dir():
        return cand
    try:
        matches = sorted(p for p in base.glob(f'ms-{major}*') if p.is_dir())
    except OSError:
        matches = []
    if matches:
        return matches[-1]
    # macOS: Gradle toolchains / system JDKs (Home layout differs from Windows).
    if sys.platform == 'darwin':
        env_key = f'CSBOX_JDK{major}'
        if os.environ.get(env_key):
            p = Path(os.environ[env_key]).expanduser()
            if (p / 'bin' / 'java').is_file():
                return p
        patterns = [
            str(Path.home() / '.gradle' / 'jdks' / f'*{major}*' / 'Contents' / 'Home'),
            str(Path.home() / '.gradle' / 'jdks' / f'*{major}*' / 'Home'),
            '/Library/Java/JavaVirtualMachines/*/Contents/Home',
        ]
        candidates: list[Path] = []
        for pat in patterns:
            try:
                candidates.extend(Path('/').glob(pat.lstrip('/')) if pat.startswith('/') else Path().glob(pat))
            except OSError:
                pass
        for p in candidates:
            javac = p / 'bin' / 'javac'
            if not javac.is_file():
                continue
            try:
                r = subprocess.run([str(javac), '-version'], capture_output=True, text=True, timeout=15)
                out = (r.stdout or '') + (r.stderr or '')
                ver = re.search(r'(?:javac|version)\s+"?(\d+)', out)
            except Exception:
                ver = None
            if ver and int(ver.group(1)) == major:
                return p
    return cand


def _platform_meta(key: str, *, module: str, active: str, mc_version: str, loader: str,
                   jdk_major: int, jdk_preferred: str, client_rel: str, server_rel: str,
                   supports_server: bool = True,
                   supports_game_dir_client: bool = False,
                   supports_game_dir_server: bool = False,
                   unsupported_reason: Optional[str] = None) -> dict[str, Any]:
    client_dir = (ROOT / client_rel).resolve()
    server_dir = (ROOT / server_rel).resolve()
    return {
        'key': key,
        'module': module,
        'active': active,
        'mc_version': mc_version,
        'loader': loader,
        'needs_preview': key in ('v26_1_2', 'v26_2'),
        'jdk': _jdk_dir(jdk_preferred, jdk_major),
        'jdk_major': jdk_major,
        'client_rel': client_rel,
        'server_rel': server_rel,
        'client_dir': client_dir,
        'server_dir': server_dir,
        'shared_run_dir': client_dir == server_dir,
        'supports_client': True,
        'supports_server': supports_server,
        'supports_game_dir_client': supports_game_dir_client,
        'supports_game_dir_server': supports_game_dir_server,
        'unsupported_reason': unsupported_reason,
        'rcon_port': DEFAULT_RCON_PORT,
        'rcon_password': DEFAULT_RCON_PASSWORD,
        'server_port': DEFAULT_SERVER_PORT,
        'level_name': DEFAULT_LEVEL_NAME,
        'bridge_port': DEFAULT_BRIDGE_PORT,
    }


PLATFORMS: dict[str, dict[str, Any]] = {
    'v1_21_1': _platform_meta(
        'v1_21_1', module='v1_21_1', active='1.21.1', mc_version='1.21.1', loader='neoforge',
        jdk_major=21, jdk_preferred='ms-21.0.9',
        client_rel='v1_21_1/runs/client', server_rel='v1_21_1/runs/server'),
    'v26_1_2': _platform_meta(
        'v26_1_2', module='v26_1_2', active='26.1.2', mc_version='26.1.2', loader='neoforge',
        jdk_major=25, jdk_preferred='ms-25.0.4.1',
        client_rel='v26_1_2/runs/client', server_rel='v26_1_2/runs/server'),
    'v26_2': _platform_meta(
        'v26_2', module='v26_2', active='26.2', mc_version='26.2', loader='neoforge',
        jdk_major=25, jdk_preferred='ms-25.0.4.1',
        client_rel='v26_2/runs/client', server_rel='v26_2/runs/server'),
    'forge_1_20_1': _platform_meta(
        'forge_1_20_1', module='forge_1_20_1', active='forge-1.20.1', mc_version='1.20.1', loader='forge',
        jdk_major=17, jdk_preferred='ms-17.0.14',
        client_rel='forge_1_20_1/run', server_rel='forge_1_20_1/run',
        supports_game_dir_client=True, supports_game_dir_server=True),
    'forge_1_18_2': _platform_meta(
        'forge_1_18_2', module='forge_1_18_2', active='forge-1.18.2', mc_version='1.18.2', loader='forge',
        jdk_major=17, jdk_preferred='ms-17.0.14',
        client_rel='forge_1_18_2/run', server_rel='forge_1_18_2/run',
        supports_game_dir_client=True, supports_game_dir_server=False),
    'fabric_1_21_1': _platform_meta(
        'fabric_1_21_1', module='fabric_1_21_1', active='fabric-1.21.1', mc_version='1.21.1', loader='fabric',
        jdk_major=21, jdk_preferred='ms-21.0.9',
        client_rel='fabric_1_21_1/run', server_rel='fabric_1_21_1/run',
        supports_server=False,
        supports_game_dir_client=False, supports_game_dir_server=False,
        unsupported_reason=('Fabric 1.21.1 runServer is blocked upstream: fabric-resource-loader '
                            'LanguageMixin crash ("Scanned 0 target(s)"). Use runClient / GameTest.')),
    'fabric_26_1_2': _platform_meta(
        'fabric_26_1_2', module='fabric_26_1_2', active='fabric-26.1.2', mc_version='26.1.2', loader='fabric',
        jdk_major=25, jdk_preferred='ms-25.0.4.1',
        client_rel='fabric_26_1_2/run', server_rel='fabric_26_1_2/run',
        supports_game_dir_client=False, supports_game_dir_server=False),
    'forge_26_1_2': _platform_meta(
        'forge_26_1_2', module='forge_26_1_2', active='forge-26.1.2', mc_version='26.1.2', loader='forge',
        jdk_major=25, jdk_preferred='ms-25.0.4.1',
        client_rel='forge_26_1_2/run', server_rel='forge_26_1_2/run',
        supports_game_dir_client=True, supports_game_dir_server=False),
    'forge_26_2': _platform_meta(
        'forge_26_2', module='forge_26_2', active='forge-26.2', mc_version='26.2', loader='forge',
        jdk_major=25, jdk_preferred='ms-25.0.4.1',
        client_rel='forge_26_2/run', server_rel='forge_26_2/run',
        supports_game_dir_client=True, supports_game_dir_server=False),
}

for _key, _meta in PLATFORMS.items():
    _meta['default_backend'] = ('direct'
                                if _key in ('v1_21_1', 'v26_1_2', 'v26_2', 'fabric_26_1_2')
                                else 'gradle')

PLATFORM_ORDER = tuple(PLATFORMS.keys())


def _resolve_platform_name(platform: str) -> str:
    if platform in PLATFORMS:
        return platform
    matches = [k for k, m in PLATFORMS.items() if m['active'] == platform or m['module'] == platform]
    if len(matches) == 1:
        return matches[0]
    raise KeyError(f'unknown platform {platform!r}; expected one of: {", ".join(PLATFORMS)}')


# ---------------------------------------------------------------------------
# Exceptions + build probe
# ---------------------------------------------------------------------------

class DevPlatformError(RuntimeError):
    """Base class for dev-platform orchestration errors."""


class NotSupportedError(DevPlatformError):
    """The requested operation is unsupported on this platform."""


class BuildBusyError(DevPlatformError):
    """probe_build_safe() found other Gradle/source activity."""

    def __init__(self, message: str, probe: 'BuildProbeResult | None' = None):
        super().__init__(message)
        self.probe = probe


class ServerStartError(DevPlatformError):
    """runServer failed to start or did not become ready."""


class ClientStartError(DevPlatformError):
    """runClient failed to start or did not reach the login marker."""


@dataclass
class BuildProbeResult:
    """Result of probe_build_safe(); truthy when safe."""

    safe: bool
    reasons: list[str] = field(default_factory=list)
    other_gradle_processes: list[dict[str, Any]] = field(default_factory=list)
    recent_daemon_logs: list[str] = field(default_factory=list)
    recent_source_files: list[str] = field(default_factory=list)
    own_pids: list[int] = field(default_factory=list)
    checked_at: str = ''
    daemon_window: float = DEFAULT_DAEMON_WINDOW
    source_window: float = DEFAULT_SOURCE_WINDOW
    source_batch_threshold: int = DEFAULT_SOURCE_BATCH_THRESHOLD
    total_java_processes: int = 0

    def __bool__(self) -> bool:
        return bool(self.safe)

    def to_dict(self) -> dict[str, Any]:
        return {
            'safe': self.safe,
            'reasons': list(self.reasons),
            'other_gradle_processes': list(self.other_gradle_processes),
            'recent_daemon_logs': list(self.recent_daemon_logs),
            'recent_source_files': list(self.recent_source_files),
            'own_pids': list(self.own_pids),
            'checked_at': self.checked_at,
            'daemon_window': self.daemon_window,
            'source_window': self.source_window,
            'source_batch_threshold': self.source_batch_threshold,
            'total_java_processes': self.total_java_processes,
        }

    def describe(self) -> str:
        head = f'build probe: {"SAFE" if self.safe else "BUSY"} @ {self.checked_at}'
        if not self.reasons:
            return head
        return head + '\n' + '\n'.join(f' - {r}' for r in self.reasons)


def _run_process_snapshot(timeout: float = 20.0) -> list[dict[str, Any]]:
    """Return java/javaw/cmd processes as {pid, ppid, name, cmdline}."""
    if os.name == 'nt':
        ps = shutil.which('powershell') or shutil.which('pwsh')
        if not ps:
            raise RuntimeError('PowerShell not found; cannot enumerate processes')
        script = (
            "[Console]::OutputEncoding=[Text.Encoding]::UTF8; "
            "$p = @(Get-CimInstance Win32_Process -Filter \"Name='java.exe' OR Name='javaw.exe' OR Name='cmd.exe'\" | "
            "Select-Object ProcessId,ParentProcessId,Name,CommandLine); "
            "ConvertTo-Json -InputObject $p -Compress -Depth 3"
        )
        cmd = [ps, '-NoProfile', '-NonInteractive', '-ExecutionPolicy', 'Bypass', '-Command', script]
        try:
            res = subprocess.run(cmd, capture_output=True, timeout=timeout,
                                 creationflags=getattr(subprocess, 'CREATE_NO_WINDOW', 0))
        except Exception as exc:
            raise RuntimeError(f'process snapshot failed: {exc}') from exc
        if res.returncode != 0:
            err = res.stderr.decode('utf-8', 'replace').strip()
            raise RuntimeError(f'process snapshot exited {res.returncode}: {err[:300]}')
        text = res.stdout.decode('utf-8', 'replace').strip()
        if not text:
            return []
        try:
            data = json.loads(text)
        except ValueError as exc:
            raise RuntimeError(f'process snapshot JSON parse failed: {exc}: {text[:200]}') from exc
        if isinstance(data, dict):
            data = [data]
        out: list[dict[str, Any]] = []
        for item in data if isinstance(data, list) else []:
            if not isinstance(item, dict):
                continue
            try:
                pid = int(item.get('ProcessId') or 0)
                ppid = int(item.get('ParentProcessId') or 0)
            except (TypeError, ValueError):
                continue
            if pid <= 0:
                continue
            out.append({
                'pid': pid,
                'ppid': ppid,
                'name': str(item.get('Name') or ''),
                'cmdline': str(item.get('CommandLine') or ''),
            })
        return out
    try:
        res = subprocess.run(['ps', '-eo', 'pid=,ppid=,args='], capture_output=True, timeout=timeout)
    except Exception as exc:
        raise RuntimeError(f'process snapshot failed: {exc}') from exc
    out = []
    for line in res.stdout.decode('utf-8', 'replace').splitlines():
        parts = line.strip().split(None, 2)
        if len(parts) < 3:
            continue
        try:
            pid = int(parts[0])
            ppid = int(parts[1])
        except ValueError:
            continue
        cmdline = parts[2]
        first = cmdline.split()[0] if cmdline.split() else ''
        out.append({'pid': pid, 'ppid': ppid, 'name': os.path.basename(first), 'cmdline': cmdline})
    return out


def _descendant_pids(root_pids: Iterable[int], procs: Sequence[Mapping[str, Any]]) -> set[int]:
    roots = {int(p) for p in root_pids}
    children: dict[int, list[int]] = {}
    for proc in procs:
        children.setdefault(int(proc['ppid']), []).append(int(proc['pid']))
    seen: set[int] = set()
    stack = list(roots)
    while stack:
        pid = stack.pop()
        if pid in seen:
            continue
        seen.add(pid)
        stack.extend(children.get(pid, []))
    return seen


def _gradle_user_homes() -> list[Path]:
    homes: list[Path] = []
    env = os.environ.get('GRADLE_USER_HOME')
    if env:
        p = Path(env).expanduser()
        if p not in homes:
            homes.append(p)
    p = Path.home() / '.gradle'
    if p not in homes:
        homes.append(p)
    return homes


def _iter_daemon_logs(home: Path) -> list[Path]:
    base = Path(home) / 'daemon'
    if not base.is_dir():
        return []
    try:
        return list(base.rglob('daemon-*.out.log'))
    except OSError:
        return []


def _recent_source_files(root: Path, window: float) -> list[Path]:
    cutoff = time.time() - float(window)
    found: list[tuple[float, Path]] = []
    try:
        entries = list(Path(root).iterdir())
    except OSError:
        return []
    for entry in entries:
        if not entry.is_dir():
            continue
        src = entry / 'src'
        if not src.is_dir():
            continue
        for dirpath, _dirnames, filenames in os.walk(src):
            for fn in filenames:
                p = Path(dirpath) / fn
                try:
                    mt = p.stat().st_mtime
                except OSError:
                    continue
                if mt >= cutoff:
                    found.append((mt, p))
    found.sort(key=lambda t: t[0], reverse=True)
    return [p for _, p in found[:60]]


# Live game processes owned by this module (root java.exe pid -> record).
# Name kept generic; used by probe_build_safe(ignore_own=True) and exclusivity checks.
_OWNED_PROCS: dict[int, dict[str, Any]] = {}
_ACTIVE_LOCK = threading.RLock()
# Daemon logs observed while ignore_own probes ran: path -> last mtime seen.
_OWN_DAEMON_LOGS: dict[str, float] = {}


def active_sessions() -> list[dict[str, Any]]:
    """List live game processes currently owned by this module (diagnostic)."""
    out: list[dict[str, Any]] = []
    with _ACTIVE_LOCK:
        for pid, rec in list(_OWNED_PROCS.items()):
            proc = rec.get('proc')
            if proc is None or proc.poll() is not None:
                _OWNED_PROCS.pop(pid, None)
                continue
            out.append({'pid': pid, 'platform': rec.get('platform'), 'role': rec.get('role'),
                        'started_at': rec.get('started_at')})
    return out


def probe_build_safe(*, ignore_own: bool = False,
                     ignore_pids: Optional[Iterable[int]] = None,
                     daemon_window: float = DEFAULT_DAEMON_WINDOW,
                     source_window: float = DEFAULT_SOURCE_WINDOW,
                     source_batch_threshold: int = DEFAULT_SOURCE_BATCH_THRESHOLD,
                     root: str | os.PathLike | None = None) -> BuildProbeResult:
    """Detect foreign Gradle activity / batch source edits before launching Gradle.

    Signals (AGENTS concurrency rule):
      1. java.exe/javaw.exe not owned by this module whose command line contains "gradle";
      2. Gradle daemon logs under GRADLE_USER_HOME/daemon or ~/.gradle/daemon whose mtime
         is within daemon_window seconds (default 120);
      3. batch source edits under <repo>/*/src or common/src within source_window
         seconds (default 60, batch threshold >= 3 files).

    ignore_own=True excludes live Gradle process trees started by this module (and their
    daemon logs, plus daemon logs recorded during our own runs) -- used internally when
    launching a paired client while the server's Gradle process is alive.  The plain
    probe (ignore_own=False) is strict and reports our own live launched processes too.

    Returns a BuildProbeResult (truthy when safe; .reasons explains any conflict).
    """
    root_path = Path(root).resolve() if root is not None else ROOT
    checked_at = _iso_now()
    reasons: list[str] = []
    try:
        procs = _run_process_snapshot()
    except Exception as exc:
        return BuildProbeResult(
            safe=False, reasons=[f'process snapshot failed: {type(exc).__name__}: {exc}'],
            checked_at=checked_at, daemon_window=daemon_window,
            source_window=source_window, source_batch_threshold=source_batch_threshold)

    own_roots: set[int] = set()
    with _ACTIVE_LOCK:
        for pid, rec in list(_OWNED_PROCS.items()):
            proc = rec.get('proc')
            if proc is None or proc.poll() is not None:
                _OWNED_PROCS.pop(pid, None)
                continue
            if ignore_own:
                own_roots.add(int(pid))
    if ignore_pids:
        own_roots.update(int(p) for p in ignore_pids)
    own_pids = _descendant_pids(own_roots, procs) if own_roots else set()

    now = time.time()
    recent_daemons: list[dict[str, Any]] = []
    seen_logs: set[str] = set()
    for home in _gradle_user_homes():
        for lp in _iter_daemon_logs(home):
            try:
                key = str(lp.resolve())
            except OSError:
                key = str(lp)
            if key in seen_logs:
                continue
            seen_logs.add(key)
            try:
                st = lp.stat()
            except OSError:
                continue
            m = re.search(r'daemon-(\d+)\.out\.log$', lp.name)
            pid = int(m.group(1)) if m else None
            if ignore_own and pid is not None and pid in own_pids:
                _OWN_DAEMON_LOGS[key] = st.st_mtime
                continue
            if ignore_own:
                recorded = _OWN_DAEMON_LOGS.get(key)
                if recorded is not None and abs(st.st_mtime - recorded) <= 1.5:
                    continue
            if now - st.st_mtime <= daemon_window:
                recent_daemons.append({'path': str(lp), 'mtime': st.st_mtime,
                                       'age_seconds': round(now - st.st_mtime, 1)})
    recent_daemons.sort(key=lambda d: d['mtime'], reverse=True)

    other_gradle: list[dict[str, Any]] = []
    total_java = 0
    for p in procs:
        low_name = (p.get('name') or '').lower()
        if low_name not in ('java.exe', 'javaw.exe', 'java'):
            continue
        total_java += 1
        if int(p['pid']) in own_pids:
            continue
        if 'gradle' in (p.get('cmdline') or '').lower():
            other_gradle.append({'pid': int(p['pid']), 'cmdline': p.get('cmdline') or ''})

    recent_sources = _recent_source_files(root_path, source_window)

    if other_gradle:
        sample = '; '.join(f'pid {p["pid"]}: {p["cmdline"][:140]}' for p in other_gradle[:3])
        reasons.append(f'{len(other_gradle)} unrelated Gradle Java process(es) running ({sample})')
    if recent_daemons:
        sample = '; '.join(f'{os.path.basename(d["path"])} ({d["age_seconds"]}s ago)' for d in recent_daemons[:3])
        reasons.append(f'{len(recent_daemons)} Gradle daemon log(s) updated within {daemon_window:g}s: {sample}')
    if source_batch_threshold > 0 and len(recent_sources) >= source_batch_threshold:
        sample = '; '.join(os.path.relpath(p, root_path) for p in recent_sources[:5])
        reasons.append(
            f'{len(recent_sources)} source file(s) under */src changed within {source_window:g}s '
            f'(batch threshold {source_batch_threshold}): {sample}')

    return BuildProbeResult(
        safe=not reasons, reasons=reasons,
        other_gradle_processes=other_gradle,
        recent_daemon_logs=[d['path'] for d in recent_daemons],
        recent_source_files=[str(p) for p in recent_sources],
        own_pids=sorted(own_pids), checked_at=checked_at,
        daemon_window=daemon_window, source_window=source_window,
        source_batch_threshold=source_batch_threshold, total_java_processes=total_java)


def _kill_process_tree(root_pid: int, proc: Optional[subprocess.Popen] = None,
                       label: str = '') -> list[int]:
    """Force-kill one Gradle process tree owned by this module (never by image name)."""
    root_pid = int(root_pid)
    killed: set[int] = set()
    try:
        procs_before = _run_process_snapshot(timeout=15.0)
    except Exception:
        procs_before = []
    tree = _descendant_pids([root_pid], procs_before) if procs_before else {root_pid}
    if os.name == 'nt':
        def _taskkill(pid: int) -> bool:
            try:
                r = subprocess.run(
                    ['taskkill', '/PID', str(pid), '/T', '/F'], capture_output=True, timeout=30,
                    creationflags=getattr(subprocess, 'CREATE_NO_WINDOW', 0))
                return r.returncode == 0
            except Exception:
                return False

        if _taskkill(root_pid):
            killed.add(root_pid)
        try:
            procs_after = _run_process_snapshot(timeout=15.0)
        except Exception:
            procs_after = []
        alive_after = {int(p['pid']) for p in procs_after}
        # kill remaining descendants (also covers the case where the root cmd.exe already exited
        # and only the Gradle daemon / MC JVM is left behind)
        for pid in sorted(tree - {root_pid}, reverse=True):
            if pid in alive_after:
                if _taskkill(pid):
                    killed.add(pid)
                alive_after.discard(pid)
        # include tree pids that vanished after our taskkill call (taskkill /T returns only root)
        for pid in tree:
            if pid not in killed and pid not in alive_after:
                killed.add(pid)
    else:
        try:
            if proc is not None and proc.poll() is None:
                os.killpg(os.getpgid(proc.pid), signal.SIGKILL)
                killed.add(proc.pid)
            else:
                for pid in tree:
                    try:
                        os.kill(pid, signal.SIGKILL)
                        killed.add(pid)
                    except OSError:
                        pass
        except Exception:
            try:
                if proc is not None:
                    proc.kill()
                    killed.add(proc.pid)
            except Exception:
                pass
    if proc is not None:
        try:
            proc.wait(timeout=10)
        except Exception:
            pass
    log.info('killed process tree %s: %s', label or root_pid, sorted(killed))
    return sorted(killed)


def kill_all_owned_sessions(timeout: float = 15.0) -> list[int]:
    """Force-kill all live processes owned by this module process (diagnostic/recovery)."""
    killed: list[int] = []
    with _ACTIVE_LOCK:
        items = [(pid, rec) for pid, rec in _OWNED_PROCS.items() if rec['proc'].poll() is None]
    for pid, rec in items:
        killed.extend(_kill_process_tree(pid, proc=rec['proc'], label=f'{rec["platform"]}:{rec["role"]}'))
        with _ACTIVE_LOCK:
            _OWNED_PROCS.pop(pid, None)
    return killed


# ---------------------------------------------------------------------------
# Run configuration loading (direct Java launch; no Gradle run tasks)
# ---------------------------------------------------------------------------

class RunConfigError(DevPlatformError):
    """Missing or invalid runconf (runClient/runServer launch configuration)."""


def _normalize_runconf(data: Any) -> dict[str, Any]:
    if not isinstance(data, dict):
        raise RunConfigError('runconf JSON must be an object')
    if isinstance(data.get('runs'), dict):
        data = data['runs']

    def _s(value: Any) -> str:
        s = str(value or '').strip()
        return '' if s.lower() in ('null', 'none') else s

    out: dict[str, Any] = {}
    for key in ('runClient', 'runServer'):
        entry = data.get(key)
        if entry is None:
            out[key] = None
            continue
        if not isinstance(entry, dict):
            raise RunConfigError(f'runconf {key} must be an object or null')
        out[key] = {
            'mainClass': _s(entry.get('mainClass')),
            'executable': _s(entry.get('executable')),
            'workingDir': _s(entry.get('workingDir')),
            'jvmArgs': [str(x) for x in (entry.get('jvmArgs') or [])],
            'args': [str(x) for x in (entry.get('args') or [])],
            'systemProperties': {str(k): str(v) for k, v in (entry.get('systemProperties') or {}).items()},
            'env': {str(k): str(v) for k, v in (entry.get('env') or {}).items()},
            'classpath': str(entry.get('classpath') or ''),
        }
    if out.get('runClient') is None and out.get('runServer') is None:
        raise RunConfigError('runconf contains neither runClient nor runServer')
    return out


def parse_runconf_text(text: str) -> dict[str, Any]:
    """Parse runconf text: either the raw printLivecheckRun stdout or bare JSON."""
    matches = re.findall(r'LC_RUN_JSON_BEGIN\s*(.*?)\s*LC_RUN_JSON_END', text or '', re.S)
    if matches:
        try:
            data = json.loads(matches[-1])
        except ValueError as exc:
            raise RunConfigError(f'runconf JSON parse failed: {exc}') from exc
        return _normalize_runconf(data)
    stripped = (text or '').strip()
    if stripped.startswith('{'):
        try:
            return _normalize_runconf(json.loads(stripped))
        except ValueError as exc:
            raise RunConfigError(f'runconf JSON parse failed: {exc}') from exc
    raise RunConfigError('no LC_RUN_JSON_BEGIN ... LC_RUN_JSON_END block found in runconf text')


def runconf_candidates(platform: str, build_dir: str | os.PathLike | None = None) -> list[Path]:
    base = Path(build_dir) if build_dir is not None else BUILD_DIR
    return [
        base / 'runconf' / f'{platform}.json',
        base / 'runconf' / f'{platform}.txt',
        base / f'runconf-{platform}.json',
        base / f'runconf-{platform}.txt',
    ]


def load_runconf(platform: str, *, build_dir: str | os.PathLike | None = None,
                 path: str | os.PathLike | None = None) -> dict[str, Any]:
    """Load a platform's runconf from cache JSON or a raw printLivecheckRun log."""
    key = _resolve_platform_name(platform)
    if path is not None:
        p = Path(path)
        if not p.is_file():
            raise RunConfigError(f'runconf file not found: {p}')
        return parse_runconf_text(read_text_tolerant(p))
    tried = runconf_candidates(key, build_dir)
    for cand in tried:
        if cand.is_file():
            return parse_runconf_text(read_text_tolerant(cand))
    meta = PLATFORMS[key]
    raise RunConfigError(
        f'runconf for {key} not found (looked in: {", ".join(str(p) for p in tried)}). '
        f'Dump it first with: cmd /c gradlew.bat -I build/livecheck/print_run.gradle '
        f':{meta["module"]}:printLivecheckRun -Pactive_versions={meta["active"]} '
        f'-PrunTarget=:{meta["module"]} --max-workers=2 --no-daemon --console=plain '
        f'> build/livecheck/runconf-{key}.txt')


def import_runconf(platform: str, source_file: str | os.PathLike, *,
                   build_dir: str | os.PathLike | None = None) -> Path:
    """Normalize a raw printLivecheckRun log (or JSON) into runconf/<platform>.json."""
    key = _resolve_platform_name(platform)
    data = parse_runconf_text(read_text_tolerant(Path(source_file)))
    target = (Path(build_dir) if build_dir is not None else BUILD_DIR) / 'runconf' / f'{key}.json'
    _write_json(target, data)
    return target


# ---------------------------------------------------------------------------
# Launch helpers
# ---------------------------------------------------------------------------

DONE_RE = re.compile(r'Done \([^)]*\)! For help, type "help"')
CSBOX_RE = re.compile(r'CS2 Box server started[^\r\n]*')
LOGIN_MARKERS_RE = re.compile(r'logged in with entity id|Joined multiplayer server', re.IGNORECASE)
FALLBACK_JOIN_RE = re.compile(r'Connected to a modded server', re.IGNORECASE)
DISCONNECT_RE = re.compile(r'lost connection', re.IGNORECASE)


def _bridge_says_in_world(data: Any) -> bool:
    if not isinstance(data, dict):
        return False
    for key in ('inWorld', 'in_world'):
        if data.get(key) is True:
            return True
    if isinstance(data.get('player'), dict) and data['player']:
        return True
    for key in ('state', 'data', 'snapshot'):
        nested = data.get(key)
        if isinstance(nested, dict) and _bridge_says_in_world(nested):
            return True
    return False


def _tokenize_args_string(args_str: str) -> list[str]:
    tokens: list[str] = []
    cur: list[str] = []
    in_q = False
    for ch in args_str:
        if ch == '"':
            in_q = not in_q
            continue
        if ch.isspace() and not in_q:
            if cur:
                tokens.append(''.join(cur))
                cur = []
        else:
            cur.append(ch)
    if cur:
        tokens.append(''.join(cur))
    return tokens


def _strip_client_preset_args(args: Sequence[str]) -> list[str]:
    """Drop Gradle-run username / quickPlay args so our explicit ones win."""
    out: list[str] = []
    i = 0
    while i < len(args):
        a = args[i]
        if a == '--username':
            i += 2
            continue
        if a.startswith('--username='):
            i += 1
            continue
        if a in ('--quickPlayMultiplayer', '--quickPlaySingleplayer'):
            i += 2
            continue
        if a.startswith('--quickPlayMultiplayer=') or a.startswith('--quickPlaySingleplayer='):
            i += 1
            continue
        out.append(a)
        i += 1
    return out


def _patch_game_dir_arg(args: Sequence[str], runtime_dir: Path) -> list[str]:
    out: list[str] = []
    i = 0
    while i < len(args):
        a = args[i]
        if a == '--gameDir' and i + 1 < len(args):
            out.extend(['--gameDir', str(runtime_dir)])
            i += 2
            continue
        if a.startswith('--gameDir='):
            out.append(f'--gameDir={runtime_dir}')
            i += 1
            continue
        out.append(a)
        i += 1
    return out


def _is_local_addr(addr: str, port: int) -> bool:
    a = (addr or '').strip()
    if not a:
        return False
    host = a
    ptext = ''
    if a.startswith('['):
        host, sep, rest = a[1:].partition(']')
        if sep:
            ptext = rest.lstrip(':')
    elif a.count(':') == 1:
        host, _, ptext = a.partition(':')
    elif a.count(':') == 0:
        ptext = str(port)
    try:
        p = int(ptext) if ptext else int(port)
    except ValueError:
        return False
    return host.lower() in ('127.0.0.1', 'localhost', '::1', '0:0:0:0:0:0:0:1') and p == int(port)


def _java_argfile_quote(token: str) -> str:
    return '"' + str(token).replace('\\', '\\\\').replace('"', '\\"') + '"'


def _coerce_paths(value: Any, root: Path) -> list[Path]:
    if value is None:
        return []
    if isinstance(value, (str, os.PathLike)):
        values = [value]
    else:
        values = list(value)
    out: list[Path] = []
    for item in values:
        p = Path(item).expanduser()
        if not p.is_absolute():
            cand = root / p
            p = cand if cand.exists() else p.resolve()
        else:
            p = p.resolve()
        out.append(p)
    return out


def _install_full_fixtures(fx: Path, cfg: Path) -> None:
    if cfg.exists():
        _move_aside(cfg, BACKUP_ROOT)
    cfg.mkdir(parents=True, exist_ok=True)
    for p in sorted(fx.glob('*.json')):
        if p.is_file():
            shutil.copy2(p, cfg / p.name)
    text_dir = fx / 'text'
    if text_dir.is_dir():
        shutil.copytree(text_dir, cfg / 'text', dirs_exist_ok=True)


def _install_sync_decoys(fx: Path, cfg: Path) -> None:
    """Install run_livecheck's sync-client decoys: client-only + stale + price decoy."""
    if cfg.exists():
        _move_aside(cfg, BACKUP_ROOT)
    cfg.mkdir(parents=True, exist_ok=True)
    client_only = fx / 'client-only'
    if client_only.is_dir():
        for p in sorted(client_only.rglob('*')):
            if p.is_file():
                dst = cfg / p.relative_to(client_only)
                dst.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(p, dst)
    stale_src = fx / 'lc_sync.json'
    if not stale_src.is_file():
        candidates = [p for p in sorted(fx.glob('*.json')) if not p.name.startswith('_')]
        stale_src = candidates[0] if candidates else None
    if stale_src is not None and stale_src.is_file():
        try:
            stale = json.loads(read_text_tolerant(stale_src))
        except Exception:
            stale = None
        if isinstance(stale, dict):
            stale['name'] = 'CLIENT STALE'
            (cfg / stale_src.name).write_text(json.dumps(stale, ensure_ascii=False, indent=2), encoding='utf-8')
        else:
            shutil.copy2(stale_src, cfg / stale_src.name)
    (cfg / '_prices.json').write_text(json.dumps({'minecraft:apple': 999}, indent=2), encoding='utf-8')


# ---------------------------------------------------------------------------
# DevPlatform
# ---------------------------------------------------------------------------

class DevPlatform:
    """Backup, stage, launch and control one MC platform's dev run directories."""

    def __init__(self, platform: str, run_id: Optional[str] = None, *,
                 out_dir: str | os.PathLike | None = None,
                 root: str | os.PathLike | None = None,
                 build_dir: str | os.PathLike | None = None,
                 client_dir: str | os.PathLike | None = None,
                 server_dir: str | os.PathLike | None = None,
                 backup_dir: str | os.PathLike | None = None,
                 fixtures_dir: str | os.PathLike | None = None,
                 server_port: Optional[int] = None,
                 rcon_port: Optional[int] = None,
                 rcon_password: Optional[str] = None,
                 level_name: Optional[str] = None,
                 bridge_port: Optional[int] = None,
                 java_exe: str | os.PathLike | None = None,
                 check_concurrency: Optional[bool] = None,
                 auto_backup: bool = True,
                 launch_mode: str = 'auto'):
        self.platform = _resolve_platform_name(str(platform))
        self.meta = dict(PLATFORMS[self.platform])
        self.module = self.meta['module']
        self.active = self.meta['active']
        self.root = Path(root).resolve() if root is not None else ROOT
        self.build_dir = (Path(build_dir).resolve() if build_dir is not None
                          else (self.root / 'build' / 'livecheck'))
        if out_dir is not None:
            p = Path(out_dir).expanduser()
            self.out_dir = p.resolve() if p.is_absolute() else (self.root / p).resolve()
            self.run_id = _safe_id(run_id if run_id is not None else self.out_dir.name)
        else:
            rid = _safe_id(run_id if run_id is not None else
                           f'{self.platform}-{time.strftime("%Y%m%d-%H%M%S")}')
            self.run_id = rid
            self.out_dir = self.build_dir / 'runs' / rid
        self.default_client_dir = (self.root / self.meta['client_rel']).resolve()
        self.default_server_dir = (self.root / self.meta['server_rel']).resolve()

        def _side(raw: Any, default: Path) -> Path:
            if raw is None:
                return default
            p = Path(raw).expanduser()
            return p.resolve() if p.is_absolute() else (self.root / p).resolve()

        self.client_dir = _side(client_dir, self.default_client_dir)
        self.server_dir = _side(server_dir, self.default_server_dir)
        self.shared_run_dir = (self.client_dir == self.server_dir)
        self.backup_dir = (Path(backup_dir).expanduser().resolve() if backup_dir is not None
                           else (self.build_dir / 'dev-backups' / self.platform))
        self.fixtures_dir = (Path(fixtures_dir).expanduser().resolve() if fixtures_dir is not None
                             else FIXTURES_DIR)

        self.server_port = int(server_port if server_port is not None else self.meta['server_port'])
        self.rcon_port = int(rcon_port if rcon_port is not None else self.meta['rcon_port'])
        self.rcon_password = str(rcon_password if rcon_password is not None else self.meta['rcon_password'])
        self.level_name = str(level_name if level_name is not None else self.meta['level_name'])
        self.online_mode = False
        self.bridge_port = int(bridge_port if bridge_port is not None else self.meta['bridge_port'])
        self.java_exe = Path(java_exe).expanduser().resolve() if java_exe is not None else None
        self.launch_mode = str(launch_mode or 'auto').lower()
        if self.launch_mode not in ('auto', 'direct', 'gradle'):
            raise ValueError("launch_mode must be 'auto', 'direct' or 'gradle'")
        self.check_concurrency = check_concurrency  # None => True for gradle backend, False for direct
        self.auto_backup = bool(auto_backup)

        self._lock = threading.RLock()
        self._runconf: Optional[dict[str, Any]] = None
        self._backup_manifest: Optional[dict[str, Any]] = None
        self._server_proc: Optional[subprocess.Popen] = None
        self._client_proc: Optional[subprocess.Popen] = None
        self._server_log_f: Optional[Any] = None
        self._client_log_f: Optional[Any] = None
        self._server_log_offset = 0
        self._client_log_offset = 0
        self._server_log_path = self.out_dir / f'server-{self.platform}.log'
        self._client_log_path = self.out_dir / f'client-{self.platform}.log'
        self._server_command: Optional[list[str]] = None
        self._client_command: Optional[list[str]] = None
        self._server_started_at: Optional[str] = None
        self._server_ready_at: Optional[str] = None
        self._server_ready_info: dict[str, Any] = {}
        self._client_started_at: Optional[str] = None
        self._client_ready_at: Optional[str] = None
        self._client_ready_info: dict[str, Any] = {}
        self._server_ready = False
        self._client_ready = False
        self._last_server_exit_code: Optional[int] = None
        self._last_client_exit_code: Optional[int] = None
        self._last_server_summary_path: Optional[Path] = None
        self._last_client_summary_path: Optional[Path] = None
        self._client_runtime_dir = self.client_dir
        self._launch_notes: list[str] = []
        self._menu_nav_stage: Optional[str] = None
        self._menu_nav_last: float = 0.0
        self._menu_nav_log: list[str] = []

    # ------------------------------------------------------------- properties
    @property
    def client_config_dir(self) -> Path:
        return self.client_dir / 'config' / 'csbox'

    @property
    def server_config_dir(self) -> Path:
        return self.server_dir / 'config' / 'csbox'

    @property
    def server_properties_path(self) -> Path:
        return self.server_dir / 'server.properties'

    @property
    def server_log_path(self) -> Path:
        return self._server_log_path

    @property
    def client_log_path(self) -> Path:
        return self._client_log_path

    @property
    def server_latest_log_path(self) -> Path:
        return self.server_dir / 'logs' / 'latest.log'

    @property
    def client_latest_log_path(self) -> Path:
        return self.client_runtime_dir / 'logs' / 'latest.log'

    @property
    def client_runtime_dir(self) -> Path:
        return self._client_runtime_dir

    @property
    def server_ready_info(self) -> dict[str, Any]:
        return dict(self._server_ready_info)

    @property
    def client_ready_info(self) -> dict[str, Any]:
        return dict(self._client_ready_info)

    @property
    def server_ready(self) -> bool:
        return bool(self._server_ready)

    @property
    def client_ready(self) -> bool:
        return bool(self._client_ready)

    @property
    def server_pid(self) -> Optional[int]:
        return self._server_proc.pid if self._server_proc is not None else None

    @property
    def client_pid(self) -> Optional[int]:
        return self._client_proc.pid if self._client_proc is not None else None

    @property
    def last_server_summary_path(self) -> Optional[Path]:
        return self._last_server_summary_path

    @property
    def last_client_summary_path(self) -> Optional[Path]:
        return self._last_client_summary_path

    def is_server_alive(self) -> bool:
        return self._server_proc is not None and self._server_proc.poll() is None

    def is_client_alive(self) -> bool:
        return self._client_proc is not None and self._client_proc.poll() is None

    def find_crash_since(self, since: float) -> Optional[Path]:
        """Newest crash-reports/crash-*.txt newer than since (epoch seconds), or None."""
        dirs = [self.client_runtime_dir / 'crash-reports']
        if self.client_dir != self.client_runtime_dir:
            dirs.append(self.client_dir / 'crash-reports')
        newest: Optional[tuple[float, Path]] = None
        for d in dirs:
            if not d.is_dir():
                continue
            for p in d.glob('crash-*.txt'):
                try:
                    mt = p.stat().st_mtime
                except OSError:
                    continue
                if mt >= float(since) and (newest is None or mt > newest[0]):
                    newest = (mt, p)
        return newest[1] if newest else None

    def __enter__(self) -> 'DevPlatform':
        return self

    def __exit__(self, exc_type, exc, tb):
        try:
            self.cleanup()
        except Exception:
            pass
        return False

    # ----------------------------------------------------------------- runconf
    @property
    def runconf(self) -> dict[str, Any]:
        if self._runconf is None:
            self._runconf = load_runconf(self.platform, build_dir=self.build_dir)
        return self._runconf

    def reload_runconf(self) -> dict[str, Any]:
        self._runconf = None
        return self.runconf

    def runconf_path(self) -> Optional[Path]:
        for cand in runconf_candidates(self.platform, self.build_dir):
            if cand.is_file():
                return cand
        return None

    def _entry_for(self, role_key: str) -> tuple[dict[str, Any], Path]:
        entry = self.runconf.get(role_key)
        if not entry:
            if role_key == 'runServer' and not self.meta.get('supports_server', True):
                raise NotSupportedError(self.meta.get('unsupported_reason') or
                                        f'{self.platform}: runServer is unsupported')
            raise RunConfigError(f'runconf for {self.platform} has no {role_key} entry')
        # NeoGradle runconf has the real JDK executable; Forge/Fabric tasks often leave
        # executable=null, in which case the platform JDK listed in PLATFORMS is used.
        exe_raw = entry.get('executable') or ''
        if self.java_exe is not None:
            exe = self.java_exe
        elif exe_raw:
            exe = Path(exe_raw)
        else:
            exe = Path(self.meta['jdk']) / 'bin' / ('java.exe' if os.name == 'nt' else 'java')
        if not Path(exe).is_file():
            raise RunConfigError(f'{self.platform} {role_key}: Java executable not found: {exe}')
        main = entry['mainClass']
        if not main:
            raise RunConfigError(f'{self.platform} {role_key}: mainClass missing in runconf')
        if not entry['classpath']:
            raise RunConfigError(f'{self.platform} {role_key}: classpath missing in runconf')
        cp_entries = [p for p in entry['classpath'].split(os.pathsep) if p]
        missing = [p for p in cp_entries if not Path(p).exists()]
        if missing:
            raise RunConfigError(
                f'{self.platform} {role_key}: runconf classpath has {len(missing)} missing '
                f'entr{"y" if len(missing) == 1 else "ies"} (e.g. {missing[:3]}); '
                f'rebuild the module, then re-dump runconf')
        # Completeness checks for plugin task types whose launch args are built lazily
        # in exec() and are therefore missing from a naive task-property dump.
        if main == 'net.minecraftforge.launcher.Main':
            args = entry.get('args') or []
            if not args or '--main' not in args:
                raise RunConfigError(
                    f'{self.platform} {role_key}: runconf is incomplete for ForgeGradle SlimeLauncher '
                    f'(mainClass=net.minecraftforge.launcher.Main but args/jvmArgs/env/systemProperties '
                    f'are empty; the run task builds them in exec() from runs.json). '
                    f'Re-dump with ForgeGradle task internals (SlimeLauncherRunTask.getRunsJson() etc.).')
        elif main == 'net.fabricmc.devlaunchinjector.Main':
            if not any('fabric.dli.config' in a for a in (entry.get('jvmArgs') or [])):
                raise RunConfigError(
                    f'{self.platform} {role_key}: runconf is incomplete for Fabric Loom DLI '
                    f'(jvmArgs lacks -Dfabric.dli.config=... / argfile; Loom builds these in exec()). '
                    f'Re-dump with Loom AbstractRunTask internals (internalRunDir/internalJvmArgs/argFilePath).')
        for a in entry.get('jvmArgs') or []:
            if a.startswith('@') and len(a) > 1:
                ap = Path(a[1:])
                if ap.is_absolute() and not ap.exists():
                    raise RunConfigError(f'{self.platform} {role_key}: runconf @argfile missing: {ap}')
        return entry, Path(exe)

    def _repair_legacy_classpath(self, role: str, legacy_file: str,
                                 entry: dict[str, Any]) -> Optional[Path]:
        """Rewrite a stale legacyClassPath.file (old Gradle home -> current, or runconf cp).

        NeoForm's writeMinecraftClasspath{Client,Server}/classpath.txt can reference the
        previous GRADLE_USER_HOME (e.g. C:\\Users\\<user>\\.gradle) while the current
        caches live in GRADLE_USER_HOME (e.g. E:/Gradle/.gradle).  BootstrapLauncher
        then cannot find modules listed in it (v1_21_1: "Module net.jodah.typetools not
        found, required by net.neoforged.bus").  We write a repaired copy into out_dir
        and override -DlegacyClassPath.file for this launch; the repo file is untouched.
        """
        src = Path(legacy_file)
        if not src.is_file():
            return None
        lines = [ln.strip() for ln in read_text_tolerant(src).splitlines() if ln.strip()]
        if not lines:
            return None
        missing = [ln for ln in lines if not Path(ln).exists()]
        if not missing:
            return None
        homes: list[Path] = []
        env_home = os.environ.get('GRADLE_USER_HOME')
        if env_home:
            homes.append(Path(env_home))
        homes.append(Path.home() / '.gradle')
        cp_by_name: dict[str, str] = {}
        for cp in (entry.get('classpath') or '').split(os.pathsep):
            if cp:
                cp_by_name.setdefault(Path(cp).name, cp)

        def _remap(line: str) -> Optional[str]:
            lp = Path(line)
            for i, part in enumerate(lp.parts):
                if part == '.gradle':
                    suffix = lp.parts[i + 1:]
                    for home in homes:
                        cand = home.joinpath(*suffix)
                        if cand.exists():
                            return str(cand)
            alt = cp_by_name.get(lp.name)
            if alt and Path(alt).exists():
                return alt
            return None

        repaired_lines: list[str] = []
        unresolved: list[str] = []
        repaired_count = 0
        for ln in lines:
            if Path(ln).exists():
                repaired_lines.append(ln)
                continue
            alt = _remap(ln)
            if alt:
                repaired_lines.append(alt)
                repaired_count += 1
            else:
                repaired_lines.append(ln)
                unresolved.append(ln)
        if unresolved:
            raise RunConfigError(
                f'{self.platform}: legacyClassPath.file has {len(unresolved)} missing entr'
                f'{"y" if len(unresolved) == 1 else "ies"} that could not be remapped '
                f'(e.g. {unresolved[:3]}): {src}')
        self.out_dir.mkdir(parents=True, exist_ok=True)
        dst = self.out_dir / f'legacyClasspath-{role}-{self.platform}.txt'
        dst.write_text('\n'.join(repaired_lines) + '\n', encoding='utf-8')
        note = (f'repaired stale legacyClassPath.file {src.name}: {len(missing)} missing '
                f'entr{"y" if len(missing) == 1 else "ies"} remapped -> {dst}')
        if note not in self._launch_notes:
            self._launch_notes.append(note)
        log.warning(note)
        return dst

    def _compose_java_command(self, role: str, entry: dict[str, Any], exe: Path,
                              program_args: Sequence[str]) -> list[str]:
        jvm = list(entry['jvmArgs'])
        if self.meta.get('needs_preview') and '--enable-preview' not in jvm:
            jvm.append('--enable-preview')
        sysprops = dict(entry['systemProperties'])
        legacy = sysprops.get('legacyClassPath.file')
        if legacy:
            repaired = self._repair_legacy_classpath(role, legacy, entry)
            if repaired is not None:
                sysprops['legacyClassPath.file'] = str(repaired)
        for k, v in sysprops.items():
            if k:
                jvm.append(f'-D{k}={v}')
        tokens = jvm + ['-cp', entry['classpath'], entry['mainClass']] + [str(a) for a in program_args]
        argv = [str(exe)] + tokens
        if len(subprocess.list2cmdline(argv)) <= 30000:
            return argv
        # Windows command-line limit (32767) fallback: Java @argfile (JDK 9+).
        self.out_dir.mkdir(parents=True, exist_ok=True)
        argfile = self.out_dir / f'{role}-{self.platform}.argfile'
        argfile.write_text('\n'.join(_java_argfile_quote(t) for t in tokens) + '\n', encoding='utf-8')
        return [str(exe), '@' + str(argfile)]

    def _base_program_args(self, entry: dict[str, Any], runtime_dir: Path) -> list[str]:
        args = list(entry['args'])
        wd = entry.get('workingDir') or ''
        if wd:
            try:
                same = Path(wd).resolve() == runtime_dir.resolve()
            except OSError:
                same = False
            if not same:
                args = _patch_game_dir_arg(args, runtime_dir)
        return args

    # ----------------------------------------------------------- launch backend
    def _resolve_backend(self, role: str) -> str:
        """Return 'direct' (runconf java.exe) or 'gradle' (runClient/runServer fallback)."""
        mode = (self.launch_mode or 'auto').lower()
        role_key = 'runServer' if role == 'server' else 'runClient'
        if mode == 'gradle':
            return 'gradle'
        if mode == 'direct':
            self._entry_for(role_key)
            return 'direct'
        try:
            self._entry_for(role_key)
            return 'direct'
        except RunConfigError:
            return 'gradle'

    def backend_for(self, role: str) -> str:
        """Resolved launch backend ('direct' or 'gradle') for 'server' / 'client'."""
        return self._resolve_backend(role)

    def _gradlew_prefix(self) -> list[str]:
        return ['cmd', '/c', 'gradlew.bat'] if os.name == 'nt' else [str(self.root / 'gradlew')]

    def _gradle_flags(self) -> list[str]:
        return [f'-Pactive_versions={self.active}', '--max-workers=2', '--no-daemon', '--console=plain']

    def _gradle_server_command(self) -> list[str]:
        if not self.meta.get('supports_server', True):
            raise NotSupportedError(self.meta.get('unsupported_reason') or
                                    f'{self.platform}: runServer is unsupported')
        cmd = self._gradlew_prefix() + [f':{self.module}:runServer'] + self._gradle_flags()
        if self.server_dir != self.default_server_dir:
            if not self.meta.get('supports_game_dir_server'):
                raise NotSupportedError(
                    f'{self.platform}: -PgameDir is not implemented for runServer; '
                    f'use the default run dir {self.default_server_dir}')
            cmd.append(f'-PgameDir={self.server_dir}')
        return cmd

    def _gradle_client_command(self, tokens: Sequence[str], runtime_dir: Path) -> list[str]:
        cmd = self._gradlew_prefix() + [f':{self.module}:runClient'] + self._gradle_flags()
        if runtime_dir != self.default_client_dir:
            if not self.meta.get('supports_game_dir_client'):
                raise NotSupportedError(
                    f'{self.platform}: -PgameDir is not implemented for runClient; '
                    f'use the default run dir {self.default_client_dir}')
            cmd.append(f'-PgameDir={runtime_dir}')
        args_str = subprocess.list2cmdline(list(tokens)) if tokens else ''
        if args_str:
            cmd.append(f'--args={args_str}')
        return cmd

    def build_server_command(self) -> list[str]:
        """Command for runServer: direct java.exe (runconf) or the Gradle fallback."""
        if self._resolve_backend('server') == 'direct':
            entry, exe = self._entry_for('runServer')
            return self._compose_java_command('server', entry, exe,
                                              self._base_program_args(entry, self.server_dir))
        return self._gradle_server_command()

    # ------------------------------------------------------------------ config
    def _normalize_client_args(self, quick_play_args: Any, quick_play: Optional[str],
                               server_addr: Optional[str], world: Optional[str],
                               username: Optional[str]) -> tuple[str, list[str]]:
        if quick_play_args is not None and quick_play is not None:
            raise ValueError('pass either quick_play_args or quick_play, not both')
        if quick_play_args is None and quick_play is None:
            quick_play = 'multiplayer'
        if quick_play is not None:
            qp = str(quick_play).lower()
            if qp == 'multiplayer':
                tokens = ['--quickPlayMultiplayer', str(server_addr or f'127.0.0.1:{self.server_port}')]
            elif qp == 'singleplayer':
                tokens = ['--quickPlaySingleplayer', str(world or self.level_name)]
            elif qp in ('none', 'menu', 'mainmenu'):
                tokens = []
            else:
                raise ValueError(f'unknown quick_play mode: {quick_play!r}')
            if username:
                tokens += ['--username', str(username)]
            return subprocess.list2cmdline(tokens), tokens
        if isinstance(quick_play_args, str):
            raw = quick_play_args.strip()
            if username and not re.search(r'(?:^|\s)--username(?:\s|=)', raw):
                if raw:
                    raw += ' '
                raw += '--username ' + subprocess.list2cmdline([str(username)])
            return raw, _tokenize_args_string(raw)
        tokens = [str(t) for t in quick_play_args]
        if username and not any(t == '--username' or t.startswith('--username=') for t in tokens):
            tokens += ['--username', str(username)]
        return subprocess.list2cmdline(tokens), tokens

    @staticmethod
    def _quick_play_info(tokens: Sequence[str]) -> tuple[str, str, str]:
        mode, addr, world = 'none', '', ''
        i = 0
        while i < len(tokens):
            t = tokens[i]
            if t == '--quickPlayMultiplayer' and i + 1 < len(tokens):
                mode, addr = 'multiplayer', tokens[i + 1]
                i += 2
                continue
            if t.startswith('--quickPlayMultiplayer='):
                mode, addr = 'multiplayer', t.split('=', 1)[1]
                i += 1
                continue
            if t == '--quickPlaySingleplayer' and i + 1 < len(tokens):
                mode, world = 'singleplayer', tokens[i + 1]
                i += 2
                continue
            if t.startswith('--quickPlaySingleplayer='):
                mode, world = 'singleplayer', t.split('=', 1)[1]
                i += 1
                continue
            i += 1
        return mode, addr, world

    def _resolve_client_runtime_dir(self, game_dir: Any = None) -> Path:
        if game_dir is None:
            return self.client_dir
        p = Path(game_dir).expanduser()
        return p.resolve() if p.is_absolute() else (self.root / p).resolve()

    def build_client_command(self, quick_play_args: Any = None, *,
                             quick_play: Optional[str] = None,
                             server_addr: Optional[str] = None,
                             world: Optional[str] = None,
                             username: Optional[str] = DEFAULT_USERNAME,
                             game_dir: str | os.PathLike | None = None) -> list[str]:
        """Command for runClient: direct java.exe (runconf) or the Gradle fallback."""
        _args_str, tokens = self._normalize_client_args(quick_play_args, quick_play, server_addr, world, username)
        runtime_dir = self._resolve_client_runtime_dir(game_dir)
        if self._resolve_backend('client') == 'direct':
            return self._build_direct_client_command(tokens, runtime_dir)
        return self._gradle_client_command(tokens, runtime_dir)

    def _build_direct_client_command(self, tokens: Sequence[str], runtime_dir: Path) -> list[str]:
        entry, exe = self._entry_for('runClient')
        base_args = _strip_client_preset_args(self._base_program_args(entry, runtime_dir))
        return self._compose_java_command('client', entry, exe, base_args + list(tokens))

    def _direct_env(self, role_key: str) -> dict[str, str]:
        entry = self.runconf.get(role_key) or {}
        env = os.environ.copy()
        for k, v in (entry.get('env') or {}).items():
            env[str(k)] = str(v)
        # Universal LiveBridge reads CSBOX_LIVEBRIDGE_PORT from the environment.
        # Keep each platform/run isolated from other livecheck sessions (41521 is
        # the legacy 1.21.1 producer-client port and may be busy).
        env['CSBOX_LIVEBRIDGE_PORT'] = str(self.bridge_port)
        return env

    def _gradle_env(self) -> dict[str, str]:
        env = os.environ.copy()
        env['CSBOX_LIVEBRIDGE_PORT'] = str(self.bridge_port)
        return env

    def _disable_accessibility_onboarding(self) -> None:
        """Skip MC's first-launch AccessibilityOnboardingScreen (blocks --quickPlay).

        Fresh dev run dirs (common on macOS / first boot) show the narrator
        onboarding modal before any quickPlay argument is processed. options.txt
        is included in backup()/restore(), so this is fully reversible.
        """
        runtime_dir = self._client_runtime_dir or self.client_dir
        opts = runtime_dir / 'options.txt'
        try:
            text = opts.read_text(encoding='utf-8', errors='replace') if opts.is_file() else ''
        except OSError:
            return
        if re.search(r'^onboardAccessibility:false\s*$', text, flags=re.MULTILINE):
            return
        if re.search(r'^onboardAccessibility:', text, flags=re.MULTILINE):
            new_text = re.sub(r'^onboardAccessibility:.*$', 'onboardAccessibility:false', text, flags=re.MULTILINE)
        else:
            new_text = text.rstrip('\n') + '\nonboardAccessibility:false\n'
        try:
            opts.write_text(new_text, encoding='utf-8')
            self._launch_notes.append('disabled onboardAccessibility in options.txt')
        except OSError:
            pass

    # ----------------------------------------------------------- backup/restore
    def _load_manifest(self) -> Optional[dict[str, Any]]:
        p = self.backup_dir / 'manifest.json'
        if not p.is_file():
            return None
        try:
            data = json.loads(read_text_tolerant(p))
        except Exception:
            return None
        if not isinstance(data, dict) or data.get('version') != 1:
            return None
        if data.get('platform') != self.platform:
            return None
        return data

    def _backup_roles(self) -> list[tuple[str, Path]]:
        if self.shared_run_dir:
            return [('shared', self.client_dir)]
        return [('client', self.client_dir), ('server', self.server_dir)]

    def _world_candidates(self, role: str) -> list[str]:
        rels: list[str] = []
        if role in ('server', 'shared'):
            rels.append(self.level_name)
        if role in ('client', 'shared'):
            rels.append(f'saves/{self.level_name}')
        return rels

    def backup(self, *, force: bool = False, include_world: bool = False) -> dict[str, Any]:
        """Snapshot mods/, config/csbox/, server.properties, eula.txt (idempotent).

        Default location (platform with client_dir != server_dir):
            build/livecheck/dev-backups/<platform>/
                manifest.json
                client/{mods,config/csbox,server.properties,eula.txt,...}
                server/{mods,config/csbox,server.properties,eula.txt,...}
        Shared run dirs store a single 'shared' role.  Existing snapshots are
        returned as-is (idempotent); pass force=True to rebuild one.  Worlds are
        only included when include_world=True.
        """
        existing = self._load_manifest()
        if existing is not None and not force:
            self._backup_manifest = existing
            return existing
        tmp = self.backup_dir.parent / f'.{self.backup_dir.name}.tmp-{os.getpid()}-{int(time.time() * 1000)}'
        if tmp.exists() or tmp.is_symlink():
            _remove_tree(tmp)
        tmp.mkdir(parents=True, exist_ok=True)
        try:
            manifest: dict[str, Any] = {
                'version': 1,
                'platform': self.platform,
                'module': self.module,
                'created_at': _iso_now(),
                'client_dir': str(self.client_dir),
                'server_dir': str(self.server_dir),
                'shared_run_dir': self.shared_run_dir,
                'level_name': self.level_name,
                'include_world': bool(include_world),
                'roles': {},
            }
            for role, target in self._backup_roles():
                role_dir = tmp / role
                role_dir.mkdir(parents=True, exist_ok=True)
                info: dict[str, Any] = {
                    'path': str(target),
                    'target_existed': target.exists(),
                    'items': {},
                    'worlds': [],
                }
                for item in ('mods', 'config/csbox', 'server.properties', 'eula.txt', 'options.txt'):
                    src = target / item
                    existed = src.exists() or src.is_symlink()
                    info['items'][item] = {'existed': existed}
                    if existed:
                        _copy_item(src, role_dir / item)
                if include_world:
                    for rel in self._world_candidates(role):
                        src = target / rel
                        existed = src.exists()
                        info['worlds'].append({'relpath': rel, 'existed': existed})
                        if existed:
                            _copy_item(src, role_dir / 'worlds' / rel)
                manifest['roles'][role] = info
            _write_json(tmp / 'manifest.json', manifest)
            if self.backup_dir.exists():
                _move_aside(self.backup_dir, BACKUP_ROOT)
            installed = False
            last_exc: Optional[BaseException] = None
            for attempt in range(6):
                try:
                    os.replace(tmp, self.backup_dir)
                    installed = True
                    break
                except OSError as exc:
                    last_exc = exc
                    time.sleep(0.4 * (attempt + 1))
            if not installed:
                # Directory rename can transiently fail on Windows (AV/indexer holds the new
                # dir for a moment: WinError 5).  Fall back to copying the finished snapshot.
                log.warning('backup rename failed (%s); copying %s -> %s', last_exc, tmp, self.backup_dir)
                if self.backup_dir.exists():
                    _remove_tree(self.backup_dir)
                shutil.copytree(tmp, self.backup_dir)
                _remove_tree(tmp)
            self._backup_manifest = manifest
            return manifest
        finally:
            if tmp.exists():
                try:
                    _remove_tree(tmp)
                except Exception:
                    pass

    def _ensure_backup(self) -> Optional[dict[str, Any]]:
        existing = self._load_manifest()
        if existing is not None:
            self._backup_manifest = existing
            return existing
        if not getattr(self, 'auto_backup', True):
            return None
        return self.backup()

    def restore(self, *, include_world: Optional[bool] = None) -> bool:
        """Restore the run directories from the backup (idempotent; no-op without one)."""
        manifest = self._load_manifest()
        if manifest is None:
            return False
        if self.is_server_alive() or self.is_client_alive():
            raise DevPlatformError('cannot restore backups while server/client processes are running; stop them first')
        if include_world is None:
            include_world = bool(manifest.get('include_world'))
        for role, info in (manifest.get('roles') or {}).items():
            target = Path(info.get('path') or '')
            if not str(target):
                continue
            target_existed = bool(info.get('target_existed', True))
            if not target_existed:
                if target.exists() or target.is_symlink():
                    _remove_tree(target)
                continue
            target.mkdir(parents=True, exist_ok=True)
            role_dir = self.backup_dir / role
            for item in ('mods', 'config/csbox', 'server.properties', 'eula.txt', 'options.txt'):
                item_info = (info.get('items') or {}).get(item) or {}
                dst = target / item
                _move_aside(dst, self.backup_dir)
                if item_info.get('existed'):
                    src = role_dir / item
                    if not (src.exists() or src.is_symlink()):
                        raise DevPlatformError(f'backup entry missing: {src}')
                    _copy_item(src, dst)
            if include_world:
                for w in info.get('worlds') or []:
                    rel = str(w.get('relpath') or '')
                    if not rel:
                        continue
                    dst = target / rel
                    _move_aside(dst, self.backup_dir)
                    if w.get('existed'):
                        src = role_dir / 'worlds' / rel
                        if src.exists():
                            _copy_item(src, dst)
        return True

    def list_original_mods(self, side: str = 'both', *, jars_only: bool = True) -> list[Path]:
        """Original mod files from the backup, ready for the caller to pick from."""
        if side not in ('both', 'client', 'server'):
            raise ValueError("side must be 'both', 'client' or 'server'")
        manifest = self._load_manifest()
        if manifest is None:
            manifest = self.backup()
        roles = list((manifest.get('roles') or {}).keys())
        if 'shared' in roles:
            selected = ['shared']
        else:
            selected = ['client', 'server'] if side == 'both' else [side]
        found: dict[str, Path] = {}
        for role in selected:
            mods_dir = self.backup_dir / role / 'mods'
            if not mods_dir.is_dir():
                continue
            for p in sorted(mods_dir.iterdir()):
                if not p.is_file():
                    continue
                if jars_only and not p.name.lower().endswith('.jar'):
                    continue
                found.setdefault(p.name, p)
        return [found[n] for n in sorted(found)]

    # ------------------------------------------------------------------- mods
    def _mods_targets(self, side: str) -> list[Path]:
        if side not in ('both', 'client', 'server'):
            raise ValueError("side must be 'both', 'client' or 'server'")
        raw: list[Path] = []
        if side in ('both', 'client'):
            raw.append(self.client_dir / 'mods')
        if side in ('both', 'server'):
            raw.append(self.server_dir / 'mods')
        out: list[Path] = []
        seen: set[str] = set()
        for t in raw:
            key = str(t.resolve())
            if key not in seen:
                seen.add(key)
                out.append(t)
        return out

    def install_mods(self, jars: Any, *, side: str = 'both') -> list[str]:
        """Replace mods/ with exactly the given jars on the requested side(s).

        jar list must be complete (cloth-config etc. are not added implicitly).
        On shared run dirs client/server share one mods/ directory; side='both'
        touches it once.  Returns the installed file names.
        """
        paths = _coerce_paths(jars, self.root)
        for p in paths:
            if not p.is_file():
                raise FileNotFoundError(f'mod jar missing: {p}')
        by_name: dict[str, Path] = {}
        for p in paths:
            if p.name in by_name:
                raise ValueError(f'duplicate mod file names: {p.name}')
            by_name[p.name] = p
        targets = self._mods_targets(side)
        self._ensure_backup()
        for mods_dir in targets:
            _remove_path(mods_dir)
            mods_dir.mkdir(parents=True, exist_ok=True)
            for p in paths:
                shutil.copy2(p, mods_dir / p.name)
        return sorted(by_name)

    def install_mods_split(self, client_jars: Any = None, server_jars: Any = None) -> dict[str, list[str]]:
        """Stage separate client/server mod sets; on shared run dirs installs their union."""
        client_list = _coerce_paths(client_jars, self.root)
        server_list = _coerce_paths(server_jars, self.root)
        if self.shared_run_dir:
            merged: dict[str, Path] = {}
            for p in client_list + server_list:
                if not p.is_file():
                    raise FileNotFoundError(f'mod jar missing: {p}')
                prev = merged.get(p.name)
                if prev is not None and prev.resolve() != p.resolve():
                    raise ValueError(f'client/server mod name collision with different files: {p.name}')
                merged[p.name] = p
            return {'shared': self.install_mods(list(merged.values()), side='both')}
        result: dict[str, list[str]] = {}
        if client_jars is not None:
            result['client'] = self.install_mods(client_list, side='client')
        if server_jars is not None:
            result['server'] = self.install_mods(server_list, side='server')
        return result

    # ----------------------------------------------------------------- config
    def _resolve_fixtures_dir(self, fixtures_dir: Any) -> Path:
        if fixtures_dir is None:
            return self.fixtures_dir
        p = Path(fixtures_dir).expanduser()
        if p.is_absolute():
            return p
        for cand in (HERE / p, self.root / p, self.fixtures_dir / p):
            if cand.is_dir():
                return cand.resolve()
        return p.resolve()

    def _config_targets(self, selector: Any) -> list[Path]:
        if isinstance(selector, str) and selector in ('client', 'server', 'both'):
            if selector == 'client':
                return [self.client_config_dir]
            if selector == 'server':
                return [self.server_config_dir]
            out: list[Path] = []
            seen: set[str] = set()
            for t in (self.client_config_dir, self.server_config_dir):
                k = str(t.resolve())
                if k not in seen:
                    seen.add(k)
                    out.append(t)
            return out
        p = Path(selector).expanduser()
        return [p.resolve() if p.is_absolute() else (self.root / p).resolve()]

    def write_config(self, config_dir: Any, files: Mapping[str, Any]) -> list[Path]:
        """Write fixture/custom files into a config/csbox directory.

        config_dir: 'client' / 'server' / 'both' aliases, or a directory path.
        files: mapping name -> content.  dict/list/number/bool/None are JSON
        encoded (indent=2); str is written verbatim; bytes verbatim; Path copied.
        A bare name with JSON content gets a .json suffix.  Subdirectories such
        as 'text/x.json' are allowed; escaping the config dir is rejected.
        """
        if not isinstance(files, collections.abc.Mapping):
            raise TypeError('files must be a mapping of name -> content')
        targets = self._config_targets(config_dir)
        self._ensure_backup()
        written: list[Path] = []
        for cfg_dir in targets:
            cfg_dir.mkdir(parents=True, exist_ok=True)
            for raw_name, content in files.items():
                name = str(raw_name).replace('\\', '/').strip('/')
                parts = [pt for pt in name.split('/') if pt]
                if (not parts or any(pt == '..' for pt in parts)
                        or any(':' in pt for pt in parts)):
                    raise ValueError(f'invalid config file name: {raw_name!r}')
                if Path(name).suffix == '' and not isinstance(content, (str, bytes, bytearray, Path)):
                    name += '.json'
                dst = cfg_dir.joinpath(*name.split('/'))
                dst.parent.mkdir(parents=True, exist_ok=True)
                if isinstance(content, Path):
                    shutil.copy2(content, dst)
                elif isinstance(content, (bytes, bytearray)):
                    dst.write_bytes(bytes(content))
                elif isinstance(content, str):
                    dst.write_text(content, encoding='utf-8')
                else:
                    dst.write_text(json.dumps(content, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
                written.append(dst)
        return written

    def install_config(self, fixtures_dir: Any = None, mode: str = 'boot', *,
                       client: bool = True, server: bool = True) -> dict[str, list[str]]:
        """Stage fixtures from fixtures_dir into config/csbox.

        mode='boot': copy *.json + text/ to the selected side(s).
        mode='sync': server side gets full fixtures; client side gets sync decoys
            (client-only/*, a stale same-named lc_sync.json, _prices.json apple=999).
        Shared run dir + mode='sync' + client+server cannot host both views and
        raises ValueError; pass client=False (full server fixtures) or build the
        DevPlatform with an isolated client_dir.
        """
        mode = str(mode).lower()
        if mode not in ('boot', 'sync'):
            raise ValueError("mode must be 'boot' or 'sync'")
        if not client and not server:
            return {}
        fx = self._resolve_fixtures_dir(fixtures_dir)
        if not fx.is_dir():
            raise FileNotFoundError(f'fixtures directory not found: {fx}')
        self._ensure_backup()
        targets: list[tuple[str, Path, bool]] = []
        if self.shared_run_dir:
            if mode == 'sync' and client and server:
                raise ValueError(
                    'shared run dir (client_dir == server_dir): sync mode cannot install both '
                    'server fixtures and client-only decoys; pass client=False for server fixtures, '
                    'or use an isolated client_dir override (-PgameDir-free direct launch) for the client')
            decoy = (mode == 'sync') and client and not server
            targets = [('shared', self.client_dir, decoy)]
        else:
            if client:
                targets.append(('client', self.client_dir, mode == 'sync'))
            if server:
                targets.append(('server', self.server_dir, False))
        result: dict[str, list[str]] = {}
        for label, game_dir, decoy in targets:
            cfg = game_dir / 'config' / 'csbox'
            if decoy:
                _install_sync_decoys(fx, cfg)
            else:
                _install_full_fixtures(fx, cfg)
            result[label] = _tree_files(cfg)
        return result

    # --------------------------------------------------------------- server cfg
    def configure_server(self, port: Optional[int] = None,
                         rcon_port: Optional[int] = None,
                         rcon_password: Optional[str] = None,
                         level_name: Optional[str] = None,
                         online_mode: Optional[bool] = None) -> dict[str, Any]:
        """Patch server.properties (create if missing) for LiveCheck + accept eula.

        Defaults: port=25565, rcon_port=25576, rcon_password='csboxdev',
        level_name='livecheck_world', online_mode=False.  Unknown keys/lines are
        preserved; enable-rcon=true and broadcast-rcon-to-ops=false are enforced.
        """
        port = int(self.server_port if port is None else port)
        rcon_port = int(self.rcon_port if rcon_port is None else rcon_port)
        rcon_password = str(self.rcon_password if rcon_password is None else rcon_password)
        level_name = str(self.level_name if level_name is None else level_name)
        online_mode = bool(self.online_mode if online_mode is None else online_mode)
        if not (1 <= port <= 65535) or not (1 <= rcon_port <= 65535):
            raise ValueError(f'invalid ports: server={port}, rcon={rcon_port}')
        if port == rcon_port:
            raise ValueError(f'server port and rcon port must differ (both {port})')
        if not rcon_password or any(ch in rcon_password for ch in '\r\n'):
            raise ValueError('rcon_password must be a non-empty single-line value')
        if not level_name or '/' in level_name or '\\' in level_name or '..' in level_name:
            raise ValueError(f'invalid level_name: {level_name!r}')
        self._ensure_backup()
        self.server_dir.mkdir(parents=True, exist_ok=True)
        props_path = self.server_properties_path
        created = not props_path.is_file()
        original = (read_text_tolerant(props_path) if not created
                    else _fresh_server_properties(port, rcon_port, rcon_password, level_name, online_mode))
        updates = {
            'server-port': str(port),
            'enable-rcon': 'true',
            'rcon.port': str(rcon_port),
            'rcon.password': rcon_password,
            'broadcast-rcon-to-ops': 'false',
            'level-name': level_name,
            'online-mode': 'true' if online_mode else 'false',
        }
        props_path.write_text(_update_properties_text(original, updates), encoding='utf-8')
        eula_path = _ensure_eula_accepted(self.server_dir)
        self.server_port = port
        self.rcon_port = rcon_port
        self.rcon_password = rcon_password
        self.level_name = level_name
        self.online_mode = online_mode
        return {'path': str(props_path), 'created': created, 'values': updates,
                'eula_path': str(eula_path)}

    def _validate_server_properties_for_launch(self) -> None:
        props_path = self.server_properties_path
        if not props_path.is_file():
            raise DevPlatformError(
                f'{self.platform}: {props_path} is missing; call configure_server() first')
        props = read_properties(props_path)
        expected = {
            'enable-rcon': 'true',
            'rcon.port': str(self.rcon_port),
            'rcon.password': self.rcon_password,
            'server-port': str(self.server_port),
            'level-name': self.level_name,
        }
        problems = []
        for key, want in expected.items():
            got = props.get(key)
            if got != want:
                problems.append(f'{key}={got!r} (expected {want!r})')
        if not _eula_accepted(self.server_dir):
            problems.append('eula.txt does not contain eula=true')
        if problems:
            raise DevPlatformError(
                f'{self.platform}: server run dir is not configured for LiveCheck: '
                + '; '.join(problems) + '. Call configure_server() first.')

    # -------------------------------------------------------------------- rcon
    def rcon_ready(self, timeout: float = 2.0) -> bool:
        return _rcon_ping('127.0.0.1', self.rcon_port, self.rcon_password, timeout=timeout)

    def rcon(self, cmd: str, timeout: float = 20.0) -> str:
        """Run a console command over RCON; returns the response text."""
        line = str(cmd).strip()
        if line.startswith('/'):
            line = line[1:]
        return rcon_command('127.0.0.1', self.rcon_port, self.rcon_password, line, timeout=timeout)

    # ------------------------------------------------------------------- logs
    def read_client_log(self, source: str = 'stdout') -> str:
        """Read the captured client stdout log, run/logs/latest.log, or both."""
        if source in ('stdout', 'run', 'log'):
            return read_text_tolerant(self.client_log_path)
        if source == 'latest':
            return read_text_tolerant(self.client_latest_log_path)
        if source == 'both':
            return (read_text_tolerant(self.client_log_path) + '\n--- latest.log ---\n'
                    + read_text_tolerant(self.client_latest_log_path))
        raise ValueError("source must be 'stdout', 'latest' or 'both'")

    def read_server_log(self, source: str = 'stdout') -> str:
        """Read the captured server stdout log, run/logs/latest.log, or both."""
        if source in ('stdout', 'run', 'log'):
            return read_text_tolerant(self.server_log_path)
        if source == 'latest':
            return read_text_tolerant(self.server_latest_log_path)
        if source == 'both':
            return (read_text_tolerant(self.server_log_path) + '\n--- latest.log ---\n'
                    + read_text_tolerant(self.server_latest_log_path))
        raise ValueError("source must be 'stdout', 'latest' or 'both'")

    def _tail_text(self, path: Path, lines: int = 16) -> str:
        text = strip_ansi(read_text_tolerant(path))
        rows = [ln for ln in text.splitlines() if ln.strip()]
        return '\n'.join(rows[-int(lines):])[-4000:]

    def _tail_snippet(self, text: str, lines: int = 12, limit: int = 1500) -> str:
        rows = [ln for ln in strip_ansi(text or '').splitlines() if ln.strip()]
        if not rows:
            return ''
        joined = ' | '.join(rows[-int(lines):])
        return '\nlast log: ' + joined[-int(limit):]

    def _write_summary(self, role: str, payload: Mapping[str, Any]) -> Path:
        self.out_dir.mkdir(parents=True, exist_ok=True)
        path = self.out_dir / f'{role}-{self.platform}-summary.json'
        base: dict[str, Any] = {
            'platform': self.platform, 'module': self.module, 'role': role,
            'run_id': self.run_id, 'written_at': _iso_now(),
        }
        base.update(dict(payload))
        _write_json(path, base)
        return path

    def _snapshot_latest(self, role: str) -> Optional[Path]:
        if role == 'server':
            latest = self.server_latest_log_path
            dst = self.out_dir / f'server-{self.platform}-latest.log'
        else:
            latest = self.client_latest_log_path
            dst = self.out_dir / f'client-{self.platform}-latest.log'
        try:
            if latest.is_file():
                self.out_dir.mkdir(parents=True, exist_ok=True)
                shutil.copy2(latest, dst)
                return dst
        except OSError:
            pass
        return None

    def _archive_latest_log(self, latest: Path, role: str) -> int:
        """Archive+remove stale run/logs/latest.log; return a skip offset if removal fails."""
        if not latest.is_file():
            return 0
        try:
            self.out_dir.mkdir(parents=True, exist_ok=True)
            dst = self.out_dir / f'{role}-{self.platform}-prev-latest.log'
            shutil.copy2(latest, dst)
            latest.unlink()
            return 0
        except OSError as exc:
            log.warning('could not archive %s: %s', latest, exc)
            try:
                return latest.stat().st_size
            except OSError:
                return 0

    def _close_log_handle(self, role: str, *, exit_code: Optional[int], forced: bool, reason: str) -> None:
        f = self._server_log_f if role == 'server' else self._client_log_f
        if f is None:
            return
        try:
            footer = f'\n=== {role} run ended rc={exit_code} forced={bool(forced)} reason={reason} @ {_iso_now()} ===\n'
            f.write(footer.encode('utf-8'))
            f.flush()
            f.close()
        except Exception:
            pass
        if role == 'server':
            self._server_log_f = None
        else:
            self._client_log_f = None

    # --------------------------------------------------------------- processes
    def _check_conflict_locked(self, role: str) -> None:
        for pid, rec in list(_OWNED_PROCS.items()):
            proc = rec.get('proc')
            if proc is None or proc.poll() is not None:
                _OWNED_PROCS.pop(pid, None)
                continue
            if rec.get('platform') != self.platform:
                raise DevPlatformError(
                    f'cannot start {role} for {self.platform}: {rec.get("platform")} '
                    f'{rec.get("role")} is still running (pid {pid}); only one platform may be active')
            if rec.get('role') == role:
                raise DevPlatformError(f'{self.platform}: {role} is already running (pid {pid})')

    def _launch_process(self, role: str, cmd: list[str], cwd_dir: Path, env: dict[str, str]):
        self.out_dir.mkdir(parents=True, exist_ok=True)
        cwd_dir.mkdir(parents=True, exist_ok=True)
        log_path = self._server_log_path if role == 'server' else self._client_log_path
        log_path.parent.mkdir(parents=True, exist_ok=True)
        offset = log_path.stat().st_size if log_path.exists() else 0
        f = open(log_path, 'ab')
        shown_cmd = subprocess.list2cmdline(cmd)
        if len(shown_cmd) > 4000:
            shown_cmd = shown_cmd[:4000] + ' ... <truncated>'
        header = (f'\n=== CS2-Box LiveCheck {role} run | {_iso_now()} | platform={self.platform} ===\n'
                  f'=== cwd={cwd_dir} ===\n'
                  f'=== command: {shown_cmd} ===\n\n')
        f.write(header.encode('utf-8'))
        f.flush()
        kwargs: dict[str, Any] = {
            'cwd': str(cwd_dir), 'stdin': subprocess.DEVNULL,
            'stdout': f, 'stderr': subprocess.STDOUT, 'env': env,
        }
        if os.name == 'nt':
            kwargs['creationflags'] = (getattr(subprocess, 'CREATE_NO_WINDOW', 0)
                                       | getattr(subprocess, 'CREATE_NEW_PROCESS_GROUP', 0))
        else:
            kwargs['start_new_session'] = True
        with _ACTIVE_LOCK:
            self._check_conflict_locked(role)
            try:
                proc = subprocess.Popen(cmd, **kwargs)
            except Exception as exc:
                try:
                    f.write(f'\n=== spawn failed: {type(exc).__name__}: {exc} ===\n'.encode('utf-8'))
                    f.close()
                except Exception:
                    pass
                raise
            _OWNED_PROCS[proc.pid] = {
                'platform': self.platform, 'role': role, 'proc': proc,
                'started_at': _iso_now(), 'cmd': cmd,
            }
        return proc, f, offset

    @staticmethod
    def _forget_owned(role: str, proc: Optional[subprocess.Popen]) -> None:
        if proc is None:
            return
        with _ACTIVE_LOCK:
            rec = _OWNED_PROCS.get(proc.pid)
            if rec is not None and rec.get('proc') is proc:
                _OWNED_PROCS.pop(proc.pid, None)

    def _kill_owned_proc(self, role: str) -> list[int]:
        proc = self._server_proc if role == 'server' else self._client_proc
        if proc is None:
            return []
        return _kill_process_tree(proc.pid, proc=proc, label=f'{self.platform}:{role}')

    def _finalize_server(self, *, exit_code: Optional[int], forced: bool,
                         error: Optional[str] = None, reason: str = 'stop') -> Path:
        proc = self._server_proc
        self._server_ready = False
        self._close_log_handle('server', exit_code=exit_code, forced=forced, reason=reason)
        snap = self._snapshot_latest('server')
        tail = self._tail_text(self._server_log_path, 18)
        payload = {
            'command': self._server_command,
            'server_dir': str(self.server_dir), 'server_port': self.server_port,
            'rcon_port': self.rcon_port, 'level_name': self.level_name,
            'pid': proc.pid if proc is not None else None,
            'started_at': self._server_started_at, 'ready_at': self._server_ready_at,
            'stopped_at': _iso_now(), 'exit_code': exit_code, 'forced': bool(forced),
            'reason': reason, 'error': error,
            'ready_info': dict(self._server_ready_info or {}),
            'log_path': str(self._server_log_path),
            'latest_log_path': str(self.server_latest_log_path),
            'latest_snapshot': str(snap) if snap else None,
            'log_tail': tail,
        }
        summary = self._write_summary('server', payload)
        self._forget_owned('server', proc)
        self._server_proc = None
        self._server_log_f = None
        self._last_server_exit_code = exit_code
        self._last_server_summary_path = summary
        return summary

    def _finalize_client(self, *, exit_code: Optional[int], forced: bool,
                         error: Optional[str] = None, reason: str = 'stop',
                         bridge_stop: Optional[dict[str, Any]] = None) -> Path:
        proc = self._client_proc
        self._client_ready = False
        self._close_log_handle('client', exit_code=exit_code, forced=forced, reason=reason)
        snap = self._snapshot_latest('client')
        tail = self._tail_text(self._client_log_path, 18)
        info = self._client_ready_info or {}
        payload = {
            'command': self._client_command,
            'client_dir': str(self.client_dir), 'runtime_dir': str(self.client_runtime_dir),
            'mode': info.get('mode'), 'username': info.get('username'),
            'server_addr': info.get('server_addr'), 'world': info.get('world'),
            'server_owned': info.get('server_owned'),
            'pid': proc.pid if proc is not None else None,
            'started_at': self._client_started_at, 'ready_at': self._client_ready_at,
            'stopped_at': _iso_now(), 'exit_code': exit_code, 'forced': bool(forced),
            'reason': reason, 'error': error, 'bridge_stop': bridge_stop,
            'ready_info': dict(info),
            'log_path': str(self._client_log_path),
            'latest_log_path': str(self.client_latest_log_path),
            'latest_snapshot': str(snap) if snap else None,
            'log_tail': tail,
        }
        summary = self._write_summary('client', payload)
        self._forget_owned('client', proc)
        self._client_proc = None
        self._client_log_f = None
        self._last_client_exit_code = exit_code
        self._last_client_summary_path = summary
        return summary

    def _fail_server(self, message: str, *, kill: bool = True, reason: str = 'start-failed'):
        err = ServerStartError(message)
        if kill and self._server_proc is not None and self._server_proc.poll() is None:
            self._kill_owned_proc('server')
        rc = self._server_proc.poll() if self._server_proc is not None else None
        self._finalize_server(exit_code=rc, forced=bool(kill), error=message, reason=reason)
        raise err

    def _fail_client(self, message: str, *, kill: bool = True, reason: str = 'start-failed',
                     bridge_stop: Optional[dict[str, Any]] = None):
        err = ClientStartError(message)
        if kill and self._client_proc is not None and self._client_proc.poll() is None:
            self._kill_owned_proc('client')
        rc = self._client_proc.poll() if self._client_proc is not None else None
        self._finalize_client(exit_code=rc, forced=bool(kill), error=message, reason=reason,
                              bridge_stop=bridge_stop)
        raise err

    # ------------------------------------------------------------- start/stop
    def start_server(self, timeout: float = 300.0, *, require_csbox: bool = False,
                     check_concurrency: Optional[bool] = None,
                     daemon_window: float = DEFAULT_DAEMON_WINDOW,
                     source_window: float = DEFAULT_SOURCE_WINDOW) -> dict[str, Any]:
        """Launch runServer (direct java.exe from runconf, or Gradle fallback), wait for Done + RCON."""
        if not self.meta.get('supports_server', True):
            raise NotSupportedError(self.meta.get('unsupported_reason') or
                                    f'{self.platform}: runServer is unsupported')
        if self.is_server_alive():
            raise DevPlatformError(f'{self.platform}: server is already running (pid {self._server_proc.pid})')
        if self.is_client_alive():
            raise DevPlatformError(f'{self.platform}: client is already running; stop the client before (re)starting the server')
        self._ensure_backup()
        self._validate_server_properties_for_launch()
        if port_open(self.server_port):
            raise DevPlatformError(f'{self.platform}: TCP port {self.server_port} is already in use')
        if port_open(self.rcon_port):
            raise DevPlatformError(f'{self.platform}: RCON port {self.rcon_port} is already in use')
        backend = self._resolve_backend('server')
        cmd = self.build_server_command()
        check = self.check_concurrency if check_concurrency is None else bool(check_concurrency)
        if check is None:
            check = (backend == 'gradle')
        if check:
            probe = probe_build_safe(ignore_own=True, daemon_window=daemon_window, source_window=source_window)
            if not probe.safe:
                raise BuildBusyError('refusing to start server: ' + '; '.join(probe.reasons), probe)
        self._server_command = cmd
        self._server_started_at = _iso_now()
        self._server_ready_at = None
        self._server_ready_info = {}
        self._server_ready = False
        cwd_dir = self.server_dir if backend == 'direct' else self.root
        env = self._direct_env('runServer') if backend == 'direct' else self._gradle_env()
        latest_baseline = self._archive_latest_log(self.server_latest_log_path, 'server')
        t0 = time.monotonic()
        try:
            proc, f, offset = self._launch_process('server', cmd, cwd_dir, env)
        except Exception:
            self._server_started_at = None
            raise
        self._server_proc = proc
        self._server_log_f = f
        self._server_log_offset = offset
        deadline = t0 + max(float(timeout), 0.1)
        done_line: Optional[str] = None
        csbox_line: Optional[str] = None
        rcon_ok = False
        try:
            while True:
                rc = proc.poll()
                stdout_text = _read_log_delta(self._server_log_path, offset)
                latest_text = _read_log_delta(self.server_latest_log_path, latest_baseline)
                combined = stdout_text + '\n' + latest_text
                if done_line is None:
                    m = DONE_RE.search(combined)
                    if m:
                        done_line = m.group(0).strip()
                if csbox_line is None:
                    m = CSBOX_RE.search(combined)
                    if m:
                        csbox_line = m.group(0).strip()
                if rc is not None:
                    time.sleep(0.1)
                    stdout_text = _read_log_delta(self._server_log_path, offset)
                    msg = (f'{self.platform}: runServer process exited (code {rc}) before ready '
                           f'(done={"yes" if done_line else "no"}, csbox={"yes" if csbox_line else "no"}, '
                           f'rcon_ready={rcon_ok})' + self._tail_snippet(stdout_text))
                    self._fail_server(msg, kill=False, reason='start-failed')
                rcon_ok = self.rcon_ready(timeout=2.0)
                if rcon_ok and (csbox_line is not None or not require_csbox):
                    break
                if time.monotonic() >= deadline:
                    msg = (f'{self.platform}: server not ready within {timeout:.0f}s '
                           f'(done={"yes" if done_line else "no"}, csbox={"yes" if csbox_line else "no"}, '
                           f'rcon_ready={rcon_ok})' + self._tail_snippet(stdout_text))
                    self._fail_server(msg, kill=True, reason='start-timeout')
                time.sleep(0.5)
        except ServerStartError:
            raise
        except Exception as exc:
            self._fail_server(
                f'{self.platform}: unexpected error while waiting for server: {type(exc).__name__}: {exc}',
                kill=True, reason='start-error')
        elapsed = time.monotonic() - t0
        ready_at = _iso_now()
        ready_info = {
            'platform': self.platform, 'module': self.module, 'role': 'server', 'pid': proc.pid,
            'backend': backend,
            'started_at': self._server_started_at, 'ready_at': ready_at,
            'elapsed_seconds': round(elapsed, 2),
            'done_line': done_line, 'csbox_line': csbox_line, 'rcon_ready': bool(rcon_ok),
            'rcon_port': self.rcon_port, 'server_port': self.server_port, 'level_name': self.level_name,
            'log_path': str(self._server_log_path), 'latest_log_path': str(self.server_latest_log_path),
            'command': cmd, 'notes': list(self._launch_notes),
        }
        self._server_ready = True
        self._server_ready_at = ready_at
        self._server_ready_info = ready_info
        log.info('%s: server ready in %.1fs (pid %s)', self.platform, elapsed, proc.pid)
        return ready_info

    def _poll_bridge_health(self) -> dict[str, Any]:
        port = self.bridge_port
        if not port_open(port, timeout=0.2):
            return {'up': False, 'in_world': False}
        data = _http_json(f'http://127.0.0.1:{port}/health', timeout=1.0)
        if data is None:
            return {'up': True, 'in_world': False}
        screen = str(data.get('screen_class') or '')
        # NeoForge 26.x shows LoadingErrorScreen for warning-only load issues
        # (e.g. third-party @OnlyIn warnings). It must be dismissed by clicking
        # its Continue button once before quick-play can enter the world.
        if screen.endswith('LoadingErrorScreen'):
            st = _http_json(f'http://127.0.0.1:{port}/state', timeout=5.0)
            if st:
                w = int(st.get('guiWidth') or st.get('screen_width') or 0)
                h = int(st.get('guiHeight') or st.get('screen_height') or 0)
                if w > 0 and h > 0:
                    # LoadingErrorScreen.init: continue = (50, h-24, w/2-55, 20)
                    cx = 50 + max(1, (w // 2 - 55)) // 2
                    cy = h - 24 + 10
                    _http_json(f'http://127.0.0.1:{port}/action', method='POST',
                               payload={'action': 'click', 'x': cx, 'y': cy, 'button': 0}, timeout=3.0)
                    time.sleep(0.3)
        state = _http_json(f'http://127.0.0.1:{port}/state', timeout=5.0)
        in_world = _bridge_says_in_world(state if state is not None else data)
        return {'up': True, 'in_world': in_world, 'screen': screen}

    def _bridge_click(self, x: int, y: int) -> None:
        _http_json(f'http://127.0.0.1:{self.bridge_port}/action', method='POST',
                   payload={'action': 'click', 'x': int(x), 'y': int(y), 'button': 0}, timeout=5.0)

    @staticmethod
    def _menu_nav_click(screen: str, w: int, h: int,
                        stage: Optional[str]) -> Optional[tuple[str, int, int]]:
        """Clicks for Forge's TitleScreen -> SelectWorldScreen -> Play navigation.

        Verified on Forge 1.20.1 with gui 427x240: Singleplayer (213,118),
        first world row (213,66), Play (134,198).
        """
        if screen.endswith('TitleScreen'):
            return 'singleplayer', w // 2, h // 4 + 58
        if screen.endswith('SelectWorldScreen'):
            if stage in (None, 'title_clicked', 'play_clicked'):
                return 'world_row', w // 2, h // 4 + 6
            if stage == 'row_clicked':
                return 'play', w // 2 - 154 + 75, h - 52 + 10
        return None

    def _maybe_navigate_singleplayer(self) -> Optional[str]:
        """Forge ignores --quickPlaySingleplayer; click through the title/world menus.

        Only used by start_client for the Gradle fallback backend in singleplayer mode
        (Forge 1.20.1/1.18.2 and forge_26.x if quickplay is ignored there too).  All
        coordinates derive from bridge /state guiWidth/guiHeight.
        """
        if not port_open(self.bridge_port, timeout=0.2):
            return None
        now = time.monotonic()
        if now - self._menu_nav_last < 0.9:
            return None
        st = _http_json(f'http://127.0.0.1:{self.bridge_port}/state', timeout=5.0)
        if not isinstance(st, dict):
            return None
        screen = str(st.get('screen_class') or '')
        try:
            w = int(st.get('guiWidth') or st.get('screen_width') or 0)
            h = int(st.get('guiHeight') or st.get('screen_height') or 0)
        except (TypeError, ValueError):
            w = h = 0
        if w <= 0 or h <= 0:
            return screen
        target = self._menu_nav_click(screen, w, h, self._menu_nav_stage)
        if target is None:
            return screen
        step, x, y = target
        self._bridge_click(x, y)
        self._menu_nav_last = now
        if step == 'singleplayer':
            self._menu_nav_stage = 'title_clicked'
            msg = f'TitleScreen {w}x{h}: clicked Singleplayer ({x},{y})'
        elif step == 'world_row':
            self._menu_nav_stage = 'row_clicked'
            msg = f'SelectWorldScreen {w}x{h}: clicked first world row ({x},{y})'
        else:
            self._menu_nav_stage = 'play_clicked'
            msg = f'SelectWorldScreen {w}x{h}: clicked Play ({x},{y})'
        if len(self._menu_nav_log) < 20:
            self._menu_nav_log.append(msg)
        log.info('%s: menu navigation %s', self.platform, msg)
        return screen

    def start_client(self, quick_play_args: Any = None, timeout: float = 300.0, *,
                     log_path: str | os.PathLike | None = None,
                     game_dir: str | os.PathLike | None = None,
                     quick_play: Optional[str] = None,
                     server_addr: Optional[str] = None,
                     world: Optional[str] = None,
                     username: Optional[str] = DEFAULT_USERNAME,
                     check_concurrency: Optional[bool] = None,
                     daemon_window: float = DEFAULT_DAEMON_WINDOW,
                     source_window: float = DEFAULT_SOURCE_WINDOW,
                     detect_disconnect: bool = True) -> dict[str, Any]:
        """Launch runClient (direct java.exe from runconf, or Gradle fallback) and wait for login.

        quick_play_args: raw string or list appended after the runconf args, e.g.
            '--quickPlayMultiplayer 127.0.0.1:25566 --username LiveTest'
            '--quickPlaySingleplayer livecheck_world'
        or use quick_play='multiplayer'/'singleplayer' (+ server_addr/world/username).
        When no quick_play* is given, defaults to multiplayer on 127.0.0.1:<server_port>.
        log_path overrides the captured stdout log path; game_dir overrides cwd.
        For the Gradle fallback, --args="..." is passed to runClient and -PgameDir is
        added when the platform/task supports it and runtime_dir is overridden.
        """
        if self.is_client_alive():
            raise DevPlatformError(f'{self.platform}: client is already running (pid {self._client_proc.pid})')
        if not self.meta.get('supports_client', True):
            raise NotSupportedError(f'{self.platform}: runClient is unsupported')
        self._ensure_backup()
        self._disable_accessibility_onboarding()
        args_str, tokens = self._normalize_client_args(quick_play_args, quick_play, server_addr, world, username)
        mode, addr, world_id = self._quick_play_info(tokens)
        runtime_dir = self._resolve_client_runtime_dir(game_dir)
        backend = self._resolve_backend('client')
        cmd = (self._build_direct_client_command(tokens, runtime_dir) if backend == 'direct'
               else self._gradle_client_command(tokens, runtime_dir))
        check = self.check_concurrency if check_concurrency is None else bool(check_concurrency)
        if check is None:
            check = (backend == 'gradle')
        if check:
            probe = probe_build_safe(ignore_own=True, daemon_window=daemon_window, source_window=source_window)
            if not probe.safe:
                raise BuildBusyError('refusing to start client: ' + '; '.join(probe.reasons), probe)
        if log_path is not None:
            lp = Path(log_path).expanduser()
            self._client_log_path = lp.resolve() if lp.is_absolute() else (self.root / lp).resolve()
        else:
            self._client_log_path = self.out_dir / f'client-{self.platform}.log'
        self._client_runtime_dir = runtime_dir
        self._client_command = cmd
        self._client_started_at = _iso_now()
        self._client_ready_at = None
        self._client_ready_info = {}
        self._client_ready = False
        self._menu_nav_stage = None
        self._menu_nav_last = 0.0
        self._menu_nav_log = []
        client_latest_baseline = self._archive_latest_log(self.client_latest_log_path, 'client')
        owned_server = bool(mode == 'multiplayer' and self.is_server_alive() and _is_local_addr(addr, self.server_port))
        server_baselines: dict[Path, int] = {}
        if owned_server:
            for p in (self.server_latest_log_path, self._server_log_path):
                try:
                    server_baselines[p] = p.stat().st_size if p.exists() else 0
                except OSError:
                    server_baselines[p] = 0
        cwd_dir = runtime_dir if backend == 'direct' else self.root
        env = self._direct_env('runClient') if backend == 'direct' else self._gradle_env()
        t0 = time.monotonic()
        try:
            proc, f, offset = self._launch_process('client', cmd, cwd_dir, env)
        except Exception:
            self._client_started_at = None
            raise
        self._client_proc = proc
        self._client_log_f = f
        self._client_log_offset = offset
        deadline = t0 + max(float(timeout), 0.1)
        bridge: dict[str, Any] = {'up': False, 'in_world': False}
        strong_client = fallback_client = server_login = False
        try:
            while True:
                rc = proc.poll()
                stdout_text = _read_log_delta(self._client_log_path, offset)
                latest_text = _read_log_delta(self.client_latest_log_path, client_latest_baseline)
                client_text = stdout_text + '\n' + latest_text
                if rc is not None:
                    time.sleep(0.1)
                    stdout_text = _read_log_delta(self._client_log_path, offset)
                    msg = (f'{self.platform}: runClient process exited (code {rc}) before login '
                           f'(mode={mode}, owned_server={owned_server})' + self._tail_snippet(stdout_text))
                    self._fail_client(msg, kill=False, reason='start-failed')
                server_new = ''
                if owned_server:
                    parts = [_read_log_delta(p, base, max_bytes=2_400_000) for p, base in server_baselines.items()]
                    server_new = '\n'.join(parts)
                strong_client = bool(LOGIN_MARKERS_RE.search(client_text))
                fallback_client = bool(FALLBACK_JOIN_RE.search(client_text))
                server_login = bool(owned_server and LOGIN_MARKERS_RE.search(server_new))
                bridge = self._poll_bridge_health()
                bridge_joined = bool(bridge.get('in_world'))
                if owned_server:
                    joined = strong_client or server_login or bridge_joined
                else:
                    joined = strong_client or fallback_client or bridge_joined
                if not joined and backend == 'gradle' and mode in ('singleplayer', 'none'):
                    # Forge ignores --quickPlaySingleplayer and stays on TitleScreen
                    # (mode 'singleplayer'), and Forge 26.x runs are deliberately
                    # launched with quick_play='none' because quick-play starts the
                    # integrated server before Forge's game event bus → the first
                    # loot roll throws "Can not retrieve LootModifierManager until
                    # resources have loaded once" (forums/BuildCraft#226).
                    try:
                        self._maybe_navigate_singleplayer()
                    except Exception as exc:
                        log.debug('menu navigation error: %s', exc)
                if joined:
                    break
                if owned_server and detect_disconnect and DISCONNECT_RE.search(server_new):
                    msg = (f'{self.platform}: server logged a lost connection before client login '
                           f'(known Forge 1.20.1 dev handshake freeze may need a retry; mode={mode})'
                           + self._tail_snippet(stdout_text))
                    self._fail_client(msg, kill=True, reason='server-disconnected')
                if time.monotonic() >= deadline:
                    msg = (f'{self.platform}: client did not reach the login marker within {timeout:.0f}s '
                           f'(mode={mode}, owned_server={owned_server}, client_marker={strong_client}, '
                           f'fallback_marker={fallback_client}, server_login={server_login}, '
                           f'bridge_up={bridge.get("up")})' + self._tail_snippet(stdout_text))
                    self._fail_client(msg, kill=True, reason='start-timeout')
                time.sleep(0.5)
        except ClientStartError:
            raise
        except Exception as exc:
            self._fail_client(
                f'{self.platform}: unexpected error while waiting for client login: {type(exc).__name__}: {exc}',
                kill=True, reason='start-error')
        elapsed = time.monotonic() - t0
        ready_at = _iso_now()
        ready_info = {
            'platform': self.platform, 'module': self.module, 'role': 'client', 'pid': proc.pid,
            'backend': backend,
            'mode': mode, 'server_addr': addr, 'world': world_id, 'username': username,
            'server_owned': owned_server,
            'started_at': self._client_started_at, 'ready_at': ready_at,
            'elapsed_seconds': round(elapsed, 2),
            'joined_by': {
                'client_login_marker': strong_client,
                'client_fallback_marker': fallback_client,
                'server_login_marker': server_login,
                'bridge_in_world': bool(bridge.get('in_world')),
            },
            'bridge': {'up': bool(bridge.get('up')), 'in_world': bool(bridge.get('in_world'))},
            'log_path': str(self._client_log_path),
            'latest_log_path': str(self.client_latest_log_path),
            'args': args_str, 'command': cmd, 'notes': list(self._launch_notes),
            'menu_navigation': list(self._menu_nav_log),
        }
        self._client_ready = True
        self._client_ready_at = ready_at
        self._client_ready_info = ready_info
        log.info('%s: client logged in in %.1fs (pid %s, mode=%s)', self.platform, elapsed, proc.pid, mode)
        return ready_info

    def stop_server(self, timeout: float = 60.0) -> Optional[int]:
        """RCON stop -> wait for process exit + ports closed -> taskkill tree fallback."""
        proc = self._server_proc
        if proc is None:
            return None
        rc = proc.poll()
        forced = False
        error: Optional[str] = None
        if rc is None:
            if self._server_ready or self.rcon_ready(timeout=2.0):
                try:
                    self.rcon('stop', timeout=min(15.0, max(1.0, float(timeout))))
                except Exception as exc:
                    log.debug('rcon stop raised (ignored): %s', exc)
            deadline = time.monotonic() + max(float(timeout), 0.1)
            while time.monotonic() < deadline:
                rc = proc.poll()
                if rc is not None and not port_open(self.rcon_port) and not port_open(self.server_port):
                    break
                time.sleep(0.5)
            rc = proc.poll()
            if rc is None or port_open(self.rcon_port) or port_open(self.server_port):
                forced = True
                error = 'server did not stop gracefully within timeout; taskkill process tree used'
                self._kill_owned_proc('server')
                rc = proc.poll()
        self._finalize_server(exit_code=rc, forced=forced, error=error, reason='stop')
        return rc

    def stop_client(self, timeout: float = 30.0, *, bridge_port: Optional[int] = None) -> Optional[int]:
        """POST /action stop to the bridge -> wait for exit -> taskkill tree fallback."""
        proc = self._client_proc
        if proc is None:
            return None
        rc = proc.poll()
        forced = False
        error: Optional[str] = None
        bridge_stop: Optional[dict[str, Any]] = None
        if rc is None:
            port = int(bridge_port if bridge_port is not None else self.bridge_port)
            resp = _http_json(f'http://127.0.0.1:{port}/action', method='POST',
                              payload={'action': 'stop'},
                              timeout=min(6.0, max(1.0, float(timeout))))
            ok = isinstance(resp, dict) and resp.get('ok') is True
            bridge_stop = {'port': port, 'requested': True,
                           'responded': resp is not None, 'ok': ok}
            wait_budget = (max(float(timeout), 0.1) if ok
                           else min(max(float(timeout), 0.1), 8.0))
            deadline = time.monotonic() + wait_budget
            while time.monotonic() < deadline and proc.poll() is None:
                time.sleep(0.4)
            rc = proc.poll()
            if rc is None:
                forced = True
                error = 'client did not exit after bridge stop; taskkill process tree used'
                self._kill_owned_proc('client')
                rc = proc.poll()
        self._finalize_client(exit_code=rc, forced=forced, error=error, reason='stop',
                              bridge_stop=bridge_stop)
        return rc

    def kill_all_mc(self, timeout: float = 15.0) -> list[int]:
        """Force-kill only process trees launched by this instance; returns root pids."""
        killed: list[int] = []
        for role in ('client', 'server'):
            proc = self._client_proc if role == 'client' else self._server_proc
            if proc is None:
                continue
            if proc.poll() is None:
                _kill_process_tree(proc.pid, proc=proc, label=f'{self.platform}:{role}')
                killed.append(proc.pid)
            rc = proc.poll()
            if role == 'client':
                self._finalize_client(exit_code=rc, forced=True, error='kill_all_mc', reason='kill_all_mc')
            else:
                self._finalize_server(exit_code=rc, forced=True, error='kill_all_mc', reason='kill_all_mc')
        return killed

    def cleanup(self, restore: bool = False, timeout: float = 60.0) -> list[str]:
        """Best-effort stop of client+server, leftover kill, optional restore.

        Returns non-fatal error strings (empty on clean shutdown).  Raises only if
        restore=True and restore() itself fails.
        """
        errors: list[str] = []
        if self.is_client_alive():
            try:
                self.stop_client(timeout=min(30.0, max(5.0, float(timeout) / 2.0)))
            except Exception as exc:
                errors.append(f'client: {type(exc).__name__}: {exc}')
                log.warning('cleanup stop_client failed: %s', exc)
        if self.is_server_alive():
            try:
                self.stop_server(timeout=max(5.0, float(timeout) - 10.0))
            except Exception as exc:
                errors.append(f'server: {type(exc).__name__}: {exc}')
                log.warning('cleanup stop_server failed: %s', exc)
        try:
            self.kill_all_mc()
        except Exception as exc:
            errors.append(f'kill: {type(exc).__name__}: {exc}')
        if restore:
            self.restore()
        return errors

    # ---------------------------------------------------------------- describe
    def describe(self) -> dict[str, Any]:
        props = read_properties(self.server_properties_path) if self.server_properties_path.is_file() else {}
        manifest = self._load_manifest()
        rc_path = self.runconf_path()
        try:
            rc_data = self.runconf
            rc_summary = {k: (None if v is None else {
                'mainClass': v.get('mainClass'), 'executable': v.get('executable'),
                'workingDir': v.get('workingDir'), 'args': v.get('args'),
                'classpath_entries': len([x for x in v.get('classpath', '').split(os.pathsep) if x]),
                'env_keys': sorted((v.get('env') or {}).keys()),
            }) for k, v in rc_data.items()}
        except Exception as exc:
            rc_summary = {'error': f'{type(exc).__name__}: {exc}'}
        backends: dict[str, str] = {}
        for _role in ('client', 'server'):
            try:
                backends[_role] = self._resolve_backend(_role)
            except Exception as exc:
                backends[_role] = f'error: {type(exc).__name__}: {exc}'
        return {
            'platform': self.platform, 'module': self.module, 'active': self.active,
            'mc_version': self.meta['mc_version'], 'loader': self.meta['loader'],
            'jdk': str(self.meta['jdk']), 'jdk_major': self.meta['jdk_major'],
            'jdk_exists': Path(self.meta['jdk']).is_dir(),
            'client_dir': str(self.client_dir), 'server_dir': str(self.server_dir),
            'client_dir_exists': self.client_dir.is_dir(), 'server_dir_exists': self.server_dir.is_dir(),
            'shared_run_dir': self.shared_run_dir,
            'supports_server': self.meta['supports_server'], 'supports_client': self.meta['supports_client'],
            'unsupported_reason': self.meta.get('unsupported_reason'),
            'server_port': self.server_port, 'rcon_port': self.rcon_port,
            'rcon_password': self.rcon_password, 'level_name': self.level_name,
            'online_mode': self.online_mode, 'bridge_port': self.bridge_port,
            'out_dir': str(self.out_dir), 'run_id': self.run_id,
            'server_log_path': str(self.server_log_path), 'client_log_path': str(self.client_log_path),
            'server_latest_log_path': str(self.server_latest_log_path),
            'client_latest_log_path': str(self.client_latest_log_path),
            'client_config_dir': str(self.client_config_dir),
            'server_config_dir': str(self.server_config_dir),
            'server_properties_path': str(self.server_properties_path),
            'server_properties_exists': self.server_properties_path.is_file(),
            'server_properties': props,
            'eula_exists': (self.server_dir / 'eula.txt').is_file(),
            'eula_accepted': _eula_accepted(self.server_dir),
            'backup_dir': str(self.backup_dir), 'backup_exists': manifest is not None,
            'backup_created_at': (manifest or {}).get('created_at'),
            'fixtures_dir': str(self.fixtures_dir), 'fixtures_dir_exists': self.fixtures_dir.is_dir(),
            'runconf_path': str(rc_path) if rc_path else None,
            'runconf': rc_summary,
            'server_running': self.is_server_alive(), 'client_running': self.is_client_alive(),
            'server_pid': self.server_pid, 'client_pid': self.client_pid,
            'launch_mode': self.launch_mode,
            'default_backend': self.meta.get('default_backend'),
            'launch_backend': backends,
            'check_concurrency': self.check_concurrency,
        }


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------

def _json_print(obj: Any) -> None:
    print(json.dumps(obj, ensure_ascii=False, indent=2, default=str))


def _infer_platform_from_path(path: str | os.PathLike) -> Optional[str]:
    m = re.search(r'runconf[-_]([A-Za-z0-9_.-]+)\.(?:txt|json|log)$', Path(path).name, re.IGNORECASE)
    if m:
        try:
            return _resolve_platform_name(m.group(1))
        except KeyError:
            return None
    return None


def _smoke_server(args: argparse.Namespace, platform: str) -> int:
    rid = args.run_id or f'smoke-server-{platform}-{time.strftime("%Y%m%d-%H%M%S")}'
    d = DevPlatform(platform, run_id=rid, client_dir=args.client_dir, server_dir=args.server_dir,
                    bridge_port=args.bridge_port, check_concurrency=args.check_concurrency,
                    auto_backup=not args.no_backup, launch_mode=args.launch_mode,
                    backup_dir=args.backup_dir)
    print(f'[smoke-server] platform={platform} out_dir={d.out_dir} backend={d.backend_for("server")}')
    result: dict[str, Any] = {'mode': 'smoke-server', 'platform': platform, 'run_id': d.run_id,
                              'out_dir': str(d.out_dir)}
    ok = False
    backed_up = False
    try:
        if not args.no_backup:
            d.backup()
            backed_up = True
        d.configure_server()
        ready = d.start_server(timeout=args.timeout, require_csbox=args.require_csbox,
                               check_concurrency=args.check_concurrency)
        result['ready'] = ready
        print('[smoke-server] ready:', json.dumps(ready, ensure_ascii=False))
        out = d.rcon('list', timeout=20.0)
        result['rcon_list'] = out
        print('[smoke-server] rcon list:', out.strip())
        try:
            info = d.rcon('csbox info', timeout=20.0)
            result['csbox_info'] = info
            print('[smoke-server] csbox info:', info.strip()[:1000])
        except Exception as exc:
            result['csbox_info_error'] = f'{type(exc).__name__}: {exc}'
        ok = True
    except Exception as exc:
        result['error'] = f'{type(exc).__name__}: {exc}'
        print('[smoke-server] FAILED:', result['error'], file=sys.stderr)
    finally:
        if args.keep_running:
            result['left_running'] = True
            result['pid'] = d.server_pid
        else:
            try:
                if d.is_server_alive():
                    result['exit_code'] = d.stop_server(timeout=60.0)
            except Exception as exc:
                result['stop_error'] = f'{type(exc).__name__}: {exc}'
                try:
                    d.kill_all_mc()
                except Exception:
                    pass
            if backed_up and not args.keep:
                try:
                    d.restore()
                    result['restored'] = True
                except Exception as exc:
                    result['restore_error'] = f'{type(exc).__name__}: {exc}'
            result['server_port_open'] = port_open(d.server_port)
            result['rcon_port_open'] = port_open(d.rcon_port)
            if ok and (result['server_port_open'] or result['rcon_port_open']):
                ok = False
                result['error'] = 'server/rcon port still open after stop'
    result['ok'] = ok
    try:
        d.out_dir.mkdir(parents=True, exist_ok=True)
        summary_path = d.out_dir / f'smoke-server-{platform}.json'
        _write_json(summary_path, result)
        print(f'[smoke-server] result -> {summary_path}')
    except Exception as exc:
        print(f'[smoke-server] could not write result: {exc}', file=sys.stderr)
    print('[smoke-server] PASS' if ok else '[smoke-server] FAIL')
    return 0 if ok else 1


def _smoke_client(args: argparse.Namespace, platform: str) -> int:
    rid = args.run_id or f'smoke-client-{platform}-{time.strftime("%Y%m%d-%H%M%S")}'
    d = DevPlatform(platform, run_id=rid, client_dir=args.client_dir, server_dir=args.server_dir,
                    bridge_port=args.bridge_port, check_concurrency=args.check_concurrency,
                    auto_backup=not args.no_backup, launch_mode=args.launch_mode,
                    backup_dir=args.backup_dir)
    print(f'[smoke-client] platform={platform} out_dir={d.out_dir} backend={d.backend_for("client")}')
    result: dict[str, Any] = {'mode': 'smoke-client', 'platform': platform, 'run_id': d.run_id,
                              'out_dir': str(d.out_dir), 'quick_play': args.quick_play}
    ok = False
    backed_up = False
    try:
        if not args.no_backup:
            d.backup()
            backed_up = True
        ready = d.start_client(quick_play=args.quick_play, server_addr=args.server_addr,
                               world=args.world, username=args.username, timeout=args.timeout,
                               check_concurrency=args.check_concurrency)
        result['ready'] = ready
        print('[smoke-client] ready:', json.dumps(ready, ensure_ascii=False))
        ok = True
    except Exception as exc:
        result['error'] = f'{type(exc).__name__}: {exc}'
        print('[smoke-client] FAILED:', result['error'], file=sys.stderr)
    finally:
        if args.keep_running:
            result['left_running'] = True
            result['pid'] = d.client_pid
        else:
            try:
                if d.is_client_alive():
                    result['exit_code'] = d.stop_client(timeout=30.0)
            except Exception as exc:
                result['stop_error'] = f'{type(exc).__name__}: {exc}'
                try:
                    d.kill_all_mc()
                except Exception:
                    pass
            if backed_up and not args.keep:
                try:
                    d.restore()
                    result['restored'] = True
                except Exception as exc:
                    result['restore_error'] = f'{type(exc).__name__}: {exc}'
    result['ok'] = ok
    try:
        d.out_dir.mkdir(parents=True, exist_ok=True)
        summary_path = d.out_dir / f'smoke-client-{platform}.json'
        _write_json(summary_path, result)
        print(f'[smoke-client] result -> {summary_path}')
    except Exception as exc:
        print(f'[smoke-client] could not write result: {exc}', file=sys.stderr)
    print('[smoke-client] PASS' if ok else '[smoke-client] FAIL')
    return 0 if ok else 1


def main(argv: Optional[Sequence[str]] = None) -> int:
    ap = argparse.ArgumentParser(
        description='CS2-Box LiveCheck dev-platform orchestrator (hybrid: direct java launch from runconf / Gradle fallback)')
    ap.add_argument('--platform', help='platform key (e.g. v26_1_2) or active version (e.g. 26.1.2)')
    ap.add_argument('--smoke-server', action='store_true',
                    help='backup -> configure -> launch runServer -> RCON list -> stop -> restore (runs Java)')
    ap.add_argument('--smoke-client', action='store_true',
                    help='backup -> launch runClient -> wait login -> stop -> restore (runs Java)')
    ap.add_argument('--timeout', type=float, default=300.0, help='server-ready / client-login timeout seconds')
    ap.add_argument('--run-id', default=None, help='run id (default: timestamped)')
    ap.add_argument('--out', dest='out_dir', default=None, help='explicit output directory')
    ap.add_argument('--keep', action='store_true', help='smoke: do not restore backups afterwards')
    ap.add_argument('--keep-running', action='store_true', help='smoke: leave the process running (skips stop/restore)')
    ap.add_argument('--no-backup', action='store_true', help='smoke: do not create/restore a backup')
    _cg = ap.add_mutually_exclusive_group()
    _cg.add_argument('--check-concurrency', dest='check_concurrency', action='store_true', default=None,
                     help='force probe_build_safe() before launching (default: on for Gradle fallback, off for direct)')
    _cg.add_argument('--no-check-concurrency', dest='check_concurrency', action='store_false',
                     help='force skip probe_build_safe() before launching')
    ap.add_argument('--launch-mode', choices=['auto', 'direct', 'gradle'], default='auto',
                    help='auto = direct when runconf is complete else Gradle fallback (default); direct/gradle force one')
    ap.add_argument('--backup-dir', default=None,
                    help='override backup directory (default build/livecheck/dev-backups/<platform>)')
    ap.add_argument('--quick-play', choices=['multiplayer', 'singleplayer'], default='multiplayer')
    ap.add_argument('--server-addr', default=None)
    ap.add_argument('--world', default=None)
    ap.add_argument('--username', default=DEFAULT_USERNAME)
    ap.add_argument('--bridge-port', type=int, default=DEFAULT_BRIDGE_PORT)
    ap.add_argument('--require-csbox', action='store_true')
    ap.add_argument('--client-dir', default=None)
    ap.add_argument('--server-dir', default=None)
    ap.add_argument('--import-runconf', metavar='FILE', default=None,
                    help='parse a raw printLivecheckRun log/JSON and cache it as build/livecheck/runconf/<platform>.json')
    args = ap.parse_args(argv)

    if args.smoke_server and args.smoke_client:
        ap.error('choose at most one of --smoke-server / --smoke-client')

    if args.import_runconf:
        platform = args.platform or _infer_platform_from_path(args.import_runconf)
        if not platform:
            ap.error('--import-runconf needs --platform (could not infer it from the file name)')
        try:
            target = import_runconf(platform, args.import_runconf)
        except Exception as exc:
            print(f'import-runconf failed: {type(exc).__name__}: {exc}', file=sys.stderr)
            return 2
        print(f'runconf imported -> {target}')
        return 0

    if args.smoke_server or args.smoke_client:
        if not args.platform:
            ap.error('--smoke-server/--smoke-client requires --platform')
        try:
            platform = _resolve_platform_name(args.platform)
        except KeyError as exc:
            print(str(exc), file=sys.stderr)
            return 2
        if args.smoke_server:
            return _smoke_server(args, platform)
        return _smoke_client(args, platform)

    # Default: inspect only (no Gradle, no Java, no writes).
    try:
        targets = [_resolve_platform_name(args.platform)] if args.platform else list(PLATFORMS)
    except KeyError as exc:
        print(str(exc), file=sys.stderr)
        return 2
    for name in targets:
        d = DevPlatform(name, run_id=args.run_id or 'inspect', out_dir=args.out_dir,
                        client_dir=args.client_dir, server_dir=args.server_dir,
                        bridge_port=args.bridge_port, launch_mode=args.launch_mode,
                        backup_dir=args.backup_dir)
        print(f'===== {name} =====')
        _json_print(d.describe())
    probe = probe_build_safe(ignore_own=False)
    print('===== build probe =====')
    print(probe.describe())
    return 0


if __name__ == '__main__':
    raise SystemExit(main())

