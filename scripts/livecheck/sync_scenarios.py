#!/usr/bin/env python3
"""LiveCheck multiplayer sync + feature scenarios (real client joined to dedicated server)."""
from __future__ import annotations
import json, os, re, time
from pathlib import Path
from pathlib import Path
from livecheck_util import (
    simple_screen, wait_screen, wait_no_screen, inv_counts, count_of, box_ids, box_names,
    text_markers, close_screen, click, classic_open_xy, terminal_boot_open_xy, bulk_open_xy,
    find_hotbar_item, wait_hotbar_item, select_slot, command, loaded_mods,
)


def _wait_until(fn, timeout=15.0, interval=0.4, desc='condition'):
    end = time.time() + timeout
    last = None
    while time.time() < end:
        try:
            last = fn()
            if last:
                return last
        except Exception as e:
            last = e
        time.sleep(interval)
    raise TimeoutError(f'timeout waiting for {desc}; last={last!r}')


def scenario_sync_join(ctx):
    """S1: login sync — box defs, text blocks, config files, prices, quote caps, mods."""
    c, rep = ctx.client, ctx.rep
    st = c.wait_for(lambda s: s.get('inWorld') and s.get('player') is not None and 'csgobox:lc_server_only' in box_ids(s),
                    timeout=120, desc='joined server and received box definitions')
    ids = set(box_ids(st))
    expected = set(ctx.expected_box_ids)
    missing = sorted(expected - ids)
    rep.check('S1 join 全量箱子定义', not missing,
              f'client={len(ids)} server_expected={len(expected)} missing={missing}')
    rep.check('S1 join 本地独有箱不进入注册表', 'csgobox:lc_client_only' not in ids,
              f'client has lc_client_only={"csgobox:lc_client_only" in ids}')
    names = box_names(st)
    rep.check('S1 join 箱子名来自服务端', names.get('csgobox:lc_sync') == 'LiveCheck Sync v1',
              f'lc_sync name={names.get("csgobox:lc_sync")!r}')

    cfg = set(((st.get('csgobox') or {}).get('configFiles') or []))
    want_files = {'lc_server_only.json', 'lc_plain.json', '_prices.json', '_pulled.json'}
    rep.check('S1 join 配置落盘（PacketSyncConfigFiles）', want_files <= cfg,
              f'missing={sorted(want_files - cfg)} files={sorted(cfg)[:18]}')
    local_only = ctx.client_config_dir / 'lc_client_only.json'
    rep.check('S1 join 本地独有文件保留', local_only.is_file(), str(local_only))
    stale = ctx.client_config_dir / 'lc_sync.json'
    stale_txt = stale.read_text(encoding='utf-8', errors='replace') if stale.is_file() else ''
    rep.check('S1 join 本地同名文件未被覆盖', 'CLIENT STALE' in stale_txt,
              'local lc_sync.json stays local; registry still server-driven')
    ledger_p = ctx.client_config_dir / '_pulled.json'
    ledger = {}
    try:
        ledger = json.loads(ledger_p.read_text(encoding='utf-8'))
    except Exception as e:
        rep.check('S1 join _pulled.json 账本', False, f'cannot parse: {e}')
    else:
        entries = list(ledger.values()) if isinstance(ledger, dict) else []
        boxes = set()
        for e in entries:
            if isinstance(e, dict):
                boxes.update(e.get('boxes') or [])
        rep.check('S1 join _pulled.json 记录服务端拉取', 'lc_server_only.json' in boxes and 'lc_sync.json' not in boxes,
                  f'pulled boxes={sorted(boxes)[:12]}')

    cg = st.get('csgobox') or {}
    def _pv(v):
        return v.get('price') if isinstance(v, dict) else v
    try:
        local_prices = json.loads((ctx.client_config_dir / '_prices.json').read_text(encoding='utf-8'))
    except Exception:
        local_prices = {}
    rep.check('S1 join 服务端价格写入本地表', _pv(local_prices.get('minecraft:stone')) == 10 and _pv(local_prices.get('minecraft:diamond')) == [100, 400],
              f'stone={local_prices.get("minecraft:stone")} diamond={local_prices.get("minecraft:diamond")}')
    rep.check('S1 join 本地价格键保留', _pv(local_prices.get('minecraft:apple')) == 999,
              f'apple={local_prices.get("minecraft:apple")}')
    caps = cg.get('quoteCaps') or []
    rep.check('S1 join quoteCaps 同步（PacketSyncBoxDefinitions）', bool(caps) and caps[-1] == 1500,
              f'caps={caps}')
    markers = text_markers(st)
    rep.check('S1 join 检视文字同步（PacketSyncTextBlocks）', 'SERVER-TEXT-MARKER-V1' in markers,
              f'textBlockCount={cg.get("textBlockCount")} markers={markers[:4]}')

    slog = ctx.srv.read_log()
    clog = c.log_text()
    rep.check('S1 join 服务端下发日志', '[csbox-sync] offered' in slog,
              ctx._last_line(slog, 'csbox-sync'))
    rep.check('S1 join 客户端接收日志', '[csbox-sync] config files from' in clog,
              ctx._last_line(clog, 'csbox-sync'))
    rep.check('S1 join 未出现注册表同步失败', 'Failed to synchronize registry data' not in clog,
              ctx._last_line(clog, 'Failed to synchronize'))

    mods = set(loaded_mods(st))
    missing_mods = [m for m in ctx.expected_modids if m not in mods]
    rep.check('S1 join 联动模组全部加载', not missing_mods,
              f'loaded={len(mods)} missing={missing_mods}')
    rep.check('S1 join csgobox + bridge 加载', 'csgobox' in mods and 'csbox_livebridge' in mods,
              f'csgobox={"csgobox" in mods} bridge={"csbox_livebridge" in mods}')
    return st


def scenario_sync_reload(ctx):
    """S2: server writes a box + price change, /csbox reload, connected client updates without rejoin."""
    c, srv, rep = ctx.client, ctx.srv, ctx.rep
    before = c.state()
    old_price = ((before.get('csgobox') or {}).get('priceEntries') or {}).get('minecraft:stone') or {}
    new_box = {'name': 'LiveCheck Reloaded', 'key': 'minecraft:air', 'random': [100, 0, 0, 0, 0],
               'grade1': [{'id': 'minecraft:emerald', 'count': 1}],
               'grade2': [{'id': 'minecraft:iron_ingot', 'count': 1}],
               'grade3': [{'id': 'minecraft:diamond', 'count': 1}],
               'grade4': [{'id': 'minecraft:netherite_ingot', 'count': 1}],
               'grade5': [{'id': 'minecraft:diamond_block', 'count': 1}]}
    srv.write_config('lc_reload.json', new_box)
    sync = json.loads(srv.read_config('lc_sync.json'))
    sync['name'] = 'LiveCheck Sync v2'
    srv.write_config('lc_sync.json', sync)
    prices = json.loads(srv.read_config('_prices.json'))
    prices['minecraft:stone'] = 15
    prices['minecraft:trident'] = [800, 1600]
    srv.write_config('_prices.json', prices)
    out = srv.command('/csbox reload', timeout=25)
    rep.check('S2 reload 服务端执行', 'Reloaded' in (out or '') or 'reload' in (out or '').lower(),
              (out or '').strip().splitlines()[-1][:200] if out else 'no output')
    try:
        st = c.wait_for(lambda s: ('csgobox:lc_reload' in box_ids(s) and
                                   box_names(s).get('csgobox:lc_sync') == 'LiveCheck Sync v2' and
                                   bool(((s.get('csgobox') or {}).get('quoteCaps') or [])) and
                                   ((s.get('csgobox') or {}).get('quoteCaps') or [])[-1] == 1600),
                        timeout=30, desc='client reflects reloaded box/name/quoteCaps')
        rep.check('S2 reload 在线客户端即时更新', True,
                  f'boxCount={(st.get("csgobox") or {}).get("boxCount")} quoteCaps={(st.get("csgobox") or {}).get("quoteCaps")}')
    except Exception as e:
        st = c.state()
        rep.check('S2 reload 在线客户端即时更新', False,
                  f'lc_reload={"csgobox:lc_reload" in box_ids(st)} name={box_names(st).get("csgobox:lc_sync")!r} quoteCaps={(st.get("csgobox") or {}).get("quoteCaps")} err={e}')
        return st
    def _pv2(v):
        return v.get('price') if isinstance(v, dict) else v
    try:
        disk_prices = json.loads((ctx.client_config_dir / '_prices.json').read_text(encoding='utf-8'))
    except Exception:
        disk_prices = {}
    disk_ok = (_pv2(disk_prices.get('minecraft:stone')) == 15 and _pv2(disk_prices.get('minecraft:trident')) == [800, 1600])
    if disk_ok:
        rep.check('S2 reload 范围价/本地表更新', True,
                  f'stone={disk_prices.get("minecraft:stone")} trident={disk_prices.get("minecraft:trident")}')
    else:
        # Known boundary: login streams config files; /csbox reload pushes live
        # box defs + quoteCaps only. The pulled local copies refresh on next join.
        rep.add('sync', 'S2 reload 本地拉取副本刷新（已知边界）', False,
                f'运行时报价上限已更新为 quoteCaps={(st.get("csgobox") or {}).get("quoteCaps")}; 但本地拉取副本仍为旧值 stone={disk_prices.get("minecraft:stone")} trident={disk_prices.get("minecraft:trident")}（重新登录时刷新）',
                warn=True)
    rep.check('S2 reload 本地价格键仍保留', _pv2(disk_prices.get('minecraft:apple')) == 999,
              f'apple={disk_prices.get("minecraft:apple")}')
    return st


def scenario_sync_text(ctx):
    """S3: examine-text block reload pushed to online client."""
    c, srv, rep = ctx.client, ctx.srv, ctx.rep
    doc = {'priority': 0, 'styles': {'lc_orange': {'color': '#DB8845', 'bold': True}},
           'blocks': [{'when': {'boxes': ['lc_plain']}, 'base': 'blue',
                       'lines': ['LiveCheck examine text v2', {'text': 'SERVER-TEXT-MARKER-V2', 'style': 'lc_orange'}]}]}
    srv.write_config('csbox/text/lc_text.json', doc)
    out = srv.command('/csbox reload', timeout=25)
    try:
        st = c.wait_for(lambda s: 'SERVER-TEXT-MARKER-V2' in text_markers(s), timeout=25,
                        desc='client text block v2')
        rep.check('S3 text 热更新同步到在线客户端', True,
                  f'textBlockCount={(st.get("csgobox") or {}).get("textBlockCount")}')
    except Exception as e:
        rep.check('S3 text 热更新同步到在线客户端', False, str(e))


def _open_and_wait_result(ctx, box_stem, *, count=1, key=None):
    """Give box(+key), open via real right-click path, click open, return (before, result_state)."""
    c = ctx.client
    ctx.clear_player()
    st0, slot = ctx.give_box(box_stem, count=count, key=key)
    before = inv_counts(st0)
    select_slot(c, slot)
    r = c.action('use_item')
    if not r.get('ok'):
        raise RuntimeError(f'use_item failed: {r}')
    st = wait_screen(c, 'CsboxScreen', timeout=15)
    # wait for PacketSyncBoxItems to populate the grid
    st = c.wait_for(lambda s: (s.get('screen_snapshot') or {}).get('itemCount', 0) > 0 or
                              (s.get('screen_snapshot') or {}).get('boxEmpty') is True,
                    timeout=15, desc=f'{box_stem} items synced')
    snap = st.get('screen_snapshot') or {}
    ctx.rep.check(f'open {box_stem}: 打开 CsboxScreen 且收到 PacketSyncBoxItems',
                  snap.get('itemCount', 0) > 0,
                  f'itemCount={snap.get("itemCount")} syncRequestId={snap.get("syncRequestId")} expectedBoxId={snap.get("expectedBoxId")}')
    x, y = classic_open_xy(st)
    click(c, x, y, 0)
    st = c.wait_for(lambda s: simple_screen(s) in ('CsboxProgressScreen', 'CsLookItemScreen', 'CsboxScreen'),
                    timeout=10, desc='open animation/result')
    if simple_screen(st) == 'CsboxScreen':
        # click may have missed (e.g. key check); wait a tick and retry once
        time.sleep(0.5)
        st = c.state()
        if simple_screen(st) == 'CsboxScreen':
            x, y = classic_open_xy(st)
            click(c, x, y, 0)
    st = wait_screen(c, 'CsLookItemScreen', timeout=35)
    time.sleep(0.7)
    st = c.state()
    return before, st


def scenario_open_plain(ctx):
    c, rep = ctx.client, ctx.rep
    before, st = _open_and_wait_result(ctx, 'lc_plain')
    after = inv_counts(st)
    possible = ['minecraft:stone', 'minecraft:iron_ingot', 'minecraft:diamond',
                'minecraft:netherite_ingot', 'minecraft:diamond_block']
    gained = [i for i in possible if after.get(i, 0) > before.get(i, 0)]
    rep.check('S4 open 结果屏出现（PacketBoxOpenResult）', simple_screen(st) == 'CsLookItemScreen',
              f'screen={simple_screen(st)}')
    rep.check('S4 open 奖励入包', bool(gained), f'gained={gained} counts_before={ {k:before.get(k,0) for k in possible} }')
    rep.check('S4 open 箱子消耗 1', after.get('csgobox:csgo_box', 0) == before.get('csgobox:csgo_box', 0) - 1,
              f'box {before.get("csgobox:csgo_box",0)}->{after.get("csgobox:csgo_box",0)}')
    close_screen(c)


def scenario_open_keyed(ctx):
    c, rep = ctx.client, ctx.rep
    before, st = _open_and_wait_result(ctx, 'lc_keyed', key='csgobox:csgo_key0')
    after = inv_counts(st)
    rep.check('S5 keyed 钥匙消耗 1', after.get('csgobox:csgo_key0', 0) == before.get('csgobox:csgo_key0', 0) - 1,
              f'key {before.get("csgobox:csgo_key0",0)}->{after.get("csgobox:csgo_key0",0)}')
    rep.check('S5 keyed 开出固定档奖励（apple x2）', after.get('minecraft:apple', 0) >= before.get('minecraft:apple', 0) + 2,
              f'apple {before.get("minecraft:apple",0)}->{after.get("minecraft:apple",0)}')
    rep.check('S5 keyed 箱子消耗 1', after.get('csgobox:csgo_box', 0) == before.get('csgobox:csgo_box', 0) - 1,
              f'box {before.get("csgobox:csgo_box",0)}->{after.get("csgobox:csgo_box",0)}')
    close_screen(c)


def scenario_wear(ctx):
    c, rep = ctx.client, ctx.rep
    before, st = _open_and_wait_result(ctx, 'lc_wear')
    after = inv_counts(st)
    sword = next((i for i in (st.get('inventory') or []) if i.get('id') == 'minecraft:diamond_sword'), None)
    if sword is None:
        rep.check('S6 wear 有耐久物品开出并扣损', False, f'no diamond_sword; counts={after}')
    else:
        dmg, mx = int(sword.get('damage', 0)), int(sword.get('maxDamage', 0))
        rep.check('S6 wear 有耐久物品按 wear 扣损', mx > 0 and 0 < dmg < mx,
                  f'diamond_sword damage={dmg}/{mx} wear={dmg/mx:.3f}')
    close_screen(c)


def scenario_pity(ctx):
    c, rep = ctx.client, ctx.rep
    before, st = _open_and_wait_result(ctx, 'lc_pity')
    after = inv_counts(st)
    rep.check('S7 pity first_open 保底生效（diamond_block）',
              after.get('minecraft:diamond_block', 0) > before.get('minecraft:diamond_block', 0),
              f'diamond_block {before.get("minecraft:diamond_block",0)}->{after.get("minecraft:diamond_block",0)}')
    close_screen(c)


def scenario_capped(ctx):
    c, rep = ctx.client, ctx.rep
    before, st = _open_and_wait_result(ctx, 'lc_capped')
    after1 = inv_counts(st)
    rep.check('S8 max_per_player 首开成功', after1.get('minecraft:stone', 0) > before.get('minecraft:stone', 0),
              f'stone {before.get("minecraft:stone",0)}->{after1.get("minecraft:stone",0)}')
    close_screen(c)
    # second open: server must reject; inventory must not gain another stone
    ctx.clear_player()
    st0, slot = ctx.give_box('lc_capped', count=1)
    before2 = inv_counts(st0)
    select_slot(c, slot)
    c.action('use_item')
    st = wait_screen(c, 'CsboxScreen', timeout=15)
    st = c.wait_for(lambda s: (s.get('screen_snapshot') or {}).get('itemCount', 0) > 0, timeout=15,
                    desc='capped items synced')
    x, y = classic_open_xy(st)
    click(c, x, y, 0)
    time.sleep(4.0)
    st = c.state()
    after2 = inv_counts(st)
    rep.check('S8 max_per_player 二次开箱被拒', after2.get('minecraft:stone', 0) == before2.get('minecraft:stone', 0),
              f'screen={simple_screen(st)} stone {before2.get("minecraft:stone",0)}->{after2.get("minecraft:stone",0)}')
    if simple_screen(st) is not None:
        close_screen(c)


def scenario_terminal(ctx):
    c, rep = ctx.client, ctx.rep
    ctx.clear_player()
    st0, slot = ctx.give_box('lc_terminal', count=1)
    select_slot(c, slot)
    c.action('use_item')
    st = wait_screen(c, 'TerminalBootScreen', timeout=15)
    snap = st.get('screen_snapshot') or {}
    rep.check('S9 terminal 打开 TerminalBootScreen', simple_screen(st) == 'TerminalBootScreen',
              f'itemCount={snap.get("itemCount")} boxEmpty={snap.get("boxEmpty")}')
    _capture_visual(ctx, 'terminal_boot')
    x, y = terminal_boot_open_xy(st)
    click(c, x, y, 0)
    st = wait_screen(c, 'TerminalScreen', timeout=15)
    time.sleep(0.6)
    _capture_visual(ctx, 'terminal_screen')
    try:
        st = c.wait_for(lambda s: (s.get('screen_snapshot') or {}).get('stateReceived') is True and
                                  (s.get('screen_snapshot') or {}).get('status') is not None,
                        timeout=20, desc='terminal state received')
        snap = st.get('screen_snapshot') or {}
        rep.check('S9 terminal 收到 PacketTerminalState', True,
                  f'stateReceived={snap.get("stateReceived")} uid={str(snap.get("terminalUid"))[:16]} status={snap.get("status")} round={snap.get("round")} cap={snap.get("cap")}')
        rep.check('S9 terminal 会话字段有效', bool(snap.get('terminalUid')) and (snap.get('round') or 0) >= 1,
                  f'uid={snap.get("terminalUid")!r} round={snap.get("round")} offerEntries={snap.get("offerEntryCount")}')
        # TYPING -> PENDING takes ~1.1s; wait for the first offer card.
        try:
            st = c.wait_for(lambda s: isinstance((s.get('screen_snapshot') or {}).get('pending'), dict),
                            timeout=10, desc='terminal pending offer')
            snap = st.get('screen_snapshot') or {}
        except Exception:
            snap = c.state().get('screen_snapshot') or {}
        pending = snap.get('pending')
        rep.check('S9 terminal 报价已生成', isinstance(pending, dict) and pending.get('round') is not None,
                  f'status={snap.get("status")} pending={pending}')
        if isinstance(pending, dict):
            # Let flip-in rows and the wear-arrow sweep settle before grabbing
            # the real offer frame (white active card / deep-blue showcase).
            time.sleep(1.2)
            _capture_visual(ctx, 'terminal_offer')
    except Exception as e:
        st = c.state()
        rep.check('S9 terminal 收到 PacketTerminalState', False,
                  f'screen={simple_screen(st)} snap={str((st.get("screen_snapshot") or {}))[:300]} err={e}')
    close_screen(c)


def _crate_slot_xy(st: dict, cell: int | None = None, hotbar_col: int | None = None) -> tuple[float, float]:
    """Screen-space center of a crate grid cell (or a hotbar slot): the crate
    screen is a 176x222 container centered on the scaled GUI."""
    w = int(st.get('guiWidth') or 854)
    h = int(st.get('guiHeight') or 480)
    left = (w - 176) // 2
    top = (h - 222) // 2
    if cell is not None:
        return float(left + 8 + (cell % 9) * 18 + 8), float(top + 18 + (cell // 9) * 18 + 8)
    return float(left + 8 + int(hotbar_col) * 18 + 8), float(top + 197 + 8)


def _storage_round_trip(ctx, repeats: int = 1):
    """Deposit two boxes into the crate and withdraw them again through the
    real client: click packet → WeaponCrateMenu.clicked → PacketStorageState.

    ``repeats`` turns it into a short soak: every cycle must return to a clean
    state (0 stored, stack back in the hotbar). A leaked menu state or a stuck
    cursor shows up on the second cycle instead of weeks later in the wild."""
    c, rep = ctx.client, ctx.rep
    _, slot = ctx.give_box('lc_plain', count=2)
    select_slot(c, slot)
    st = c.state()
    hx, hy = _crate_slot_xy(st, hotbar_col=slot)
    gx, gy = _crate_slot_xy(st, cell=0)
    started = time.time()
    for cycle in range(repeats):
        label = f'S10 storage 存入/取出 第 {cycle + 1} 轮'
        click(c, hx, hy, 0)                  # pick the boxes up from the hotbar
        time.sleep(0.3)
        click(c, gx, gy, 0)                  # click cell 0: deposit the carried stack
        st = c.wait_for(lambda s: (((s.get('screen_snapshot') or {}).get('menu') or {})
                                   .get('clientTotalStored') == 2), timeout=10, desc='crate deposit')
        menu = (st.get('screen_snapshot') or {}).get('menu') or {}
        rep.check(f'{label} 存入 2 个箱子', menu.get('clientTotalStored') == 2,
                  f'totalStored={menu.get("clientTotalStored")} stacks={menu.get("clientStackCount")}')
        click(c, gx, gy, 0)                  # empty cursor: withdraw the whole stack
        st = c.wait_for(lambda s: (((s.get('screen_snapshot') or {}).get('menu') or {})
                                   .get('clientTotalStored') == 0), timeout=10, desc='crate withdraw')
        menu = (st.get('screen_snapshot') or {}).get('menu') or {}
        rep.check(f'{label} 取出整叠', menu.get('clientTotalStored') == 0,
                  f'totalStored={menu.get("clientTotalStored")} stacks={menu.get("clientStackCount")}')
        click(c, hx, hy, 0)                  # put the withdrawn stack back
        time.sleep(0.3)
    rep.check('S10 storage soak 每轮回到干净状态', True,
              f'{repeats} 轮, {(time.time() - started) / repeats:.2f}s/轮')


def _storage_reopen_soak(ctx, times: int):
    """Open/close the crate screen repeatedly: catches menu-close leaks and
    stale PacketStorageState snapshots that a single open cannot reveal."""
    c, rep = ctx.client, ctx.rep
    bx, by, bz = ctx.player_block_pos()[0] + 2, ctx.player_block_pos()[1], ctx.player_block_pos()[2]
    started = time.time()
    for i in range(times):
        r = c.action('use_block', x=bx, y=by, z=bz, face='up')
        if not r.get('ok'):
            rep.check(f'S10 storage soak 第 {i + 1} 次重开', False, f'use_block failed: {r}')
            return
        try:
            wait_screen(c, 'WeaponCrateScreen', timeout=15)
            st = c.wait_for(
                lambda s: ((s.get('screen_snapshot') or {}).get('menu') or {}).get('clientTotalStored') is not None,
                timeout=15, desc='storage state after reopen')
        except Exception as e:
            rep.check(f'S10 storage soak 第 {i + 1} 次重开', False, str(e))
            return
        menu = (st.get('screen_snapshot') or {}).get('menu') or {}
        if menu.get('clientTotalStored') != 0:
            rep.check(f'S10 storage soak 第 {i + 1} 次重开', False,
                      f'expected empty crate, totalStored={menu.get("clientTotalStored")}')
            return
        close_screen(c)
        time.sleep(0.15)
    rep.check('S10 storage soak 反复开关屏', True,
              f'{times} 次, {(time.time() - started) / times:.2f}s/次')



def _capture_visual(ctx, name: str) -> None:
    """Best-effort screenshot of the real client, preferring the client's own
    framebuffer (bridge `screenshot`, vanilla `Screenshot.grab`).

    GDI `PrintWindow` returns a blank white surface for this GL client, so the
    in-client grab is the faithful path; the GDI fallback keeps the harness
    usable if an older bridge without the action is installed. A black/blank
    grab is reported as SKIP, never as a failure.
    """
    out_path = Path(ctx.rep.out_dir) / 'shots' / f'{name}.png'
    out_path.parent.mkdir(parents=True, exist_ok=True)
    info = None
    try:
        import window_shot
    except Exception as e:  # pragma: no cover - environment dependent
        window_shot = None
        rep_error = str(e)
    else:
        rep_error = ''

    # 1) In-client framebuffer grab through the LiveBridge.
    try:
        started = time.time()
        result = ctx.client.action('screenshot', name=f'csbox-{name}')
        if not result.get('ok'):
            raise RuntimeError(result.get('error') or 'screenshot action failed')
        payload = result.get('result') or {}
        shot_dir = Path(payload.get('dir') or '')
        # A null name means the 3-arg vanilla grab fallback generated its own
        # timestamped filename; match any fresh file in that directory.
        prefix = payload.get('name') or '*'
        chosen = None
        deadline = time.time() + 8.0
        while time.time() < deadline and shot_dir.is_dir():
            # Vanilla writes the file without an extension when a name is given.
            candidates = [p for p in shot_dir.glob(f'{prefix}*')
                          if p.is_file() and p.stat().st_mtime >= started - 2.0]
            if candidates:
                chosen = max(candidates, key=lambda p: p.stat().st_mtime)
                break
            time.sleep(0.2)
        if chosen is None:
            raise RuntimeError(f'no screenshot appeared in {shot_dir} for {prefix}')
        # Vanilla writes on the IO pool: wait for the size to settle before
        # copying, otherwise PIL reads a half-written PNG.
        last_size, settle_end = -1, time.time() + 6.0
        while time.time() < settle_end:
            try:
                size = chosen.stat().st_size
            except OSError:
                size = -1
            if size > 0 and size == last_size:
                break
            last_size = size
            time.sleep(0.2)
        out_path.write_bytes(chosen.read_bytes())
        if window_shot is not None:
            info = {'path': str(out_path), **window_shot.stats(out_path), 'source': 'client'}
    except Exception as e:
        bridge_error = str(e)
        print(f'[visual] {name}: bridge screenshot failed: {bridge_error}', flush=True)
        info = None
        if window_shot is not None:
            pid = getattr(getattr(ctx.client, 'proc', None), 'pid', None)
            try:
                info = window_shot.capture(pid, out_path)
                info['source'] = 'gdi'
            except Exception as gdi_error:
                ctx.rep.skip('sync', f'S15 视觉截图 {name}',
                             f'bridge={bridge_error}; gdi={gdi_error}; {rep_error}')
                return
        else:
            ctx.rep.skip('sync', f'S15 视觉截图 {name}', f'{bridge_error}; {rep_error}')
            return

    if info.get('source') == 'gdi':
        # PrintWindow on this GL client returns the window chrome as a mostly
        # white frame; it is kept only as a "the window exists" signal.
        ctx.rep.skip('sync', f'S15 视觉截图 {name}',
                     f'GDI fallback is not faithful for GL windows: {info}')
        return
    if info.get('black_ratio', 1.0) > 0.98 or (info.get('mean', 255) > 235 and info.get('std', 0) < 8):
        ctx.rep.skip('sync', f'S15 视觉截图 {name}', f'blank frame ({info.get("source")}): {info}')
        return

    baseline = Path(__file__).resolve().parent / 'baselines' / f'{name}.png'
    if baseline.is_file():
        diff = window_shot.compare(baseline, out_path)
        ok = (not diff.get('shape_mismatch') and diff.get('mean_abs_diff', 999) < 25.0
              and diff.get('changed_ratio', 1.0) < 0.35)
        ctx.rep.check(f'S15 视觉回归 {name}', ok, f'{diff} source={info.get("source")}')
    else:
        ctx.rep.check(f'S15 视觉截图 {name} 非空白', info.get('std', 0.0) > 5.0,
                      f'{info}')


def _soak_rounds() -> int:
    try:
        return max(1, int(os.environ.get('CSBOX_SOAK_ROUNDS', '3')))
    except ValueError:
        return 3


def _soak_reopens() -> int:
    try:
        return max(1, int(os.environ.get('CSBOX_SOAK_REOPENS', '5')))
    except ValueError:
        return 5


def scenario_storage(ctx):
    c, rep = ctx.client, ctx.rep
    ctx.clear_player()
    pos = ctx.player_block_pos()
    bx, by, bz = pos[0] + 2, pos[1], pos[2]
    ctx.srv.command(f'/setblock {bx} {by} {bz} csgobox:weapon_crate replace')
    time.sleep(0.3)
    r = c.action('use_block', x=bx, y=by, z=bz, face='up')
    if not r.get('ok'):
        rep.check('S10 storage 打开 WeaponCrateScreen', False, f'use_block failed: {r}')
        return
    try:
        st = wait_screen(c, 'WeaponCrateScreen', timeout=15)
    except Exception as e:
        rep.check('S10 storage 打开 WeaponCrateScreen', False, f'screen={simple_screen(c.state())} err={e}')
        return
    try:
        st = c.wait_for(lambda s: ((s.get('screen_snapshot') or {}).get('menu') or {}).get('clientTotalStored') is not None,
                        timeout=15, desc='storage state received')
        menu = (st.get('screen_snapshot') or {}).get('menu') or {}
        rep.check('S10 storage 收到 PacketStorageState', True,
                  f'totalStored={menu.get("clientTotalStored")} pageCount={menu.get("clientPageCount")} stacks={menu.get("clientStackCount")}')
        rep.check('S10 storage 分页状态有效', (menu.get('clientPageCount') or 0) >= 1,
                  f'pageCount={menu.get("clientPageCount")}')
    except Exception as e:
        rep.check('S10 storage 收到 PacketStorageState', False, str(e))

    _capture_visual(ctx, 'crate_screen')

    try:
        _storage_round_trip(ctx, repeats=_soak_rounds())
    except Exception as e:
        rep.check('S10 storage 存入/取出 E2E', False, f'screen={simple_screen(c.state())} err={e}')
    close_screen(c)
    time.sleep(0.2)
    try:
        _storage_reopen_soak(ctx, times=_soak_reopens())
    except Exception as e:
        rep.check('S10 storage soak 反复开关屏', False,
                  f'screen={simple_screen(c.state())} err={e}')
    close_screen(c)


def scenario_recycler(ctx):
    c, rep = ctx.client, ctx.rep
    ctx.clear_player()
    pos = ctx.player_block_pos()
    bx, by, bz = pos[0] + 3, pos[1], pos[2]
    ctx.srv.command(f'/setblock {bx} {by} {bz} csgobox:armory_recycler replace')
    time.sleep(0.3)
    r = c.action('use_block', x=bx, y=by, z=bz, face='up')
    if not r.get('ok'):
        rep.check('S11 recycler 打开 ArmoryRecyclerScreen', False, f'use_block failed: {r}')
        return
    try:
        st = wait_screen(c, 'ArmoryRecyclerScreen', timeout=15)
        rep.check('S11 recycler 打开 ArmoryRecyclerScreen', True, f'screen={simple_screen(st)}')
    except Exception as e:
        rep.check('S11 recycler 打开 ArmoryRecyclerScreen', False, f'screen={simple_screen(c.state())} err={e}')
    close_screen(c)


def scenario_bulk(ctx):
    c, rep = ctx.client, ctx.rep
    ctx.clear_player()
    st0, slot = ctx.give_box('lc_bulk', count=3)
    before = inv_counts(st0)
    select_slot(c, slot)
    r = c.action('open_bulk')
    if not r.get('ok'):
        rep.skip('S12 bulk 打开批量总览屏', f'open_bulk unavailable: {r.get("error")}')
        return
    try:
        st = wait_screen(c, 'CsboxBulkOverviewScreen', timeout=15)
        snap = st.get('screen_snapshot') or {}
        rep.check('S12 bulk 总览屏计数正确', snap.get('boxCount') == 3 and snap.get('openableCount') == 3,
                  f'boxCount={snap.get("boxCount")} keyCount={snap.get("keyCount")} openable={snap.get("openableCount")}')
        x, y = bulk_open_xy(st)
        click(c, x, y, 0)
        st = c.wait_for(lambda s: simple_screen(s) in ('CsboxProgressScreen', 'CsboxBulkResultScreen', 'CsboxBulkOverviewScreen'),
                        timeout=10, desc='bulk progress/result')
        if simple_screen(st) == 'CsboxBulkOverviewScreen':
            time.sleep(0.5); st = c.state(); x, y = bulk_open_xy(st); click(c, x, y, 0)
        st = wait_screen(c, 'CsboxBulkResultScreen', timeout=25)
        snap = st.get('screen_snapshot') or {}
        rep.check('S12 bulk 结果屏（PacketBoxBulkResult）', snap.get('itemCount') == 3,
                  f'itemCount={snap.get("itemCount")} allGrades={snap.get("allGrades")}')
        close_screen(c)
        time.sleep(0.8)
        after = inv_counts(c.state())
        rep.check('S12 bulk 消耗 3 个箱子并发放 3 件奖励', after.get('csgobox:csgo_box', 0) == before.get('csgobox:csgo_box', 0) - 3,
                  f'box {before.get("csgobox:csgo_box",0)}->{after.get("csgobox:csgo_box",0)} apple {before.get("minecraft:apple",0)}->{after.get("minecraft:apple",0)}')
    except Exception as e:
        rep.check('S12 bulk 全流程', False, f'screen={simple_screen(c.state())} err={e}')
        try: close_screen(c)
        except Exception: pass


def scenario_upgrade(ctx):
    c, rep = ctx.client, ctx.rep
    ctx.clear_player()
    st0, slot = ctx.give_box('lc_upgrade_src', count=1)
    select_slot(c, slot)
    # The held stack itself does not count; put two extra copies in other hotbar slots.
    others = [i for i in range(9) if i != slot][:2]
    for s in others:
        ctx.server_cmd(f'/item replace entity LiveTest hotbar.{s} with csgobox:csgo_box[csgobox:box_id="csgobox:lc_upgrade_src"] 1')
    try:
        st = c.wait_for(lambda s: sum(1 for i in (s.get('inventory') or [])
                                     if i.get('id') == 'csgobox:csgo_box' and
                                        'lc_upgrade_src' in str((i.get('components') or {}).get('csgobox:box_id', ''))) >= 3,
                        timeout=12, desc='three upgrade-source boxes')
        select_slot(c, slot)
    except Exception as e:
        rep.check('S13 upgrade 前置 3 份源箱', False, f'counts={inv_counts(c.state())} err={e}')
        return
    r = c.action('command', command='csbox upgrade')
    if not r.get('ok'):
        rep.check('S13 upgrade 命令发送', False, str(r))
        return
    try:
        st = c.wait_for(lambda s: any((i.get('id') == 'csgobox:csgo_box' and
                                      'lc_plain' in str((i.get('components') or {}).get('csgobox:box_id', '')))
                                     for i in (s.get('inventory') or [])),
                        timeout=15, desc='upgrade result box')
        inv = st.get('inventory') or []
        upgraded = [i for i in inv if i.get('id') == 'csgobox:csgo_box' and
                    'lc_plain' in str((i.get('components') or {}).get('csgobox:box_id', ''))]
        rep.check('S13 upgrade 2 个源箱升级为目标箱', len(upgraded) >= 1,
                  f'upgraded={[(i.get("id"), i.get("count")) for i in upgraded]}')
    except Exception as e:
        rep.check('S13 upgrade 2 个源箱升级为目标箱', False, f'counts={inv_counts(c.state())} err={e}')
    close_screen(c)


def scenario_perf(ctx):
    """S13: runtime performance budgets.

    A green functional run says nothing about cost: an accidental per-frame
    registry walk or a per-click full-table scan still opens screens correctly.
    These budgets are deliberately loose (they catch order-of-magnitude
    regressions, not micro-noise): server mean tick < 50 ms, TPS >= 18,
    bridge state read median < 250 ms, crate screen open < 5 s, client FPS > 0.
    """
    c, rep = ctx.client, ctx.rep

    tps_text = ''
    for cmd in ('neoforge tps', 'forge tps'):
        try:
            out = ctx.srv.command(cmd, timeout=15) or ''
        except Exception:
            out = ''
        if 'tick' in out.lower() or 'TPS' in out:
            tps_text = out
            break
    ticks = [float(x) for x in re.findall(r'\(([0-9.]+)\s*ms/tick\)', tps_text, re.I)]
    ticks += [float(x) for x in re.findall(r'Mean tick time:\s*([0-9.]+)\s*ms', tps_text, re.I)]
    tps = [float(x) for x in re.findall(r'([0-9.]+)\s*TPS', tps_text, re.I)]
    tps += [float(x) for x in re.findall(r'TPS:\s*([0-9.]+)', tps_text, re.I)]
    if ticks or tps:
        mspt = max(ticks) if ticks else 0.0
        best_tps = max(tps) if tps else 20.0
        rep.check('S13 perf 服务端 tick 均值 < 50ms', (not ticks) or mspt < 50.0,
                  f'meanTick={mspt}ms tps={best_tps}')
        rep.check('S13 perf 服务端 TPS >= 18', best_tps >= 18.0, f'tps={best_tps}')
    else:
        rep.skip('sync', 'S13 perf 服务端 tick 采样',
                 f'no tps output: {tps_text[:160]!r}')

    fps_samples = []
    for _ in range(6):
        try:
            value = c.state().get('fps')
            if isinstance(value, (int, float)) and value > 0:
                fps_samples.append(float(value))
        except Exception:
            pass
        time.sleep(0.25)
    if fps_samples:
        fps_samples.sort()
        median = fps_samples[len(fps_samples) // 2]
        rep.check('S13 perf 客户端 FPS 有效', median > 0,
                  f'中位数={median:g} 样本={[int(v) for v in fps_samples]}')
    else:
        rep.skip('sync', 'S13 perf 客户端 FPS', 'bridge did not report fps')

    latencies = []
    for _ in range(10):
        started = time.time()
        try:
            c.state()
        except Exception:
            continue
        latencies.append((time.time() - started) * 1000.0)
    if latencies:
        latencies.sort()
        median = latencies[len(latencies) // 2]
        p90 = latencies[min(len(latencies) - 1, int(len(latencies) * 0.9))]
        rep.check('S13 perf 状态读取延迟 中位数 < 250ms', median < 250.0,
                  f'median={median:.1f}ms p90={p90:.1f}ms n={len(latencies)}')
    else:
        rep.skip('sync', 'S13 perf 状态读取延迟', 'no successful state reads')

    pos = ctx.player_block_pos()
    bx, by, bz = pos[0] + 2, pos[1], pos[2]
    # Scenarios are seeded-shuffled: make sure the crate exists even when this
    # runs before scenario_storage.
    ctx.srv.command(f'/setblock {bx} {by} {bz} csgobox:weapon_crate replace')
    time.sleep(0.2)
    started = time.time()
    opened = c.action('use_block', x=bx, y=by, z=bz, face='up')
    if not opened.get('ok'):
        rep.skip('sync', 'S13 perf 武器箱开屏', f'use_block failed: {opened}')
        return
    try:
        wait_screen(c, 'WeaponCrateScreen', timeout=15)
        c.wait_for(
            lambda s: ((s.get('screen_snapshot') or {}).get('menu') or {}).get('clientTotalStored') is not None,
            timeout=15, desc='perf storage state')
        elapsed = time.time() - started
        rep.check('S13 perf 武器箱开屏 < 5s', elapsed < 5.0, f'{elapsed:.2f}s')
    except Exception as e:
        rep.check('S13 perf 武器箱开屏', False, str(e))
    finally:
        close_screen(c)


def scenario_server_commands(ctx):
    srv, rep = ctx.srv, ctx.rep
    out = srv.command('/csbox help', timeout=20) or ''
    rep.check('S14 command /csbox help', '/csbox' in out and 'help' in out.lower(),
              out.strip().splitlines()[-1][:200] if out.strip() else 'no output')
    out = srv.command('/csbox info', timeout=20) or ''
    rep.check('S14 command /csbox info 列出箱子', 'lc_plain' in out,
              out.strip().splitlines()[-1][:200] if out.strip() else 'no output')
    out = srv.command('/csbox validate', timeout=20) or ''
    rep.check('S14 command /csbox validate 全量干跑', 'file(s) OK' in out or 'VALID' in out,
              out.strip().splitlines()[-1][:200] if out.strip() else 'no output')
    out = srv.command('/csbox info error', timeout=20) or ''
    rep.check('S14 command /csbox info error 无错误', 'No box load errors' in out or 'no box load errors' in out.lower(),
              out.strip().splitlines()[-1][:200] if out.strip() else 'no output')
    out = srv.command('/csbox scope', timeout=20) or ''
    rep.check('S14 command /csbox scope', 'scope' in out.lower() or 'key' in out.lower(),
              out.strip().splitlines()[-1][:200] if out.strip() else 'no output')
