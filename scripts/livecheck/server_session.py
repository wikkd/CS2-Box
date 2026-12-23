#!/usr/bin/env python3
"""Dedicated NeoForge 1.21.1 server controller for CS2-Box livecheck.

The server itself lives outside the repo in ``D:\\minceraft\\server`` (created by
``scripts/livecheck/setup_server.py``).  This module drives it:

* :class:`DedicatedServer` starts the server with stdin/stdout pipes, tees every
  stdout/stderr line into ``build/livecheck/server-logs/<run>.log`` and tracks the
  server's own ``logs/latest.log`` (a copy is snapshotted next to the run log as
  ``<run>.latest.log``).
* Commands go through stdin (RCON stays disabled; ``enable-rcon=false``).
* ``install_mods`` / ``write_config`` stage jars and ``config/csbox`` fixtures
  before a launch; ``install_mods`` zips the previous mods folder first by default.

Typical use::

    from server_session import DedicatedServer, CLIENT_MODS_DIR

    srv = DedicatedServer(run_id="smoke")            # -> D:\\minceraft\\server
    srv.install_mods([CLIENT_MODS_DIR / "csgobox-1.21.1-2.1.0.jar",
                      CLIENT_MODS_DIR / "cloth-config-15.0.166-neoforge.jar"])
    srv.write_config("lc_plain.json", Path("fixtures/lc_plain.json").read_text())
    srv.start(timeout=300)        # launch + wait for Done and CS2 Box startup
    out = srv.command("/csbox info")
    srv.stop()

CLI smoke test (launch, wait, run /csbox info, stop, write evidence JSON)::

    python scripts/livecheck/server_session.py --smoke --fixture lc_plain.json
"""
from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import threading
import time
import zipfile
from pathlib import Path
from typing import Any, Iterable, Sequence

ROOT = Path(__file__).resolve().parent.parent.parent
CLIENT_ROOT = Path(os.environ.get('CSBOX_REAL_CLIENT', r'D:\minceraft'))
CLIENT_GAME_DIR = CLIENT_ROOT / '.minecraft' / 'versions' / '1.21.1-NeoForge'
CLIENT_MODS_DIR = CLIENT_GAME_DIR / 'mods'
CLIENT_LIBRARIES_DIR = CLIENT_ROOT / '.minecraft' / 'libraries'
DEFAULT_SERVER_DIR = Path(os.environ.get('CSBOX_SERVER_DIR', str(CLIENT_ROOT / 'server')))
BUILD_DIR = ROOT / 'build' / 'livecheck'
SERVER_STATE_DIR = BUILD_DIR / 'server'
SERVER_LOGS_DIR = BUILD_DIR / 'server-logs'
BACKUP_ROOT = SERVER_STATE_DIR / 'backups'
FIXTURES_DIR = Path(__file__).resolve().parent / 'fixtures'

ANSI_RE = re.compile(r'\x1b\[[0-9;?]*[ -/]*[@-~]')
# The two startup markers we require: vanilla Done + csgobox ServerStartingEvent.
DONE_RE = re.compile(r'Done \([0-9.]+s\)! For help, type "help"')
CSBOX_STARTED_RE = re.compile(r'CS2 Box server started with (\d+) box definitions')


class ServerStartError(RuntimeError):
    """The server process stopped before it became ready."""


def strip_ansi(text: str) -> str:
    return ANSI_RE.sub('', text)


def port_open(port: int, host: str = '127.0.0.1', timeout: float = 0.4) -> bool:
    try:
        with socket.create_connection((host, int(port)), timeout=timeout):
            return True
    except OSError:
        return False


def _iso_now() -> str:
    return time.strftime('%Y-%m-%dT%H:%M:%S%z')


def read_text_tolerant(path: str | os.PathLike) -> str:
    """Read a log/properties file without dying on mixed encodings."""
    p = Path(path)
    if not p.is_file():
        return ''
    raw = p.read_bytes()
    for enc in ('utf-8', 'gb18030'):
        try:
            return raw.decode(enc)
        except UnicodeDecodeError:
            continue
    return raw.decode('utf-8', errors='replace')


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
    return out


def find_java(java_exe: str | os.PathLike | None = None) -> Path:
    """Locate a Java 21 executable (explicit path > CSBOX_JAVA/JAVA_HOME > PATH > known JDK)."""
    if java_exe:
        p = Path(java_exe).expanduser()
        if p.is_file():
            return p
        raise FileNotFoundError(f'java executable not found: {p}')
    exe = 'java.exe' if os.name == 'nt' else 'java'
    for env_key in ('CSBOX_JAVA', 'JAVA_HOME', 'JDK_HOME'):
        v = os.environ.get(env_key)
        if not v:
            continue
        p = Path(v) / 'bin' / exe
        if p.is_file():
            return p
    w = shutil.which('java')
    if w:
        return Path(w)
    for cand in (
        Path.home() / '.jdks' / 'ms-21.0.9' / 'bin' / exe,
        Path(r'C:\Users\FrostStarInquire\.jdks\ms-21.0.9\bin\java.exe'),
    ):
        if cand.is_file():
            return cand
    raise FileNotFoundError(
        'Java 21 not found: set JAVA_HOME or pass java_exe=... (NeoForge 1.21.1 requires Java 21)')


def _safe_run_id(run_id: str) -> str:
    return re.sub(r'[^A-Za-z0-9._-]+', '-', run_id).strip('-') or 'run'


def _unique_path(path: Path) -> Path:
    if not path.exists():
        return path
    i = 1
    while True:
        cand = path.with_name(f'{path.stem}-{i}{path.suffix}')
        if not cand.exists():
            return cand
        i += 1


class DedicatedServer:
    """Launch / drive / stop the dedicated NeoForge 1.21.1 server in ``server_dir``.

    Parameters
    ----------
    server_dir : path
        Dedicated server root (default ``D:\\minceraft\\server``).
    mods_dir : path, optional
        Mods directory (default ``server_dir / 'mods'``).
    port : int, optional
        Override the port from server.properties (passed as ``--port``).  When
        omitted the value of ``server-port`` in server.properties is used.
    memory : str, optional
        e.g. ``"2G"``: append ``-Xmx2G`` after ``@user_jvm_args.txt`` (overrides it).
    run_id : str, optional
        Artifact name; defaults to a timestamp.  Files written:
        ``build/livecheck/server-logs/<run_id>.log`` (raw stdout+stderr),
        ``<run_id>.latest.log`` (copy of server logs/latest.log) and
        ``build/livecheck/server/<run_id>.json`` (summary, written on stop).
    """

    def __init__(self, server_dir: str | os.PathLike = DEFAULT_SERVER_DIR,
                 mods_dir: str | os.PathLike | None = None, *,
                 log_dir: str | os.PathLike | None = None,
                 run_id: str | None = None,
                 java_exe: str | os.PathLike | None = None,
                 port: int | None = None,
                 memory: str | None = None,
                 extra_jvm_args: Sequence[str] | None = None,
                 extra_game_args: Sequence[str] | None = None,
                 startup_timeout: float = 300.0,
                 backup: bool = True,
                 backup_dir: str | os.PathLike | None = None):
        self.server_dir = Path(server_dir).expanduser().resolve()
        self.mods_dir = (Path(mods_dir).expanduser().resolve() if mods_dir
                         else self.server_dir / 'mods')
        self.log_dir = (Path(log_dir).expanduser().resolve() if log_dir
                        else SERVER_LOGS_DIR)
        self.run_id = _safe_run_id(run_id or time.strftime('%Y%m%d-%H%M%S'))
        self.log_path = self.log_dir / f'{self.run_id}.log'
        self.latest_copy_path = self.log_dir / f'{self.run_id}.latest.log'
        self.latest_log = self.server_dir / 'logs' / 'latest.log'
        self.summary_path = SERVER_STATE_DIR / f'{self.run_id}.json'
        self.backup_dir = (Path(backup_dir).expanduser().resolve() if backup_dir
                           else BACKUP_ROOT)
        self.backup = backup
        self._java_arg = java_exe
        self._port_override = int(port) if port is not None else None
        props = read_properties(self.server_dir / 'server.properties')
        self.port = self._port_override if self._port_override is not None else int(props.get('server-port', 25565))
        self.memory = memory
        self.extra_jvm_args = list(extra_jvm_args or [])
        self.extra_game_args = list(extra_game_args or [])
        self.startup_timeout = float(startup_timeout)
        self.proc: subprocess.Popen | None = None
        self._log_f = None
        self._reader: threading.Thread | None = None
        self._lines: list[str] = []
        self._line_lock = threading.Lock()
        self._last_line_at = 0.0
        self._started_mono = 0.0
        self.started_at: str | None = None
        self.ready_at: str | None = None
        self.stopped_at: str | None = None
        self.ready = False
        self.ready_info: dict[str, Any] = {}
        self.exit_code: int | None = None
        self.command_line: list[str] = []
        self.last_mods_backup: Path | None = None
        self.evidence: dict[str, Any] = {}

    # ------------------------------------------------------------------ paths
    @property
    def config_dir(self) -> Path:
        return self.server_dir / 'config'

    @property
    def csbox_config_dir(self) -> Path:
        return self.config_dir / 'csbox'

    @property
    def pid(self) -> int | None:
        return self.proc.pid if self.proc is not None else None

    @property
    def java_exe(self) -> Path:
        return find_java(self._java_arg)

    # ---------------------------------------------------------------- lifecycle
    def _resolve_args_file(self) -> Path | None:
        name = 'win_args.txt' if os.name == 'nt' else 'unix_args.txt'
        base = self.server_dir / 'libraries' / 'net' / 'neoforged' / 'neoforge'
        cands = sorted(base.glob(f'*/{name}'))
        return cands[-1] if cands else None

    def build_command(self, extra_args: Sequence[str] | None = None) -> list[str]:
        """java @user_jvm_args.txt ... @libraries/.../win_args.txt nogui [--port N]."""
        args_file = self._resolve_args_file()
        if args_file is None:
            raise FileNotFoundError(
                f'NeoForge args file not found under {self.server_dir}; run setup_server.py first')
        args = [str(self.java_exe), '@user_jvm_args.txt']
        if self.memory:
            args.append(f'-Xmx{self.memory}')
        args.extend(str(a) for a in self.extra_jvm_args)
        args.append('@' + args_file.relative_to(self.server_dir).as_posix())
        args.append('nogui')
        if self._port_override is not None:
            args.extend(['--port', str(self._port_override)])
        args.extend(str(a) for a in self.extra_game_args)
        args.extend(str(a) for a in (extra_args or []))
        return args

    def is_alive(self) -> bool:
        return self.proc is not None and self.proc.poll() is None

    def start(self, timeout: float | None = None, *, wait: bool | None = None,
              extra_args: Sequence[str] | None = None) -> 'DedicatedServer':
        """Launch the server.  ``timeout`` given => also wait for readiness.

        ``srv.start(300)`` is equivalent to ``srv.start(); srv.wait_ready(300)``.
        Pass ``wait=False`` to only spawn the process.  Returns ``self``.
        """
        if self.is_alive():
            raise RuntimeError('server is already running')
        if not self.server_dir.is_dir():
            raise FileNotFoundError(f'server directory missing: {self.server_dir}')
        args = self.build_command(extra_args=extra_args)
        if port_open(self.port):
            raise RuntimeError(f'TCP port {self.port} is already in use; stop the other server first')
        self.log_dir.mkdir(parents=True, exist_ok=True)
        self._lines = []
        self._last_line_at = time.monotonic()
        self.ready = False
        self.ready_info = {}
        self.ready_at = None
        self.stopped_at = None
        self.exit_code = None
        self._log_f = open(self.log_path, 'wb')
        header = (f'=== CS2-Box livecheck server run {self.run_id} ===\n'
                  f'=== {_iso_now()} | cwd={self.server_dir} ===\n'
                  f'=== command: {subprocess.list2cmdline(args)} ===\n')
        self._log_f.write(header.encode('utf-8'))
        self._log_f.flush()
        self.command_line = args
        env = os.environ.copy()
        creationflags = 0
        if os.name == 'nt':
            creationflags = (getattr(subprocess, 'CREATE_NEW_PROCESS_GROUP', 0) |
                             getattr(subprocess, 'CREATE_NO_WINDOW', 0))
        self.proc = subprocess.Popen(
            args, cwd=str(self.server_dir),
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            env=env, creationflags=creationflags)
        self._started_mono = time.monotonic()
        self.started_at = _iso_now()
        self._reader = threading.Thread(target=self._reader_loop,
                                        name=f'server-log-{self.run_id}', daemon=True)
        self._reader.start()
        if wait is None:
            wait = timeout is not None
        if wait:
            self.wait_ready(timeout if timeout is not None else self.startup_timeout)
        return self

    def _reader_loop(self) -> None:
        proc = self.proc
        if proc is None or proc.stdout is None:
            return
        try:
            while True:
                raw = proc.stdout.readline()
                if not raw:
                    break
                try:
                    if self._log_f is not None:
                        self._log_f.write(raw)
                        self._log_f.flush()
                except Exception:
                    pass
                text = raw.decode('utf-8', 'replace').rstrip('\r\n')
                with self._line_lock:
                    self._lines.append(text)
                    self._last_line_at = time.monotonic()
        except Exception:
            pass
        finally:
            try:
                proc.stdout.close()
            except Exception:
                pass

    def log_text(self) -> str:
        """All captured stdout/stderr lines so far (ANSI codes not stripped)."""
        with self._line_lock:
            return '\n'.join(self._lines)

    def _tail_text(self, n: int = 30) -> str:
        with self._line_lock:
            return '\n'.join(self._lines[-n:])

    def wait_ready(self, timeout: float | None = None, *,
                   require_csgobox: bool = True) -> bool:
        """Wait for vanilla ``Done (...)`` and the csgobox ``CS2 Box server started`` line.

        Raises ServerStartError if the process dies first, TimeoutError on timeout.
        """
        timeout = self.startup_timeout if timeout is None else float(timeout)
        deadline = time.monotonic() + timeout
        while True:
            text = strip_ansi(self.log_text())
            done = DONE_RE.search(text)
            cs = CSBOX_STARTED_RE.search(text)
            if done and (cs or not require_csgobox):
                self.ready = True
                self.ready_at = _iso_now()
                self.ready_info = {
                    'done_line': done.group(0),
                    'csgobox_line': cs.group(0) if cs else None,
                    'csgobox_boxes': int(cs.group(1)) if cs else None,
                    'ready_seconds': round(time.monotonic() - self._started_mono, 2),
                }
                self._snapshot_latest()
                return True
            rc = self.proc.poll() if self.proc is not None else None
            if rc is not None:
                self._snapshot_latest()
                raise ServerStartError(
                    f'server exited (code {rc}) before getting ready; last log lines:\n'
                    + self._tail_text(30))
            if time.monotonic() >= deadline:
                raise TimeoutError(
                    f'server not ready after {timeout:.0f}s; last log lines:\n'
                    + self._tail_text(30))
            time.sleep(0.4)

    # ---------------------------------------------------------------- commands
    def send(self, cmd: str, *, wait: bool = False, timeout: float = 15.0,
             pattern: str | re.Pattern | None = None, idle: float = 0.7
             ) -> str | None:
        """Write one command line to the server stdin.

        With ``wait=True`` wait for the console output: for a regex ``pattern``
        (returns when matched) or, without a pattern, until the captured stdout has
        been quiet for ``idle`` seconds (returns the new text).  ``send`` does NOT
        strip a leading slash; :meth:`command` does.
        """
        if not self.is_alive():
            raise RuntimeError('server is not running')
        line = str(cmd).replace('\r', '').strip('\n')
        if '\n' in line:
            raise ValueError('send() accepts one command line only')
        line = line.strip()
        if not line:
            return '' if wait else None
        assert self.proc is not None and self.proc.stdin is not None
        with self._line_lock:
            start = len(self._lines)
        self.proc.stdin.write((line + '\n').encode('utf-8'))
        self.proc.stdin.flush()
        if not wait:
            return None
        rx = re.compile(pattern) if isinstance(pattern, str) else pattern
        deadline = time.monotonic() + timeout
        while True:
            with self._line_lock:
                new_lines = self._lines[start:]
                last_at = self._last_line_at
            text = strip_ansi('\n'.join(new_lines))
            if rx is not None:
                if rx.search(text):
                    return text
            elif new_lines and (time.monotonic() - last_at) >= idle:
                return text
            if time.monotonic() >= deadline:
                if rx is None:
                    return text
                raise TimeoutError(
                    f'no output matching {pattern!r} within {timeout}s for command {line!r}; '
                    f'got: {text[-800:]!r}')
            time.sleep(0.1)

    def command(self, cmd: str, *, timeout: float = 20.0, wait: bool = True,
                pattern: str | re.Pattern | None = None, idle: float = 0.7
                ) -> str | None:
        """Console-command convenience wrapper: strips a leading ``/`` and waits for output."""
        line = str(cmd).strip()
        if line.startswith('/'):
            line = line[1:]
        return self.send(line, wait=wait, timeout=timeout, pattern=pattern, idle=idle)

    def wait_for_log(self, pattern: str | re.Pattern, timeout: float = 60.0, *,
                     source: str = 'stdout', since: int = 0):
        """Poll the captured stdout (or ``latest``) for a regex; returns the Match."""
        rx = re.compile(pattern) if isinstance(pattern, str) else pattern
        deadline = time.monotonic() + timeout
        while True:
            text = strip_ansi(self.log_text() if source == 'stdout'
                              else read_text_tolerant(self.latest_log))
            m = rx.search(text, since)
            if m:
                return m
            if time.monotonic() >= deadline:
                raise TimeoutError(f'log pattern not seen within {timeout}s: {pattern!r}')
            time.sleep(0.3)

    # ------------------------------------------------------------------- logs
    def read_log(self, which: str = 'stdout', tail: int | None = None) -> str:
        """Read the run log.  ``which``: ``stdout`` (default), ``latest`` or ``both``."""
        if which in ('stdout', 'run', 'capture'):
            text = read_text_tolerant(self.log_path)
        elif which == 'latest':
            text = read_text_tolerant(self.latest_log)
        elif which == 'both':
            text = (read_text_tolerant(self.log_path) + '\n--- latest.log ---\n'
                    + read_text_tolerant(self.latest_log))
        else:
            raise ValueError("which must be 'stdout', 'latest' or 'both'")
        if tail is not None:
            lines = text.splitlines()
            return '\n'.join(lines[-int(tail):])
        return text

    def read_latest_log(self, tail: int | None = None) -> str:
        return self.read_log('latest', tail=tail)

    def _snapshot_latest(self) -> Path | None:
        """Copy server_dir/logs/latest.log next to the stdout run log."""
        try:
            if self.latest_log.is_file():
                self.log_dir.mkdir(parents=True, exist_ok=True)
                shutil.copy2(self.latest_log, self.latest_copy_path)
                return self.latest_copy_path
        except OSError:
            pass
        return None

    # --------------------------------------------------------------- lifecycle
    def _kill_tree(self) -> None:
        assert self.proc is not None
        if os.name == 'nt':
            try:
                subprocess.run(['taskkill', '/PID', str(self.proc.pid), '/T', '/F'],
                               capture_output=True, timeout=30)
            except Exception:
                pass
        else:
            try:
                self.proc.kill()
            except Exception:
                pass

    def _close_log(self) -> None:
        f = self._log_f
        if f is None:
            return
        try:
            footer = f'\n=== run {self.run_id} ended rc={self.exit_code} @ {_iso_now()} ===\n'
            f.write(footer.encode('utf-8'))
            f.flush()
            f.close()
        except Exception:
            pass
        self._log_f = None

    def stop(self, timeout: float = 60.0, *, force: bool = True) -> int | None:
        """Send ``stop`` through stdin, wait for a clean exit, then force-kill if needed."""
        proc = self.proc
        if proc is None:
            self._close_log()
            return self.exit_code
        if proc.poll() is None:
            try:
                self.send('stop')
            except Exception:
                pass
            try:
                proc.wait(timeout=timeout)
            except subprocess.TimeoutExpired:
                if not force:
                    raise
                self._kill_tree()
                try:
                    proc.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    pass
        self.exit_code = proc.poll()
        self.stopped_at = _iso_now()
        try:
            if proc.stdin is not None:
                proc.stdin.close()
        except Exception:
            pass
        if self._reader is not None:
            self._reader.join(timeout=10)
        self._close_log()
        self._snapshot_latest()
        self._write_summary()
        return self.exit_code

    def close(self) -> None:
        """Alias: stop if still alive, then release the log handle."""
        try:
            if self.is_alive():
                self.stop()
            else:
                self._close_log()
        except Exception:
            self._close_log()

    def __enter__(self) -> 'DedicatedServer':
        return self

    def __exit__(self, exc_type, exc, tb) -> None:
        self.close()

    def _write_summary(self) -> None:
        try:
            SERVER_STATE_DIR.mkdir(parents=True, exist_ok=True)
            data = {
                'run_id': self.run_id,
                'server_dir': str(self.server_dir),
                'command': self.command_line,
                'pid': self.pid,
                'port': self.port,
                'started_at': self.started_at,
                'ready_at': self.ready_at,
                'stopped_at': self.stopped_at,
                'exit_code': self.exit_code,
                'ready_info': self.ready_info,
                'log_path': str(self.log_path),
                'latest_log': str(self.latest_log),
                'latest_log_copy': str(self.latest_copy_path),
                'mods': self.list_mods(),
                'evidence': self.evidence,
            }
            self.summary_path.write_text(
                json.dumps(data, ensure_ascii=False, indent=2), encoding='utf-8')
        except Exception:
            pass

    # ------------------------------------------------------------------- mods
    def list_mods(self) -> list[str]:
        if not self.mods_dir.is_dir():
            return []
        return sorted(p.name for p in self.mods_dir.iterdir() if p.is_file())

    def install_mods(self, jar_paths: str | os.PathLike | Iterable[str | os.PathLike],
                     backup: bool = True, *, replace: bool = True) -> list[str]:
        """Stage exactly ``jar_paths`` into mods_dir (previous mods zipped first).

        With ``backup=True`` the current mods folder is zipped to
        ``build/livecheck/server/backups/mods-<ts>.zip``; :meth:`restore_mods`
        can put it back.  Returns the installed file names.
        """
        if isinstance(jar_paths, (str, os.PathLike)):
            jar_paths = [jar_paths]
        jars = [Path(p).expanduser().resolve() for p in jar_paths]
        for j in jars:
            if not j.is_file():
                raise FileNotFoundError(f'mod jar missing: {j}')
        names = [j.name for j in jars]
        if len(set(names)) != len(names):
            raise ValueError(f'duplicate mod file names: {names}')
        backup_zip: Path | None = None
        existing = list(self.mods_dir.iterdir()) if self.mods_dir.is_dir() else []
        if backup and existing:
            self.backup_dir.mkdir(parents=True, exist_ok=True)
            stamp = time.strftime('%Y%m%d-%H%M%S')
            backup_zip = _unique_path(self.backup_dir / f'mods-{stamp}.zip')
            with zipfile.ZipFile(backup_zip, 'w', zipfile.ZIP_DEFLATED) as z:
                for child in sorted(existing):
                    if child.is_file():
                        z.write(child, child.name)
                    elif child.is_dir():
                        for sub in sorted(child.rglob('*')):
                            if sub.is_file():
                                z.write(sub, sub.relative_to(self.mods_dir).as_posix())
        self.mods_dir.mkdir(parents=True, exist_ok=True)
        if replace:
            for child in list(self.mods_dir.iterdir()):
                if child.is_dir():
                    shutil.rmtree(child)
                else:
                    child.unlink()
        for j in jars:
            shutil.copy2(j, self.mods_dir / j.name)
        self.last_mods_backup = backup_zip
        return names

    def restore_mods(self, backup: str | os.PathLike | None = None) -> None:
        """Restore mods from a backup zip (default: the latest mods-*.zip)."""
        if backup is None:
            if self.last_mods_backup is not None and self.last_mods_backup.is_file():
                backup = self.last_mods_backup
            elif self.backup_dir.is_dir():
                zips = sorted(self.backup_dir.glob('mods-*.zip'),
                              key=lambda p: p.stat().st_mtime, reverse=True)
                backup = zips[0] if zips else None
        if backup is None:
            raise FileNotFoundError('no mods backup found')
        backup = Path(backup)
        if not backup.is_file():
            raise FileNotFoundError(f'mods backup missing: {backup}')
        if self.mods_dir.is_dir():
            for child in list(self.mods_dir.iterdir()):
                if child.is_dir():
                    shutil.rmtree(child)
                else:
                    child.unlink()
        self.mods_dir.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(backup) as z:
            z.extractall(self.mods_dir)

    # ----------------------------------------------------------------- config
    def _config_path(self, name: str | os.PathLike) -> Path:
        raw = Path(str(name).replace('\\', '/'))
        if raw.parts and raw.parts[0] == 'config':
            raw = Path(*raw.parts[1:])
        if raw.is_absolute():
            p = raw
        elif raw.parent == Path('.'):
            p = self.csbox_config_dir / raw.name
        else:
            p = self.config_dir / raw
        if not p.suffix:
            p = p.with_name(p.name + '.json')
        p = p.resolve()
        try:
            p.relative_to(self.config_dir.resolve())
        except ValueError:
            raise ValueError(f'config path escapes format dir: {name!r}') from None
        return p

    def write_config(self, name: str | os.PathLike, content: Any) -> Path:
        """Write ``config/csbox/<name>`` (bare names) or a path relative to config/.

        dict/list content is JSON-encoded with indent=2; str/bytes are written
        verbatim.  A missing ``.json`` suffix is added.  Returns the written path.
        """
        p = self._config_path(name)
        p.parent.mkdir(parents=True, exist_ok=True)
        if isinstance(content, (bytes, bytearray)):
            p.write_bytes(bytes(content))
        elif isinstance(content, (dict, list, bool, int, float)) or content is None:
            p.write_text(json.dumps(content, ensure_ascii=False, indent=2) + '\n',
                         encoding='utf-8')
        else:
            p.write_text(str(content), encoding='utf-8')
        return p

    def read_config(self, name: str | os.PathLike) -> str:
        return read_text_tolerant(self._config_path(name))

    def delete_config(self, name: str | os.PathLike) -> bool:
        p = self._config_path(name)
        if p.is_file():
            p.unlink()
            return True
        return False

    def list_configs(self) -> list[str]:
        if not self.csbox_config_dir.is_dir():
            return []
        return sorted(p.name for p in self.csbox_config_dir.glob('*.json'))

    def apply_fixture(self, fixture: str | os.PathLike, name: str | None = None) -> Path:
        """Copy a JSON fixture from scripts/livecheck/fixtures into config/csbox."""
        fp = Path(fixture)
        if not fp.is_absolute():
            fp = FIXTURES_DIR / fp
        if not fp.is_file():
            raise FileNotFoundError(f'fixture not found: {fp}')
        target = name or fp.name
        return self.write_config(target, fp.read_bytes())


def _smoke_main(argv: Sequence[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument('--smoke', action='store_true', help='launch, wait, run /csbox info, stop')
    ap.add_argument('--server-dir', default=str(DEFAULT_SERVER_DIR))
    ap.add_argument('--run-id', default=None)
    ap.add_argument('--port', type=int, default=None)
    ap.add_argument('--memory', default=None, help='e.g. 2G (overrides user_jvm_args.txt)')
    ap.add_argument('--timeout', type=float, default=300.0)
    ap.add_argument('--fixture', default='lc_plain.json')
    ap.add_argument('--no-fixture', action='store_true')
    ap.add_argument('--keep-running', action='store_true')
    args = ap.parse_args(argv)
    if not args.smoke:
        ap.print_help()
        return 2
    run_id = _safe_run_id(args.run_id or ('smoke-' + time.strftime('%Y%m%d-%H%M%S')))
    srv = DedicatedServer(args.server_dir, run_id=run_id, port=args.port, memory=args.memory,
                          startup_timeout=args.timeout)
    print(f'[smoke] server_dir={srv.server_dir}')
    print(f'[smoke] run_id={srv.run_id} port={srv.port} log={srv.log_path}')
    fixture_path = None
    if not args.no_fixture and args.fixture:
        fp = Path(args.fixture)
        if not fp.is_absolute():
            fp = FIXTURES_DIR / fp
        if not fp.is_file():
            raise SystemExit(f'[smoke] fixture not found: {fp}')
        fixture_path = srv.apply_fixture(fp)
        print(f'[smoke] fixture -> {fixture_path}')
        prices_fp = FIXTURES_DIR / '_prices.json'
        if prices_fp.is_file():
            print(f'[smoke] prices fixture -> {srv.apply_fixture(prices_fp)}')
    fixture_stem = Path(fixture_path).stem if fixture_path else None
    result: dict[str, Any] = {
        'run_id': run_id,
        'server_dir': str(srv.server_dir),
        'port': srv.port,
        'fixture_written': str(fixture_path) if fixture_path else None,
        'log_path': str(srv.log_path),
        'latest_log_copy': str(srv.latest_copy_path),
        'summary_path': str(srv.summary_path),
    }
    ok = False
    try:
        srv.start(timeout=args.timeout)
        result['ready_info'] = dict(srv.ready_info)
        print('[smoke] ready:', srv.ready_info)
        info = srv.command('/csbox info', timeout=30.0) or ''
        result['csbox_info_command'] = '/csbox info'
        result['csbox_info_output'] = info
        print('[smoke] /csbox info output:\n' + info)
        low = info.lower()
        info_ok = ('unknown or incomplete command' not in low
                   and 'unknown command' not in low)
        if fixture_stem:
            info_ok = info_ok and fixture_stem.lower() in low and 'no box load errors' in low
        ok = (('done' in srv.ready_info.get('done_line', '').lower())
              and bool(srv.ready_info.get('csgobox_line'))
              and info_ok)
        result['fixture_stem'] = fixture_stem
        result['smoke_ok'] = ok
        result['port_open_after_ready'] = port_open(srv.port)
        srv.evidence['csbox_info_output'] = info
    except Exception as e:
        result['error'] = f'{type(e).__name__}: {e}'
        result['smoke_ok'] = False
        print('[smoke] FAILED:', result['error'])
    finally:
        if srv.is_alive() and not args.keep_running:
            rc = srv.stop()
            result['exit_code'] = rc
            print(f'[smoke] stopped (exit code {rc})')
        elif srv.is_alive():
            result['left_running_pid'] = srv.pid
            print(f'[smoke] left running pid={srv.pid}')
        else:
            result['exit_code'] = srv.exit_code
    SERVER_STATE_DIR.mkdir(parents=True, exist_ok=True)
    report_path = SERVER_STATE_DIR / f'smoke-{run_id}.json'
    report_path.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')
    print(f'[smoke] evidence -> {report_path}')
    print(f'[smoke] stdout log -> {srv.log_path}')
    return 0 if ok else 1


if __name__ == '__main__':
    raise SystemExit(_smoke_main())
