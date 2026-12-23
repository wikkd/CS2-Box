#!/usr/bin/env python3
"""CS2-Box LiveCheck — real production-style client (D:\\minceraft) runtime suite.

Modes:
  boot  : seeded permutations of adapted integration mods, real client + copied
          singleplayer world, screen smoke (classic / terminal / recycler / crate)
  sync  : dedicated NeoForge server + real client; join/reload/config/text/packet
          sync and core feature E2E
  all   : boot then sync
"""
from __future__ import annotations
import argparse, hashlib, json, os, random, shutil, sys, time, traceback
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
sys.path.insert(0, str(HERE))

from client_session import (RealClient, BUILD_DIR, BACKUP_DIR, GAME_DIR, MODS_DIR, CONFIG_DIR, CLIENT_ROOT, port_open)
from integration_units import UNITS, UNIT_MODIDS, expand_units, stage_units
from report import Reporter
from livecheck_util import (
    simple_screen, wait_screen, wait_no_screen, inv_counts, box_ids, box_names, text_markers,
    close_screen, click, classic_open_xy, terminal_boot_open_xy, bulk_open_xy,
    find_hotbar_item, wait_hotbar_item, select_slot, command, loaded_mods,
)
from server_session import DedicatedServer, DEFAULT_SERVER_DIR

FIXTURES = HERE / 'fixtures'
POOL = BUILD_DIR / 'mods'
CLOTH_JAR = POOL / 'cloth-config-15.0.166-neoforge.jar'
BRIDGE_JAR = BUILD_DIR / 'bridge' / 'csbox-livebridge-0.1.0.jar'
OLD_JAR = BUILD_DIR / 'csgobox-1.21.1-2.1.1-livecheck.jar'
ORIGINAL_WORLD = GAME_DIR / 'saves' / '新的世界'
TEST_WORLD = GAME_DIR / 'saves' / 'livecheck_world'

ALL_UNITS = list(UNITS.keys())


def sha256(p: Path) -> str:
    h = hashlib.sha256()
    with open(p, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    return h.hexdigest()


def ensure_backup():
    """Create the original-state backup if the harness has not done so yet."""
    import zipfile
    BACKUP_DIR.mkdir(parents=True, exist_ok=True)
    zp = BACKUP_DIR / 'mods-original.zip'
    if not zp.exists():
        with zipfile.ZipFile(zp, 'w', zipfile.ZIP_DEFLATED) as z:
            for p in sorted(MODS_DIR.glob('*')):
                if p.is_file():
                    z.write(p, p.name)
    cb = BACKUP_DIR / 'client-config-csbox'
    if not cb.exists():
        if CONFIG_DIR.exists():
            shutil.copytree(CONFIG_DIR, cb)
        else:
            cb.mkdir(parents=True)
    if not ORIGINAL_WORLD.exists():
        raise RuntimeError(f'original world missing: {ORIGINAL_WORLD}')


def reset_test_world():
    if TEST_WORLD.exists():
        shutil.rmtree(TEST_WORLD)
    shutil.copytree(ORIGINAL_WORLD, TEST_WORLD)


def install_client_config(mode: str):
    """Replace client config/csbox with fixtures. mode='sync' adds decoys."""
    if CONFIG_DIR.exists():
        shutil.rmtree(CONFIG_DIR)
    CONFIG_DIR.mkdir(parents=True)
    if mode == 'sync':
        # Deliberately minimal client-local state: one decoy box, one stale
        # same-named file and a one-key price table. Everything else must
        # arrive via PacketSyncConfigFiles + PacketSyncBoxDefinitions.
        shutil.copy2(FIXTURES / 'client-only' / 'lc_client_only.json', CONFIG_DIR / 'lc_client_only.json')
        stale = json.loads((FIXTURES / 'lc_sync.json').read_text(encoding='utf-8'))
        stale['name'] = 'CLIENT STALE'
        (CONFIG_DIR / 'lc_sync.json').write_text(json.dumps(stale, ensure_ascii=False, indent=2), encoding='utf-8')
        (CONFIG_DIR / '_prices.json').write_text(json.dumps({'minecraft:apple': 999}, indent=2), encoding='utf-8')
        return
    for p in sorted(FIXTURES.glob('*.json')):
        shutil.copy2(p, CONFIG_DIR / p.name)
    if (FIXTURES / 'text').is_dir():
        shutil.copytree(FIXTURES / 'text', CONFIG_DIR / 'text')


def install_server_fixtures(srv: DedicatedServer):
    cfg = srv.csbox_config_dir
    if cfg.exists():
        shutil.rmtree(cfg)
    cfg.mkdir(parents=True, exist_ok=True)
    for p in sorted(FIXTURES.glob('*.json')):
        shutil.copy2(p, cfg / p.name)
    if (FIXTURES / 'text').is_dir():
        shutil.copytree(FIXTURES / 'text', cfg / 'text')


def server_expected_ids() -> list[str]:
    out = []
    for p in sorted(FIXTURES.glob('*.json')):
        if p.name.startswith('_'):
            continue
        out.append('csgobox:' + p.stem)
    return out


def _log_tail(text: str, n: int = 8) -> str:
    return '\n'.join(text.splitlines()[-n:])


def _safe_screen(client):
    try:
        return _safe_screen(client)
    except Exception as e:
        return f'<unreachable: {type(e).__name__}>'


class SyncContext:
    def __init__(self, client: RealClient, srv: DedicatedServer, rep: Reporter, seed: int):
        self.client = client
        self.srv = srv
        self.rep = rep
        self.seed = seed
        self.expected_box_ids = server_expected_ids()
        self.expected_modids = []
        self.client_config_dir = CONFIG_DIR

    @staticmethod
    def _last_line(text: str, needle: str) -> str:
        for ln in reversed((text or '').splitlines()):
            if needle in ln:
                return ln[-260:]
        return ''

    def player_block_pos(self):
        p = (self.client.state().get('player') or {})
        return int(float(p.get('x', 0)) // 1), int(float(p.get('y', 64)) // 1), int(float(p.get('z', 0)) // 1)

    def server_cmd(self, cmd: str, *, timeout: float = 20.0) -> str:
        return self.srv.command(cmd, timeout=timeout) or ''

    def clear_player(self, timeout: float = 15.0):
        self.server_cmd('/clear LiveTest')
        try:
            self.client.wait_for(lambda s: int((s.get('inventorySummary') or {}).get('totalItems', 0)) == 0,
                                 timeout=timeout, desc='inventory cleared')
        except TimeoutError:
            # maybe clear command named a different player; try @a
            self.server_cmd('/clear @a')
            time.sleep(1.0)

    def give_box(self, box_stem: str, *, count: int = 1, key: str | None = None):
        out = self.server_cmd(f'/csbox give LiveTest csgobox:{box_stem} {count}')
        if 'Gave' not in out and 'gave' not in out.lower():
            # command may still succeed silently in some locales; rely on hotbar poll
            pass
        if key:
            self.server_cmd(f'/give LiveTest {key} 1')
        st, slot = wait_hotbar_item(self.client, box_id=f'csgobox:{box_stem}', timeout=20)
        return st, slot

    def close(self):
        close_screen(self.client)


def _smoke_screens(client: RealClient, rep: Reporter, section: str) -> dict:
    """Open the four GUI families via real interaction paths; returns outcome flags."""
    outcome = {}
    try:
        client.wait_for(lambda s: s.get('inWorld') and s.get('player') is not None and
                                  simple_screen(s) is None, timeout=180, desc='in world')
        # settle into survival / daytime / no weather & clear inventory after world load
        for cmd in ('/gamemode survival @s', '/time set day', '/gamerule doDaylightCycle false',
                    '/gamerule doMobSpawning false', '/gamerule doWeatherCycle false', '/weather clear',
                    '/clear @s', '/csbox reload'):
            try:
                client.action('command', command=cmd)
            except Exception:
                pass
        time.sleep(0.6)
        client.wait_for(lambda s: 'csgobox:lc_plain' in box_ids(s), timeout=30, desc='fixtures loaded')
    except Exception as e:
        rep.check(section, '进入世界并加载测试箱', False, str(e))
        outcome['join'] = False
        return outcome
    outcome['join'] = True

    # 1) classic CsboxScreen
    try:
        client.action('command', command='/csbox give @s csgobox:lc_plain 1')
        st, slot = wait_hotbar_item(client, box_id='csgobox:lc_plain', timeout=15)
        select_slot(client, slot)
        client.action('use_item')
        st = wait_screen(client, 'CsboxScreen', timeout=20)
        client.wait_for(lambda s: (s.get('screen_snapshot') or {}).get('itemCount', 0) > 0, timeout=15,
                        desc='box items synced')
        rep.check(section, '打开 CsboxScreen（右键箱子）', True,
                  f"itemCount={(st.get('screen_snapshot') or {}).get('itemCount')}")
        outcome['classic'] = True
        close_screen(client)
    except Exception as e:
        rep.check(section, '打开 CsboxScreen（右键箱子）', False, f'{e}; screen={_safe_screen(client)}')
        outcome['classic'] = False
        try: close_screen(client)
        except Exception: pass

    # 2) TerminalBootScreen
    try:
        client.action('command', command='/csbox give @s csgobox:lc_terminal 1')
        st, slot = wait_hotbar_item(client, box_id='csgobox:lc_terminal', timeout=15)
        select_slot(client, slot)
        client.action('use_item')
        st = wait_screen(client, 'TerminalBootScreen', timeout=20)
        rep.check(section, '打开 TerminalBootScreen（终端机）', True,
                  f"itemCount={(st.get('screen_snapshot') or {}).get('itemCount')}")
        outcome['terminal_boot'] = True
        close_screen(client)
    except Exception as e:
        rep.check(section, '打开 TerminalBootScreen（终端机）', False, f'{e}; screen={_safe_screen(client)}')
        outcome['terminal_boot'] = False
        try: close_screen(client)
        except Exception: pass

    # 3) ArmoryRecyclerScreen (the TACZ-less crash screen in the 2.1.0 report)
    try:
        p = client.state().get('player') or {}
        bx, by, bz = int(float(p['x']) // 1) + 2, int(float(p['y']) // 1), int(float(p['z']) // 1)
        client.action('command', command=f'/setblock {bx} {by} {bz} csgobox:armory_recycler replace')
        time.sleep(0.4)
        r = client.action('use_block', x=bx, y=by, z=bz, face='up')
        st = wait_screen(client, 'ArmoryRecyclerScreen', timeout=20)
        rep.check(section, '打开 ArmoryRecyclerScreen（军火回收机）', True, f'screen={simple_screen(st)}')
        outcome['recycler'] = True
        close_screen(client)
    except Exception as e:
        rep.check(section, '打开 ArmoryRecyclerScreen（军火回收机）', False, f'{e}; screen={_safe_screen(client)}')
        outcome['recycler'] = False
        try: close_screen(client)
        except Exception: pass

    # 4) WeaponCrateScreen
    try:
        p = client.state().get('player') or {}
        bx, by, bz = int(float(p['x']) // 1) + 3, int(float(p['y']) // 1), int(float(p['z']) // 1)
        client.action('command', command=f'/setblock {bx} {by} {bz} csgobox:weapon_crate replace')
        time.sleep(0.4)
        client.action('use_block', x=bx, y=by, z=bz, face='up')
        st = wait_screen(client, 'WeaponCrateScreen', timeout=20)
        try:
            st = client.wait_for(lambda s: ((s.get('screen_snapshot') or {}).get('menu') or {}).get('clientTotalStored') is not None,
                                 timeout=10, desc='storage state')
            extra = f"totalStored={((st.get('screen_snapshot') or {}).get('menu') or {}).get('clientTotalStored')}"
        except Exception:
            extra = 'screen opened (storage snapshot pending)'
        rep.check(section, '打开 WeaponCrateScreen（武器箱）', True, extra)
        outcome['weapon_crate'] = True
        close_screen(client)
    except Exception as e:
        rep.check(section, '打开 WeaponCrateScreen（武器箱）', False, f'{e}; screen={_safe_screen(client)}')
        outcome['weapon_crate'] = False
        try: close_screen(client)
        except Exception: pass
    return outcome


def run_boot_trials(args, rep: Reporter, jar: Path):
    """Seeded permutations of adapted integration mods; real client in copied world."""
    rng = random.Random(args.seed)
    trials: list[tuple[str, list[str]]] = []
    if args.trials <= 1:
        trials = [('baseline', [])]
    elif args.trials == 2:
        trials = [('baseline', []), ('user-tlm', ['tlm'])]
    else:
        trials = [('baseline', []), ('user-tlm', ['tlm'])]
        pool = [u for u in ALL_UNITS if u not in ('tlm', 'daffas')]
        for i in range(args.trials - 3):
            k = rng.randint(3, min(6, len(pool)))
            chosen = rng.sample(pool, k)
            # include a unit that may imply tacz; expand happens in stage_units
            trials.append((f'random-{i+1}', chosen))
        if args.trials >= 4:
            trials.append(('all-integration', [u for u in ALL_UNITS if u not in ('daffas',)]))
    print(f'\n=== BOOT TRIALS ({len(trials)}) seed={args.seed} ===', flush=True)
    for i, (label, chosen) in enumerate(trials):
        t0 = time.time()
        section = f'boot[{i}:{label}]'
        order = list(chosen)
        rng.shuffle(order)
        trial_dir = args.out_dir / 'boot' / f'{i:02d}-{label}'
        trial_dir.mkdir(parents=True, exist_ok=True)
        staged_dir = trial_dir / 'mods-staged'
        try:
            pairs = stage_units(chosen, staged_dir, order)
        except Exception as e:
            rep.check(section, '准备联动模组排列', False, str(e))
            continue
        optional = [staged_dir / name for _, name in pairs]
        chosen_expanded = expand_units(chosen)
        plan = {'label': label, 'units_requested': chosen, 'units_expanded': chosen_expanded,
                'order': [u for u in order if u in chosen_expanded], 'jars': [n for _, n in pairs]}
        (trial_dir / 'plan.json').write_text(json.dumps(plan, ensure_ascii=False, indent=2), encoding='utf-8')
        print(f'\n--- boot trial {i}: {label} | units={plan["order"]} jars={len(optional)} ---', flush=True)
        client = RealClient(csgobox_jar=jar, optional_mods=optional, bridge_jar=BRIDGE_JAR,
                            username='LiveTest', out_dir=trial_dir, backup=True)
        try:
            client.prepare_mods()
            install_client_config('boot')
            reset_test_world()
            launched = client.start(quick_play='singleplayer', world='livecheck_world', timeout_bridge=180)
            if not launched:
                crash = client.has_crash(t0 - 2)
                rep.check(section, '客户端启动（Bridge 就绪）', False,
                          f'crash={crash.name if crash else None}; ' + _log_tail(client.log_text(), 4).replace('\n', ' | ')[-500:])
                continue
            st = client.state()
            mods = set(loaded_mods(st))
            expected_modids = []
            for u in chosen_expanded:
                expected_modids.extend(UNIT_MODIDS.get(u, []))
            missing = [m for m in expected_modids if m not in mods]
            rep.check(section, '启动加载模组集合', not missing,
                      f'loaded={len(mods)} expected={len(expected_modids)} missing={missing}')
            out = _smoke_screens(client, rep, section)
            time.sleep(0.8)
            crash = client.has_crash(t0 - 2)
            log = client.log_text()
            # NOTE: optional-mixin "Error loading class ... ClassNotFoundException" warnings are
            # benign; the fatal signature for missing optional preview classes is NoClassDefFoundError.
            fatal = [ln for ln in log.splitlines() if ('NoClassDefFoundError' in ln or
                                                     'Failed to synchronize registry data' in ln or 'Minecraft Crash Report' in ln)]
            rep.check(section, '无崩溃/无缺失可选类', crash is None and not fatal,
                      f'crash={crash.name if crash else None}; fatal={fatal[:2]}')
            rep.check(section, '全部 GUI 冒烟通过', all(out.get(k) for k in ('classic', 'terminal_boot', 'recycler', 'weapon_crate')),
                      str(out))
        except Exception as e:
            rep.check(section, 'boot trial 执行', False, f'{type(e).__name__}: {e}')
            traceback.print_exc()
        finally:
            try: client.stop(timeout=25)
            except Exception: pass
            try:
                if not args.keep:
                    client.restore_original()
            except Exception: pass
        print(f'--- boot trial {i} done in {time.time()-t0:.0f}s ---', flush=True)


def _stage_common_mods(run_dir: Path, chosen_units: list[str], rng: random.Random, jar: Path):
    order = list(chosen_units)
    rng.shuffle(order)
    pairs = stage_units(chosen_units, run_dir / 'mods-staged', order)
    optional = [(run_dir / 'mods-staged' / name) for _, name in pairs]
    if not CLOTH_JAR.is_file():
        raise FileNotFoundError(f'missing {CLOTH_JAR}')
    if not jar.is_file():
        raise FileNotFoundError(f'missing {jar}')
    return [CLOTH_JAR, jar] + optional, order


def run_sync(args, rep: Reporter, jar: Path):
    """Dedicated server + real client: login sync, reload, packets, feature E2E."""
    rng = random.Random(args.seed ^ 0x5EED)
    run_dir = args.out_dir / 'sync'
    run_dir.mkdir(parents=True, exist_ok=True)
    chosen_units = ALL_UNITS if args.sync_all_mods else ['tlm']
    common_jars, order = _stage_common_mods(run_dir, chosen_units, rng, jar)
    expected_modids = []
    for u in expand_units(chosen_units):
        expected_modids.extend(UNIT_MODIDS.get(u, []))
    print(f'\n=== SYNC RUN units={len(expand_units(chosen_units))} jars={len(common_jars)} ===', flush=True)

    srv = DedicatedServer(server_dir=str(DEFAULT_SERVER_DIR), run_id='livecheck-sync')
    print(f'[sync] server port={srv.port} server_dir={srv.server_dir}', flush=True)
    client = None
    try:
        if port_open(srv.port):
            raise RuntimeError(f'server port {srv.port} already in use; stop the other server first')
        srv.install_mods(common_jars, backup=True)
        install_server_fixtures(srv)
        t_srv = time.time()
        srv.start(timeout=args.server_timeout)
        rep.check('sync', '专用服务端启动（Done + CS2 Box）', True,
                  f'{time.time()-t_srv:.0f}s log={srv.log_path.name}')
        # quick server command sanity before client joins
        out = srv.command('/csbox info', timeout=20) or ''
        rep.check('sync', '服务端加载测试箱子', 'lc_plain' in out, _log_tail(out, 1)[:200])

        client = RealClient(csgobox_jar=jar, optional_mods=common_jars[2:], bridge_jar=BRIDGE_JAR,
                            username='LiveTest', out_dir=run_dir / 'client', backup=True)
        client.prepare_mods()
        install_client_config('sync')
        t_cli = time.time()
        launched = client.start(quick_play='multiplayer', server_addr=f'127.0.0.1:{srv.port}', timeout_bridge=240)
        if not launched:
            crash = client.has_crash(t_cli - 2)
            rep.check('sync', '真实客户端启动并连入专用服', False,
                      f'crash={crash.name if crash else None}; ' + _log_tail(client.log_text(), 5).replace('\n', ' | ')[-600:])
            return
        st = client.wait_for(lambda s: s.get('inWorld') and s.get('player') is not None, timeout=180,
                             desc='client joined server world')
        rep.check('sync', '真实客户端进入专用服世界', True,
                  f'{time.time()-t_cli:.0f}s player={(st.get("player") or {}).get("name")} dimension={st.get("dimension")}')

        ctx = SyncContext(client, srv, rep, args.seed)
        ctx.expected_modids = expected_modids
        import sync_scenarios as ss
        # S1 join sync must come first; remaining scenarios are seeded-shuffled
        rest = [ss.scenario_sync_reload, ss.scenario_sync_text, ss.scenario_open_plain,
                ss.scenario_open_keyed, ss.scenario_wear, ss.scenario_pity, ss.scenario_capped,
                ss.scenario_terminal, ss.scenario_storage, ss.scenario_recycler,
                ss.scenario_bulk, ss.scenario_upgrade, ss.scenario_perf,
                ss.scenario_server_commands]
        rng.shuffle(rest)
        order_names = ['sync_join'] + [f.__name__.replace('scenario_', '') for f in rest]
        (run_dir / 'scenario_order.json').write_text(json.dumps(order_names, ensure_ascii=False, indent=2), encoding='utf-8')
        print(f'[sync] scenario order: {order_names}', flush=True)
        for fn in [ss.scenario_sync_join] + rest:
            name = fn.__name__.replace('scenario_', '')
            print(f'\n--- sync scenario: {name} ---', flush=True)
            t0 = time.time()
            try:
                fn(ctx)
            except Exception as e:
                rep.check('sync', f'{name} 异常', False, f'{type(e).__name__}: {e}')
                traceback.print_exc()
                try:
                    close_screen(client)
                except Exception:
                    pass
            print(f'--- sync scenario {name} done in {time.time()-t0:.1f}s ---', flush=True)

        clog = client.log_text()
        rep.check('sync', '客户端全程无崩溃/无注册表失配',
                  'Failed to synchronize registry data' not in clog and 'Minecraft Crash Report' not in clog,
                  _log_tail(clog, 2).replace('\n', ' | ')[-300:])
    except Exception as e:
        rep.check('sync', 'sync run 执行', False, f'{type(e).__name__}: {e}')
        traceback.print_exc()
    finally:
        try:
            if client is not None:
                client.stop(timeout=30)
        except Exception:
            pass
        try:
            srv.stop(timeout=60)
        except Exception:
            pass
        try:
            if client is not None and not args.keep:
                client.restore_original()
        except Exception:
            pass
        try:
            if not args.keep:
                srv.restore_mods()
        except Exception:
            pass


def main() -> int:
    ap = argparse.ArgumentParser(description='CS2-Box LiveCheck real-client runtime suite')
    ap.add_argument('--mode', choices=['boot', 'sync', 'all'], default='all')
    ap.add_argument('--seed', type=int, default=20261222)
    ap.add_argument('--trials', type=int, default=4, help='boot permutation trials (>=4 includes all-integration)')
    ap.add_argument('--jar', default=None, help='csgobox jar to install (default: fixed livecheck jar)')
    ap.add_argument('--sync-all-mods', action='store_true', default=True,
                    help='sync run loads all adapted integration units (default true)')
    ap.add_argument('--sync-minimal-mods', dest='sync_all_mods', action='store_false')
    ap.add_argument('--server-timeout', type=float, default=300.0)
    ap.add_argument('--out', default=None)
    ap.add_argument('--keep', action='store_true', help='keep staged mods/configs on disk for inspection')
    args = ap.parse_args()
    ensure_backup()
    jar = Path(args.jar) if args.jar else OLD_JAR
    if not jar.is_file():
        print(f'csgobox jar missing: {jar}', file=sys.stderr)
        return 2
    if not BRIDGE_JAR.is_file():
        print(f'bridge jar missing: {BRIDGE_JAR}; run python scripts/livecheck/bridge/build.py', file=sys.stderr)
        return 2
    args.out_dir = Path(args.out) if args.out else (BUILD_DIR / 'runs' / time.strftime('%Y%m%d-%H%M%S'))
    args.out_dir.mkdir(parents=True, exist_ok=True)
    meta = {'jar': str(jar), 'jar_sha256': sha256(jar), 'client_root': str(CLIENT_ROOT),
            'bridge': str(BRIDGE_JAR), 'mode': args.mode, 'trials': args.trials,
            'sync_all_mods': args.sync_all_mods}
    rep = Reporter(args.out_dir, args.seed, meta)
    print(f'LiveCheck seed={args.seed} jar={jar.name} ({meta["jar_sha256"][:12]}) out={args.out_dir}', flush=True)
    try:
        if args.mode in ('boot', 'all'):
            run_boot_trials(args, rep, jar)
        if args.mode in ('sync', 'all'):
            run_sync(args, rep, jar)
    finally:
        if not args.keep:
            try:
                # ensure user's real client is restored even after unexpected failures
                c = RealClient(backup=False)
                if BACKUP_DIR.joinpath('mods-original.zip').exists():
                    c.restore_original()
            except Exception:
                pass
        mp, jp = rep.finish({'out_dir': str(args.out_dir)})
    return 0 if rep.counts()['FAIL'] == 0 else 1


if __name__ == '__main__':
    sys.exit(main())
