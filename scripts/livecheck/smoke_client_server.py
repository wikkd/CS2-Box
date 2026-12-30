#!/usr/bin/env python3
"""Real dev client + dedicated server smoke (Windows / macOS).

Uses DevPlatform to back up run dirs, stage the universal LiveBridge jar on the
client, start runServer + runClient (--quickPlayMultiplayer), then query the
LiveBridge HTTP API for the loaded mod list and current screen. Stops both
processes and restores the original run dirs on exit.

Usage:
  python3 scripts/livecheck/smoke_client_server.py --platform v1_21_1 \
      --bridge-jar build/livecheck/bridge_universal/v1_21_1/csbox-livebridge-universal-0.1.0.jar
"""
from __future__ import annotations

import argparse
import json
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
from dev_platform import DevPlatform, _http_json  # noqa: E402


def main() -> int:
    ap = argparse.ArgumentParser(description='CS2-Box real client + server smoke')
    ap.add_argument('--platform', default='v1_21_1')
    ap.add_argument('--bridge-jar', default=None)
    ap.add_argument('--out', default=None)
    ap.add_argument('--timeout', type=float, default=360.0)
    ap.add_argument('--bridge-port', type=int, default=41522)
    ap.add_argument('--keep', action='store_true', help='keep staged run dirs / backups')
    args = ap.parse_args()

    root = HERE.parent.parent
    bridge_jar = Path(args.bridge_jar) if args.bridge_jar else (
        root / 'build' / 'livecheck' / 'bridge_universal' / args.platform /
        'csbox-livebridge-universal-0.1.0.jar')
    if not bridge_jar.is_file():
        raise SystemExit(f'bridge jar missing: {bridge_jar} (run bridge_universal/build.py first)')

    run_id = f'smoke-cs-{args.platform}-{time.strftime("%Y%m%d-%H%M%S")}'
    d = DevPlatform(args.platform, run_id=run_id, out_dir=args.out,
                    bridge_port=args.bridge_port, launch_mode='auto')
    result: dict = {'platform': args.platform, 'run_id': run_id, 'bridge_jar': str(bridge_jar)}
    ok = False
    try:
        d.backup()
        d.configure_server()
        orig_client = d.list_original_mods('client')
        staged = d.install_mods_split(client_jars=list(orig_client) + [bridge_jar],
                                     server_jars=list(orig_client))
        result['staged_mods'] = staged
        srv = d.start_server(timeout=args.timeout)
        result['server'] = {k: srv.get(k) for k in ('pid', 'elapsed_seconds', 'done_line', 'csbox_line', 'rcon_ready')}
        print('[smoke] server ready:', srv.get('done_line'), '|', srv.get('csbox_line'))
        cli = d.start_client(quick_play='multiplayer', username='LiveTest', timeout=args.timeout)
        result['client'] = {k: cli.get(k) for k in ('pid', 'elapsed_seconds', 'joined_by', 'backend', 'args')}
        print('[smoke] client ready in', cli.get('elapsed_seconds'), 's |', cli.get('joined_by'))

        base = f'http://127.0.0.1:{args.bridge_port}'
        for _ in range(20):
            state = _http_json(base + '/state', timeout=5)
            if state is not None:
                break
            time.sleep(1)
        else:
            raise RuntimeError('LiveBridge /state did not respond')
        result['bridge_state'] = state
        mods = [str(m) for m in (state.get('mods') or [])]
        result['csbox_loaded'] = any('csgobox' in m.lower() for m in mods)
        result['bridge_loaded'] = any('livebridge' in m.lower() for m in mods)
        print('[smoke] bridge state:', json.dumps({
            'screen': state.get('screen'), 'player': state.get('player'),
            'mods': mods[:20], 'csbox_loaded': result['csbox_loaded'],
            'bridge_loaded': result['bridge_loaded'],
        }, ensure_ascii=False))
        ok = bool(result['csbox_loaded'] and result['bridge_loaded'])
    except Exception as exc:
        result['error'] = f'{type(exc).__name__}: {exc}'
        print('[smoke] FAILED:', result['error'], file=sys.stderr)
    finally:
        try:
            if d.is_client_alive():
                result['client_exit'] = d.stop_client(timeout=30.0)
        except Exception as exc:
            result['client_stop_error'] = str(exc)
            d.kill_all_mc()
        try:
            if d.is_server_alive():
                result['server_exit'] = d.stop_server(timeout=60.0)
        except Exception as exc:
            result['server_stop_error'] = str(exc)
            d.kill_all_mc()
        if not args.keep:
            try:
                result['restored'] = d.restore()
            except Exception as exc:
                result['restore_error'] = str(exc)
        result['ok'] = ok
        out_path = d.out_dir / 'smoke-client-server.json'
        d.out_dir.mkdir(parents=True, exist_ok=True)
        out_path.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')
        print('[smoke] result ->', out_path)
    print('[smoke] PASS' if ok else '[smoke] FAIL')
    return 0 if ok else 1


if __name__ == '__main__':
    raise SystemExit(main())
