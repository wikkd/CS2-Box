#!/usr/bin/env python3
"""Real-client launcher for CS2-Box livecheck (D:\\minceraft production-style instance)."""
from __future__ import annotations

import json, lzma, os, re, shlex, shutil, signal, socket, subprocess, sys, time, urllib.request, urllib.error
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
CLIENT_ROOT = Path(os.environ.get('CSBOX_REAL_CLIENT', r'D:\minceraft'))
GAME_DIR = CLIENT_ROOT / '.minecraft' / 'versions' / '1.21.1-NeoForge'
MODS_DIR = GAME_DIR / 'mods'
CONFIG_DIR = GAME_DIR / 'config' / 'csbox'
LOGS_DIR = GAME_DIR / 'logs'
BUILD_DIR = ROOT / 'build' / 'livecheck'
BACKUP_DIR = BUILD_DIR / 'backup'
BRIDGE_PORT = 41521
BRIDGE_JAR = BUILD_DIR / 'bridge' / 'csbox-livebridge-0.1.0.jar'


def _parse_windows_cmd(s: str) -> list[str]:
    """Split a Windows command line as logged by HMCL (quotes preserved by shlex with posix=False)."""
    out, cur, in_q = [], [], False
    for ch in s:
        if ch == '"':
            in_q = not in_q
            cur.append(ch)
        elif ch == ' ' and not in_q:
            if cur:
                tok = ''.join(cur)
                if tok.startswith('"') and tok.endswith('"'):
                    tok = tok[1:-1]
                out.append(tok)
                cur = []
        else:
            cur.append(ch)
    if cur:
        tok = ''.join(cur)
        if tok.startswith('"') and tok.endswith('"'):
            tok = tok[1:-1]
        out.append(tok)
    return out


def extract_launch_template() -> list[str]:
    """Extract the most recent HMCL launch command from D:\\minceraft\\.hmcl\\logs, then cache it."""
    cached = BUILD_DIR / 'launch_template.json'
    logs = sorted((CLIENT_ROOT / '.hmcl' / 'logs').glob('*.log.xz'), key=lambda p: p.stat().st_mtime, reverse=True)
    for f in logs:
        try:
            text = lzma.open(f, 'rt', encoding='utf-8', errors='replace').read()
        except Exception:
            continue
        m = re.search(r'Launched process: (.+)$', text, re.M)
        if not m:
            continue
        args = _parse_windows_cmd(m.group(1).strip())
        if args and args[0].lower().endswith(('javaw.exe', 'java.exe')):
            cached.parent.mkdir(parents=True, exist_ok=True)
            cached.write_text(json.dumps(args, ensure_ascii=False, indent=2), encoding='utf-8')
            return args
    if cached.is_file():
        return json.loads(cached.read_text(encoding='utf-8'))
    raise RuntimeError('no HMCL launch command found; cannot launch real client')


def _replace_arg(args: list[str], key: str, value: str) -> list[str]:
    args = list(args)
    for i, a in enumerate(args):
        if a == key and i + 1 < len(args):
            args[i + 1] = value
            return args
    args.extend([key, value])
    return args


def build_launch_args(template: list[str], username: str, quick_play: str | None = None,
                      world: str | None = None, server_addr: str | None = None,
                      width: int = 854, height: int = 480, bridge_port: int = BRIDGE_PORT,
                      extra_jvm: list[str] | None = None) -> list[str]:
    args = list(template)
    args[0] = r'C:\Users\FrostStarInquire\.jdks\ms-21.0.9\bin\java.exe'
    # drop stale quickPlay args from template (none expected, but be safe)
    args = [a for a in args if not a.startswith('--quickPlay')]
    args = _replace_arg(args, '--username', username)
    args = _replace_arg(args, '--width', str(width))
    args = _replace_arg(args, '--height', str(height))
    # make stdout/stderr UTF-8 and expose helper port
    for prop in ('-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', '-Dstderr.encoding=UTF-8'):
        if prop not in args:
            args.insert(1, prop)
    port_arg = f'-Dcsbox.livebridge.port={bridge_port}'
    if port_arg not in args:
        args.insert(1, port_arg)
    for j in (extra_jvm or []):
        if j not in args:
            args.insert(1, j)
    if quick_play == 'multiplayer':
        args.extend(['--quickPlayMultiplayer', server_addr or '127.0.0.1:25565'])
    elif quick_play == 'singleplayer':
        args.extend(['--quickPlaySingleplayer', world or 'livecheck_world'])
    return args


def port_open(port: int, host: str = '127.0.0.1', timeout: float = 0.5) -> bool:
    try:
        with socket.create_connection((host, port), timeout=timeout):
            return True
    except OSError:
        return False


class RealClient:
    def __init__(self, *, csgobox_jar: str | Path | None = None, optional_mods: list[str | Path] | None = None,
                 bridge_jar: str | Path | None = BRIDGE_JAR, username: str = 'LiveTest',
                 bridge_port: int = BRIDGE_PORT, out_dir: Path | None = None, backup: bool = True):
        self.template = extract_launch_template()
        self.bridge_port = bridge_port
        self.username = username
        self.out_dir = Path(out_dir or (BUILD_DIR / 'runs' / time.strftime('%Y%m%d-%H%M%S')))
        self.out_dir.mkdir(parents=True, exist_ok=True)
        self.proc: subprocess.Popen | None = None
        self.log_path = self.out_dir / 'client-stdout.log'
        self.latest_log = LOGS_DIR / 'latest.log'
        self.crash_dir = GAME_DIR / 'crash-reports'
        self.backup = backup
        self._mods_backup_zip = BACKUP_DIR / 'mods-original.zip'
        self._config_backup = BACKUP_DIR / 'client-config-csbox'
        self._prepared = False
        self.csgobox_jar = Path(csgobox_jar) if csgobox_jar else self._default_csgobox_jar()
        self.optional_mods = [Path(p) for p in (optional_mods or [])]
        self.bridge_jar = Path(bridge_jar) if bridge_jar else None

    @staticmethod
    def _default_csgobox_jar() -> Path:
        installed = MODS_DIR / 'csgobox-1.21.1-2.1.0.jar'
        libs = sorted((ROOT / 'v1_21_1' / 'build' / 'libs').glob('csgobox-1.21.1-*.jar'), key=lambda p: p.stat().st_mtime, reverse=True)
        if libs and installed.is_file():
            return libs[0] if libs[0].stat().st_mtime > installed.stat().st_mtime else installed
        return libs[0] if libs else installed

    def _backup_original(self):
        BACKUP_DIR.mkdir(parents=True, exist_ok=True)
        if not self._mods_backup_zip.exists():
            import zipfile
            with zipfile.ZipFile(self._mods_backup_zip, 'w', zipfile.ZIP_DEFLATED) as z:
                for p in sorted(MODS_DIR.glob('*')):
                    if p.is_file():
                        z.write(p, p.name)
        if not self._config_backup.exists():
            if CONFIG_DIR.exists():
                shutil.copytree(CONFIG_DIR, self._config_backup)
            else:
                self._config_backup.mkdir(parents=True, exist_ok=True)

    def prepare_mods(self):
        """Backup original mods/config once, then stage exactly the mods for this run."""
        if self.backup:
            self._backup_original()
        if not self.csgobox_jar.is_file():
            raise FileNotFoundError(f'csgobox jar missing: {self.csgobox_jar}')
        # keep dependency mods (cloth-config) from original backup; do not keep TLM etc.
        import zipfile
        deps = []
        with zipfile.ZipFile(self._mods_backup_zip) as z:
            for n in z.namelist():
                if n.startswith('cloth-config') and n.endswith('.jar'):
                    deps.append(n)
        staged: list[tuple[Path, str]] = []
        if deps:
            for n in deps:
                with zipfile.ZipFile(self._mods_backup_zip) as z:
                    data = z.read(n)
                tmp = self.out_dir / n
                tmp.write_bytes(data)
                staged.append((tmp, n))
        else:
            raise RuntimeError('no cloth-config in original mods backup')
        staged.append((self.csgobox_jar, self.csgobox_jar.name))
        if self.bridge_jar and self.bridge_jar.is_file():
            staged.append((self.bridge_jar, self.bridge_jar.name))
        for i, p in enumerate(self.optional_mods):
            if not p.is_file():
                raise FileNotFoundError(f'optional mod missing: {p}')
            # keep original filename; optional load-order shuffle via prefix in caller-provided name
            staged.append((p, p.name))
        if MODS_DIR.exists():
            for p in MODS_DIR.iterdir():
                if p.is_file():
                    p.unlink()
                elif p.is_dir():
                    shutil.rmtree(p)
        MODS_DIR.mkdir(parents=True, exist_ok=True)
        for src, name in staged:
            shutil.copy2(src, MODS_DIR / name)
        self.staged_mods = [name for _, name in staged]
        self._prepared = True
        return self.staged_mods

    def restore_original(self):
        """Restore user's original mods and client config/csbox from backup."""
        import zipfile
        if not self._mods_backup_zip.exists():
            return
        if MODS_DIR.exists():
            for p in MODS_DIR.iterdir():
                if p.is_file():
                    p.unlink()
                elif p.is_dir():
                    shutil.rmtree(p)
        with zipfile.ZipFile(self._mods_backup_zip) as z:
            z.extractall(MODS_DIR)
        if self._config_backup.exists():
            if CONFIG_DIR.exists():
                shutil.rmtree(CONFIG_DIR)
            shutil.copytree(self._config_backup, CONFIG_DIR)
        self._prepared = False

    def start(self, quick_play: str | None = None, world: str | None = None,
              server_addr: str | None = None, width: int = 854, height: int = 480,
              timeout_bridge: float = 150.0) -> bool:
        if port_open(self.bridge_port):
            raise RuntimeError(f'bridge port {self.bridge_port} already in use')
        args = build_launch_args(self.template, self.username, quick_play, world, server_addr,
                                 width, height, self.bridge_port)
        self.out_dir.mkdir(parents=True, exist_ok=True)
        f = open(self.log_path, 'wb')
        self.proc = subprocess.Popen(args, cwd=str(CLIENT_ROOT), stdout=f, stderr=subprocess.STDOUT,
                                     creationflags=subprocess.CREATE_NEW_PROCESS_GROUP if os.name == 'nt' else 0)
        self._log_f = f
        return self.wait_bridge(timeout_bridge)

    def wait_bridge(self, timeout: float = 150.0) -> bool:
        end = time.time() + timeout
        while time.time() < end:
            if self.proc and self.proc.poll() is not None:
                return False
            try:
                self.state(timeout=2.0)
                return True
            except Exception:
                time.sleep(1.0)
        return False

    def _http(self, method: str, path: str, payload: dict | None = None, timeout: float = 30.0) -> dict:
        url = f'http://127.0.0.1:{self.bridge_port}{path}'
        data = None if payload is None else json.dumps(payload, ensure_ascii=False).encode('utf-8')
        req = urllib.request.Request(url, data=data, method=method,
                                     headers={'Content-Type': 'application/json'})
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read().decode('utf-8', errors='replace'))

    def state(self, timeout: float = 30.0) -> dict:
        return self._http('GET', '/state', timeout=timeout)

    def action(self, action: str, **kwargs) -> dict:
        payload = {'action': action, **kwargs}
        return self._http('POST', '/action', payload, timeout=40.0)

    def command(self, cmd: str) -> dict:
        return self.action('command', command=cmd)

    def wait_for(self, predicate, timeout: float = 30.0, interval: float = 0.4, desc: str = 'condition'):
        end = time.time() + timeout
        last = None
        while time.time() < end:
            if self.proc is not None and self.proc.poll() is not None:
                raise RuntimeError(f'client process exited (code {self.proc.returncode})')
            try:
                last = self.state()
                if predicate(last):
                    return last
            except Exception as e:
                last = {'_error': repr(e)}
            time.sleep(interval)
        raise TimeoutError(f'timed out waiting for {desc}; last state={str(last)[:600]}')

    def log_text(self) -> str:
        """Read the live client log. Our direct java.exe launch captures stdout
        to log_path; fall back to latest.log when it is newer (HMCL launch)."""
        candidates = []
        if self.log_path.is_file() and self.log_path.stat().st_size > 0:
            candidates.append(self.log_path)
        if self.latest_log.is_file():
            candidates.append(self.latest_log)
        if not candidates:
            return ''
        p = max(candidates, key=lambda q: q.stat().st_mtime)
        raw = p.read_bytes()
        for enc in ('utf-8', 'gb18030'):
            try:
                return raw.decode(enc)
            except UnicodeDecodeError:
                pass
        return raw.decode('utf-8', errors='replace')

    def wait_log(self, pattern: str, timeout: float = 60.0, since: int = 0, flags: int = 0):
        rx = re.compile(pattern, flags)
        end = time.time() + timeout
        while time.time() < end:
            text = self.log_text()[since:]
            m = rx.search(text)
            if m:
                return m
            time.sleep(0.5)
        raise TimeoutError(f'log pattern not seen: {pattern}')

    def has_crash(self, since: float) -> Path | None:
        if not self.crash_dir.exists():
            return None
        for p in sorted(self.crash_dir.glob('crash-*.txt'), key=lambda p: p.stat().st_mtime, reverse=True):
            if p.stat().st_mtime >= since:
                return p
        return None

    def stop(self, timeout: float = 20.0):
        if self.proc is None:
            return
        try:
            if self.proc.poll() is None:
                try:
                    self.action('stop')
                except Exception:
                    pass
        except Exception:
            pass
        try:
            self.proc.wait(timeout=timeout)
        except Exception:
            if self.proc.poll() is None:
                subprocess.run(['taskkill', '/PID', str(self.proc.pid), '/T', '/F'], capture_output=True)
                try:
                    self.proc.wait(timeout=10)
                except Exception:
                    pass
        try:
            self._log_f.close()
        except Exception:
            pass

    def close(self):
        self.stop()
        if self.backup:
            self.restore_original()


if __name__ == '__main__':
    t = extract_launch_template()
    print('template args:', len(t), 'main:', t[-3:] if len(t) >= 3 else t)
    print('java:', t[0])
    print('gameDir:', [a for a in t if 'gameDir' in a or '1.21.1-NeoForge' in a][:3])
