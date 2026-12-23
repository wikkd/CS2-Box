#!/usr/bin/env python3
"""CS2-Box LiveCheck — 指定平台 dev 专用服 + 客户端同步全场景。

用 universal LiveBridge + DevPlatform，先服务器后客户端，复用 1.21.1 的 sync_scenarios
（S1 join / reload / text / open / wear / pity / capped / terminal / storage / recycler /
bulk / upgrade / server_commands）。要求 client_dir 与 server_dir 分离（如 v26_1_2/v26_2）。
"""
from __future__ import annotations
import argparse, json, sys, time, traceback
from pathlib import Path
HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
sys.path.insert(0, str(HERE))
import dev_platform as dp
from report import Reporter
import run_livecheck as rl
import sync_scenarios as ss

class BridgeClient:
    def __init__(self, br, p): self.br = br; self.p = p
    def state(self): return self.br.state()
    def action(self, action, **kw): return self.br.action(action, **kw)
    def wait_for(self, pred, timeout=20.0, desc='condition'): return self.br.wait_for(pred, timeout=timeout, desc=desc)
    def log_text(self): return self.p.read_client_log('both')

class ServerAdapter:
    def __init__(self, p): self.p = p; self.csbox_config_dir = p.server_dir / 'config' / 'csbox'
    def command(self, cmd, timeout=20.0):
        c = str(cmd).strip()
        while c.startswith('/'): c = c[1:]
        return self.p.rcon(c, timeout=timeout)
    def _path(self, name):
        # Mirrors DedicatedServer._config_path: bare names live in config/csbox/,
        # names containing a path separator (e.g. 'csbox/text/lc_text.json' or
        # 'csbox/text/...') are relative to config/.
        nm = str(name)
        if ('/' in nm or '\\' in nm):
            return self.p.server_dir / 'config' / nm
        return self.csbox_config_dir / nm
    def write_config(self, name, data):
        q = self._path(name); q.parent.mkdir(parents=True, exist_ok=True)
        q.write_text(data if isinstance(data, str) else json.dumps(data, ensure_ascii=False, indent=2), encoding='utf-8')
        return q
    def read_config(self, name):
        return self._path(name).read_text(encoding='utf-8')
    def read_log(self): return self.p.read_server_log('both')

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--platform', default='v26_1_2')
    ap.add_argument('--out', default=None)
    ap.add_argument('--seed', type=int, default=20261223)
    ap.add_argument('--client-timeout', type=float, default=420.0)
    ap.add_argument('--server-timeout', type=float, default=300.0)
    ap.add_argument('--scenarios', default='all')
    ap.add_argument('--pause', type=float, default=0.0, help='sleep seconds between scenarios')
    args = ap.parse_args()
    mod = args.platform
    out_dir = Path(args.out) if args.out else (ROOT / 'build' / 'livecheck' / f'sync-{mod}-{time.strftime("%Y%m%d-%H%M%S")}')
    out_dir = out_dir if out_dir.is_absolute() else ROOT / out_dir
    out_dir.mkdir(parents=True, exist_ok=True)
    meta = {'platform': mod, 'mode': 'sync-dev', 'seed': args.seed, 'bridge': 'universal 0.1.0'}
    rep = Reporter(out_dir, args.seed, meta)
    p = dp.DevPlatform(mod, run_id=out_dir.name, out_dir=out_dir, backup_dir=out_dir / 'backup',
                       server_port=25566, rcon_port=25577, bridge_port=41522, check_concurrency=False)
    br = None; client = None; server = None
    try:
        bridge = ROOT / 'build' / 'livecheck' / 'bridge_universal' / mod / 'csbox-livebridge-universal-0.1.0.jar'
        if not bridge.is_file(): raise FileNotFoundError(bridge)
        p.backup()
        orig_client = p.list_original_mods('client')
        orig_server = p.list_original_mods('server')
        print(f'[{mod}] client mods={len(orig_client)} server mods={len(orig_server)}', flush=True)
        # Use the client's optional set on both sides so dedicated server registries match;
        # dev-only client utilities remain harmless.
        p.install_mods_split(client_jars=list(orig_client) + [bridge], server_jars=list(orig_client))
        try:
            p.install_config(mode='sync', client=True, server=True)
        except ValueError as e:
            rep.check('sync', 'sync fixtures（client/server 分离目录）', False, str(e)); raise
        p.configure_server(port=25566, rcon_port=25577, rcon_password='csboxdev', level_name='livecheck_world', online_mode=False)
        t0 = time.time()
        ready = p.start_server(timeout=args.server_timeout, require_csbox=True, check_concurrency=False)
        server = p
        rep.check('sync', '专用服务端启动（direct + RCON）', True, f'{time.time()-t0:.0f}s; {ready.get("done_line")}; {ready.get("csbox_line")}')
        info = p.rcon('csbox info', timeout=20) or ''
        rep.check('sync', '服务端加载测试箱子', 'lc_plain' in info, info.splitlines()[0][:200] if info else 'empty')
        t1 = time.time()
        cready = p.start_client(quick_play='multiplayer', server_addr='127.0.0.1:25566', username='LiveTest', timeout=args.client_timeout, check_concurrency=False)
        client = p
        try:
            from win_focus import focus_pid
            time.sleep(0.6); focus_pid(int(cready.get('pid') or 0))
            _client_pid = int(cready.get('pid') or 0)
        except Exception as _fe:
            print('focus err', _fe); _client_pid = 0
        br = rl_release = None
        import urllib.request
        class _B:
            def __init__(s): s.base='http://127.0.0.1:41522'
            def get(s,path,timeout=30):
                with urllib.request.urlopen(s.base+path, timeout=timeout) as r: return json.loads(r.read().decode('utf-8','replace'))
            def action(s, action, **kw):
                o={'action':action}; o.update(kw); req=urllib.request.Request(s.base+'/action',data=json.dumps(o).encode('utf-8'),headers={'Content-Type':'application/json'})
                with urllib.request.urlopen(req, timeout=60) as r: return json.loads(r.read().decode('utf-8','replace'))
            def state(s): return s.get('/state')
            def wait_for(s,pred,timeout=20.0,desc='condition'):
                end=time.time()+timeout; last=None
                while time.time()<end:
                    try:
                        last=s.state()
                        if pred(last): return last
                    except Exception: pass
                    time.sleep(0.4)
                raise TimeoutError(f'{desc}; screen={last.get("screen_class") if last else None}')
        br = _B()
        st = br.wait_for(lambda s: s.get('inWorld') and s.get('player'), timeout=60, desc='joined server world')
        rep.check('sync', '真实客户端进入专用服世界', True, f'{time.time()-t1:.0f}s player={(st.get("player") or {}).get("name")} dim={st.get("dimension")}')
        cli = BridgeClient(br, p); srv = ServerAdapter(p)
        ctx = rl.SyncContext(cli, srv, rep, args.seed)
        ctx.client_config_dir = p.client_dir / 'config' / 'csbox'
        ctx.expected_modids = []
        # verify client config is the decoy view before join scenarios
        rest = [ss.scenario_sync_reload, ss.scenario_sync_text, ss.scenario_open_plain,
                ss.scenario_open_keyed, ss.scenario_wear, ss.scenario_pity, ss.scenario_capped,
                ss.scenario_terminal, ss.scenario_storage, ss.scenario_recycler,
                ss.scenario_bulk, ss.scenario_upgrade, ss.scenario_server_commands]
        fns = [ss.scenario_sync_join] + rest
        if args.scenarios != 'all':
            wanted = set(args.scenarios.split(',')); fns = [f for f in fns if f.__name__.replace('scenario_','') in wanted]
        order = [f.__name__.replace('scenario_','') for f in fns]
        (out_dir / 'scenario_order.json').write_text(json.dumps(order, ensure_ascii=False, indent=2), encoding='utf-8')
        print('[sync] order:', order, flush=True)
        for fn in fns:
            try:
                from win_focus import focus_pid
                if _client_pid: focus_pid(_client_pid)
            except Exception: pass
            name = fn.__name__.replace('scenario_','')
            print(f'\n--- sync scenario: {name} ---', flush=True); t = time.time()
            try:
                fn(ctx)
            except Exception as e:
                rep.check('sync', f'{name} 异常', False, f'{type(e).__name__}: {e}'); traceback.print_exc()
                try:
                    from livecheck_util import close_screen; close_screen(cli)
                except Exception: pass
            print(f'--- {name} done {time.time()-t:.1f}s ---', flush=True)
            if name == 'sync_text':
                try:
                    _cg = (br.state().get('csgobox') or {})
                    print('DEBUG textBlocks:', json.dumps(_cg.get('textBlocks'), ensure_ascii=False)[:1200], flush=True)
                except Exception as _de: print('DEBUG state err', _de)
            if args.pause > 0: time.sleep(args.pause)
        clog = cli.log_text()
        rep.check('sync', '客户端全程无崩溃/无注册表失配', ('Failed to synchronize registry data' not in clog and 'Minecraft Crash Report' not in clog), 'log bytes=' + str(len(clog)))
    except Exception as e:
        rep.check('sync', 'sync run 执行', False, f'{type(e).__name__}: {e}'); traceback.print_exc()
    finally:
        try:
            if client is not None: p.stop_client(timeout=30)
        except Exception as e: print('stop_client err', e)
        try:
            if server is not None: p.stop_server(timeout=60)
        except Exception as e: print('stop_server err', e)
        try: p.restore()
        except Exception as e: print('restore err', e)
        try:
            jp, mp = rep.finish()
            print('REPORT', mp, rep.counts(), flush=True)
        except Exception as e: print('finish err', e)

if __name__ == '__main__': main()
