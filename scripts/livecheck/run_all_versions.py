#!/usr/bin/env python3
"""CS2-Box LiveCheck — 全 MC 版本（九平台）dev 客户端启动 + 四类 GUI 冒烟。

每个平台使用真实 dev runClient 的 runconf 直接启动 java（NeoForge 3 + fabric_26_1_2），
Forge 4 + fabric_1_21_1 使用 Gradle fallback；安装 universal LiveBridge（仅客户端），
写入统一 fixtures，依次走：CsboxScreen / TerminalBootScreen / ArmoryRecyclerScreen /
WeaponCrateScreen，并额外记录 /csbox give 的客户端同步结果。

用法：
  python scripts/livecheck/run_all_versions.py                  # 九平台全跑
  python scripts/livecheck/run_all_versions.py --platform v26_1_2
  python scripts/livecheck/run_all_versions.py --skip-1.21.1
"""
from __future__ import annotations
import argparse, json, os, sys, time, traceback, urllib.request, urllib.error
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
sys.path.insert(0, str(HERE))
import dev_platform as dp

ALL = ['v1_21_1', 'v26_1_2', 'v26_2', 'forge_1_20_1', 'forge_1_18_2', 'fabric_1_21_1', 'fabric_26_1_2', 'forge_26_1_2', 'forge_26_2']
LEGACY_NBT = {'forge_1_20_1', 'forge_1_18_2'}
FORGE = {'forge_1_20_1', 'forge_1_18_2', 'forge_26_1_2', 'forge_26_2'}
# Third-party dev-only incompatibilities (not ours): rechiseled 1.2.6 crashes in
# PlayerList.placeNewPlayer on Forge 26.1.2 ("Recipes can only be queried when
# in a game!"), movingelevators 1.4.12a NPEs on Forge 26.1.2.  Excluded so the
# rest of the client modpack can boot; everything else is untouched.
PLATFORM_EXCLUDES = {'forge_26_1_2': ['rechiseled', 'movingelevators']}
FIXTURES = HERE / 'fixtures'

def bridge_jar(module):
    return ROOT / 'build' / 'livecheck' / 'bridge_universal' / module / 'csbox-livebridge-universal-0.1.0.jar'

class Bridge:
    def __init__(self, port):
        self.base = f'http://127.0.0.1:{port}'
        self.port = port
    def get(self, path, timeout=30):
        with urllib.request.urlopen(self.base + path, timeout=timeout) as r:
            return json.loads(r.read().decode('utf-8', 'replace'))
    def action(self, action, **kw):
        obj = {'action': action}; obj.update(kw)
        req = urllib.request.Request(self.base + '/action', data=json.dumps(obj).encode('utf-8'), headers={'Content-Type': 'application/json'})
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.loads(r.read().decode('utf-8', 'replace'))
    def state(self): return self.get('/state', 30)
    def health(self): return self.get('/health', 5)
    def wait_for(self, pred, timeout=25.0, desc='condition'):
        end = time.time() + timeout
        last = None
        while time.time() < end:
            try:
                last = self.state()
                if pred(last): return last
            except Exception: pass
            time.sleep(0.4)
        raise TimeoutError(f'{desc}: timeout after {timeout}s; screen={last.get("screen_class") if last else None}')
    def is_open(self):
        try: return bool(self.health().get('screen_open'))
        except Exception: return False

class Tally:
    def __init__(self): self.rows = []
    def add(self, platform, name, ok, detail=''):
        self.rows.append({'platform': platform, 'name': name, 'verdict': 'PASS' if ok else 'FAIL', 'detail': str(detail)[:1200]})
        print(('PASS' if ok else 'FAIL'), platform, name, str(detail)[:300], flush=True)

def pick_world(p, override=None):
    if override: return override
    saves = p.client_dir / 'saves'
    if saves.is_dir():
        cands = sorted(d.name for d in saves.iterdir() if d.is_dir() and (d / 'level.dat').exists())
        if cands: return cands[0]
    return None

def close_if_open(br):
    try:
        if br.is_open():
            br.action('close'); time.sleep(0.4)
    except Exception: pass

def wait_screen(br, part, timeout=25.0):
    return br.wait_for(lambda s: part in (s.get('screen_class') or ''), timeout, 'screen ' + part)

def smoke_one(platform, out_dir, tally, args):
    mod = platform
    p = dp.DevPlatform(mod, run_id=f'{mod}-{time.strftime("%H%M%S")}', out_dir=out_dir / 'platforms' / mod,
                       backup_dir=out_dir / 'backups' / mod, server_port=25566, rcon_port=25577,
                       bridge_port=args.bridge_port, check_concurrency=False)
    br = Bridge(args.bridge_port)
    client = None
    try:
        print(f'\n========== {mod} ==========', flush=True)
        jar = bridge_jar(mod)
        if not jar.is_file(): raise FileNotFoundError(f'missing universal bridge jar: {jar}')
        p.backup()
        orig_all = p.list_original_mods('client')
        excl = [str(x).lower() for x in (args.exclude_mod or [])] + PLATFORM_EXCLUDES.get(mod, [])
        orig = [q for q in orig_all if not any(x in q.name.lower() for x in excl)]
        if getattr(args, 'baseline', False):
            orig = []
            tally.add(mod, 'baseline 无联动模组（仅 csgobox + bridge）', True, f'original={len(orig_all)} omitted')
        if len(orig) != len(orig_all) and not getattr(args, 'baseline', False):
            skipped = [q.name for q in orig_all if q not in orig]
            print(f'[{mod}] EXCLUDED mods: {skipped}', flush=True)
            tally.add(mod, '第三方不兼容模组排除', True, 'excluded=' + ','.join(skipped))
        print(f'[{mod}] original client mods: {len(orig)}/{len(orig_all)}; bridge={jar.name}', flush=True)
        p.install_mods(list(orig) + [jar], side='client')
        p.install_config(mode='boot', client=True, server=False)
        world = pick_world(p, args.world)
        if not world: raise RuntimeError('no saved singleplayer world in ' + str(p.client_dir / 'saves'))
        # Forge: never use --quickPlaySingleplayer (Forge 26.x honours it but starts the
        # integrated server before Forge's game event bus → LootModifierManager crash on
        # the first loot roll; Forge 1.20.1/1.18.2 ignore quick-play anyway).  The
        # client stays on TitleScreen and start_client() clicks Title → Singleplayer →
        # first world → Play instead.
        qp = 'none' if mod in FORGE else 'singleplayer'
        print(f'[{mod}] starting client (quick_play={qp}) world={world!r} ...', flush=True)
        t0 = time.time()
        ready = p.start_client(quick_play=qp, world=world, timeout=args.client_timeout,
                               check_concurrency=False)
        client = p
        try:
            from win_focus import focus_pid
            time.sleep(0.6); focus_pid(int(ready.get('pid') or 0))
        except Exception as _fe:
            print('focus err', _fe)
        startup = time.time() - t0
        # wait for bridge /state inWorld (start_client normally already did)
        st = br.wait_for(lambda s: s.get('inWorld') and s.get('player'), timeout=60, desc='in world')
        tally.add(mod, '启动进入世界', True, f'{startup:.0f}s; backend={ready.get("backend")}; player={(st.get("player") or {}).get("name")}')
        # reload fixtures via client command (singleplayer integrated server)
        name = (st.get('player') or {}).get('name') or 'Dev'
        def cmd(c, sleep=0.6):
            r = br.action('command', command=c); time.sleep(sleep); return r
        close_if_open(br)
        cmd('csbox reload', 1.0)
        try:
            st = br.wait_for(lambda s: any((b.get('id') == 'csgobox:lc_plain') for b in ((s.get('csgobox') or {}).get('boxes') or [])), timeout=20, desc='fixtures lc_plain')
            tally.add(mod, 'fixtures 加载（lc_plain）', True, f'boxes={len((st.get("csgobox") or {}).get("boxes") or [])}')
        except Exception as e:
            tally.add(mod, 'fixtures 加载（lc_plain）', False, str(e))

        # helper: vanilla /give box with box_id (component on modern; NBT on legacy Forge)
        def give_box(stem, terminal=False):
            item = 'csgobox:terminal' if terminal else 'csgobox:csgo_box'
            full = 'csgobox:' + stem
            if mod in LEGACY_NBT:
                c = f'give {name} {item}{{"csgobox:box_id":"{full}"}} 1'
            else:
                c = f'give {name} {item}[csgobox:box_id="{full}"] 1'
            cmd(c, 0.8)
            target = full
            st = br.wait_for(lambda s: any((x.get('boxId') == target) for x in (s.get('hotbar') or [])), timeout=10, desc='hotbar ' + full)
            return next(i for i, x in enumerate(st['hotbar']) if x.get('boxId') == target)

        # 0) /csbox give sync check (a known 26.1.2 client-sync issue; recorded per platform)
        try:
            cmd('clear ' + name, 0.6)
            cmd(f'csbox give {name} csgobox:lc_plain 1', 1.0)
            try:
                br.wait_for(lambda s: any((x.get('boxId') == 'csgobox:lc_plain') for x in (s.get('inventory') or [])), timeout=6, desc='csbox give hotbar')
                tally.add(mod, '/csbox give 客户端可见', True, 'hotbar/inventory received')
            except Exception:
                tally.add(mod, '/csbox give 客户端可见', False, 'command reports success in server log but client inventory remains empty (relog needed)')
            cmd('clear ' + name, 0.6)
        except Exception as e:
            tally.add(mod, '/csbox give 客户端可见', False, f'{type(e).__name__}: {e}')

        # 1) CsboxScreen (lc_plain, real use_item path)
        try:
            slot = give_box('lc_plain'); br.action('select_slot', slot=slot); time.sleep(0.4)
            br.action('use_item')
            st = wait_screen(br, 'CsboxScreen', 25)
            st = br.wait_for(lambda s: ((s.get('screen_snapshot') or {}).get('itemCount') or 0) > 0, timeout=15, desc='CsboxScreen items')
            ic = (st.get('screen_snapshot') or {}).get('itemCount')
            tally.add(mod, '打开 CsboxScreen（lc_plain 右键）', True, f'itemCount={ic}')
            close_if_open(br); time.sleep(0.5)
        except Exception as e:
            tally.add(mod, '打开 CsboxScreen（lc_plain 右键）', False, f'{type(e).__name__}: {e}'); close_if_open(br)

        # 2) TerminalBootScreen (lc_terminal, real use_item path)
        try:
            slot = give_box('lc_terminal', terminal=True); br.action('select_slot', slot=slot); time.sleep(0.4)
            br.action('use_item')
            st = wait_screen(br, 'TerminalBootScreen', 25)
            snap = st.get('screen_snapshot') or {}
            tally.add(mod, '打开 TerminalBootScreen（终端机）', True, f'itemCount={snap.get("itemCount")}; boxEmpty={snap.get("boxEmpty")}')
            close_if_open(br); time.sleep(0.5)
        except Exception as e:
            tally.add(mod, '打开 TerminalBootScreen（终端机）', False, f'{type(e).__name__}: {e}'); close_if_open(br)

        # 3) ArmoryRecyclerScreen (setblock + use_block)
        try:
            pp = br.state().get('player') or {}
            bx, by, bz = int(float(pp.get('x', 0)) // 1) + 2, int(float(pp.get('y', 64)) // 1) - 1, int(float(pp.get('z', 0)) // 1)
            cmd(f'setblock {bx} {by} {bz} csgobox:armory_recycler replace', 0.7)
            br.action('use_block', x=bx, y=by, z=bz, face='up')
            st = wait_screen(br, 'ArmoryRecyclerScreen', 25)
            tally.add(mod, '打开 ArmoryRecyclerScreen（军火回收机）', True, st.get('screen_class'))
            close_if_open(br); cmd(f'setblock {bx} {by} {bz} minecraft:air replace', 0.5)
        except Exception as e:
            tally.add(mod, '打开 ArmoryRecyclerScreen（军火回收机）', False, f'{type(e).__name__}: {e}'); close_if_open(br)

        # 4) WeaponCrateScreen (setblock + use_block)
        try:
            pp = br.state().get('player') or {}
            bx, by, bz = int(float(pp.get('x', 0)) // 1) + 3, int(float(pp.get('y', 64)) // 1) - 1, int(float(pp.get('z', 0)) // 1)
            cmd(f'setblock {bx} {by} {bz} csgobox:weapon_crate replace', 0.7)
            br.action('use_block', x=bx, y=by, z=bz, face='up')
            st = wait_screen(br, 'WeaponCrateScreen', 25)
            st = br.wait_for(lambda s: ((s.get('screen_snapshot') or {}).get('menu') or {}).get('clientTotalStored') is not None, timeout=10, desc='crate storage snapshot')
            menu = (st.get('screen_snapshot') or {}).get('menu') or {}
            tally.add(mod, '打开 WeaponCrateScreen（武器箱）', True, f'totalStored={menu.get("clientTotalStored")} pages={menu.get("clientPageCount")}')
            close_if_open(br); cmd(f'setblock {bx} {by} {bz} minecraft:air replace', 0.5)
        except Exception as e:
            tally.add(mod, '打开 WeaponCrateScreen（武器箱）', False, f'{type(e).__name__}: {e}'); close_if_open(br)

        # logs / fatal check
        try:
            text = p.read_client_log('both') or ''
            fatal = [ln for ln in text.splitlines() if ('Minecraft Crash Report' in ln or 'NoClassDefFoundError' in ln or 'Failed to synchronize registry data' in ln)]
            crash = p.find_crash_since(t0 - 3) if hasattr(p, 'find_crash_since') else None
            tally.add(mod, '无崩溃/无缺失可选类', not fatal and crash is None, f'fatal={fatal[:1]}; crash={crash}')
        except Exception as e:
            print('log check err', e)
    except Exception as e:
        tally.add(mod, 'boot smoke 执行', False, f'{type(e).__name__}: {e}')
        traceback.print_exc()
    finally:
        try:
            if client is not None:
                p.stop_client(timeout=30)
        except Exception as e: print('stop_client err', e)
        try:
            p.restore()
        except Exception as e: print('restore err', e)

def write_report(out_dir, tally, args, elapsed):
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / 'report.json').write_text(json.dumps({'elapsed': round(elapsed,1), 'args': vars(args), 'rows': tally.rows}, ensure_ascii=False, indent=2), encoding='utf-8')
    lines = ['# CS2-Box 全 MC 版本 LiveCheck 报告', '', f'- 耗时: {elapsed:.0f}s', f'- 时间: {time.strftime("%Y-%m-%d %H:%M:%S")}', '']
    pcount = sum(1 for r in tally.rows if r['verdict']=='PASS'); fcount = sum(1 for r in tally.rows if r['verdict']=='FAIL')
    lines += [f'- 汇总: **{pcount} PASS / {fcount} FAIL / {len(tally.rows)-pcount-fcount} WARN**', '', '| 平台 | 判定 | 用例 | 详情 |', '|---|---|---|---|']
    for r in tally.rows:
        d = str(r['detail']).replace('|','/').replace('\n',' ')[:300]
        lines.append(f'| {r["platform"]} | {r["verdict"]} | {r["name"]} | {d} |')
    (out_dir / 'report.md').write_text('\n'.join(lines) + '\n', encoding='utf-8')
    print(f'\nREPORT {out_dir / "report.md"}  ({pcount} PASS / {fcount} FAIL)', flush=True)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--platform', action='append', default=None, help='module (repeatable); default all nine')
    ap.add_argument('--out', default=None)
    ap.add_argument('--world', default=None, help='override singleplayer world folder')
    ap.add_argument('--client-timeout', type=float, default=420.0)
    ap.add_argument('--skip-1.21.1', '--skip-1_21_1', dest='skip_1_21_1', action='store_true',
                    help='skip v1_21_1 (argparse would otherwise expose it as skip_1.21.1)')
    ap.add_argument('--bridge-port', type=int, default=41522)
    ap.add_argument('--exclude-mod', action='append', default=[], help='exclude original client mod jar whose filename contains this (repeatable)')
    ap.add_argument('--baseline', action='store_true', help='boot with only csgobox + LiveBridge (no original client mods)')
    args = ap.parse_args()
    plats = args.platform or ([p for p in ALL if not (args.skip_1_21_1 and p == 'v1_21_1')])
    ts = time.strftime('%Y%m%d-%H%M%S')
    out_dir = Path(args.out) if args.out else (ROOT / 'build' / 'livecheck' / f'all-versions-{ts}')
    out_dir = out_dir if out_dir.is_absolute() else (ROOT / out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    t0 = time.time(); tally = Tally()
    for p in plats:
        smoke_one(p, out_dir, tally, args)
    elapsed = time.time() - t0
    write_report(out_dir, tally, args, elapsed)
    return 0 if not any(r['verdict']=='FAIL' for r in tally.rows) else 1

if __name__ == '__main__':
    sys.exit(main())
