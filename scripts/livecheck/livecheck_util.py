#!/usr/bin/env python3
"""Shared state/action helpers for the LiveCheck real-client scenarios."""
from __future__ import annotations
import time


def simple_screen(st: dict) -> str | None:
    return st.get('screen_simple_class') or (st.get('screen_class') or '').rsplit('.', 1)[-1] or None


def wait_screen(client, name: str, timeout: float = 20.0) -> dict:
    return client.wait_for(lambda s: simple_screen(s) == name, timeout=timeout,
                           desc=f'screen {name}')


def wait_no_screen(client, timeout: float = 10.0) -> dict:
    return client.wait_for(lambda s: simple_screen(s) is None, timeout=timeout, desc='screen closed')


def inv_counts(st: dict) -> dict[str, int]:
    return dict((st.get('inventorySummary') or {}).get('counts') or {})


def count_of(st: dict, item: str) -> int:
    return int(inv_counts(st).get(item, 0))


def hotbar_boxes(st: dict) -> list[dict]:
    return [h for h in (st.get('hotbar') or []) if h.get('id') not in (None, 'minecraft:air') and not h.get('empty')]


def box_id_of(item: dict) -> str | None:
    comps = item.get('components') or {}
    for k, v in comps.items():
        if k.endswith(':box_id') or k == 'box_id':
            return str(v).strip('"')
    return None


def find_hotbar_item(st: dict, *, item_id: str | None = None, box_id: str | None = None) -> int | None:
    for h in hotbar_boxes(st):
        if item_id and h.get('id') != item_id:
            continue
        if box_id:
            b = box_id_of(h)
            if not b or (b != box_id and not b.endswith(':' + box_id.split(':')[-1])):
                continue
        return int(h.get('hotbarSlot', h.get('slot', 0)))
    return None


def find_item_slot(st: dict, item_id: str) -> int | None:
    for h in hotbar_boxes(st):
        if h.get('id') == item_id:
            return int(h.get('hotbarSlot', h.get('slot', 0)))
    return None


def wait_hotbar_item(client, *, item_id: str | None = None, box_id: str | None = None,
                     timeout: float = 15.0) -> tuple[dict, int]:
    end = time.time() + timeout
    last = None
    while time.time() < end:
        st = client.state()
        slot = find_hotbar_item(st, item_id=item_id, box_id=box_id)
        if slot is not None:
            return st, slot
        last = st
        time.sleep(0.35)
    raise TimeoutError(f'hotbar item not found: item_id={item_id} box_id={box_id}; counts={inv_counts(last or {})}')


def select_slot(client, slot: int):
    r = client.action('select_slot', slot=slot)
    if not r.get('ok'):
        raise RuntimeError(f'select_slot failed: {r}')
    return r


def close_screen(client, timeout: float = 10.0):
    st = client.state()
    if simple_screen(st) is None:
        return
    r = client.action('close')
    if not r.get('ok'):
        r = client.action('key', keyCode=256, scanCode=1, modifiers=0)
    try:
        wait_no_screen(client, timeout=timeout)
    except TimeoutError:
        # ESC fallback for screens that ignore onClose
        client.action('key', keyCode=256, scanCode=1, modifiers=0)
        wait_no_screen(client, timeout=5.0)


def classic_open_xy(st: dict) -> tuple[float, float]:
    w = int(st.get('guiWidth') or st.get('screen_width') or 854)
    h = int(st.get('guiHeight') or st.get('screen_height') or 480)
    bw = max(64, w * 7 // 100)
    bx = max(8, w - bw * 2 - 20)
    by = h * 94 // 100
    bh = h * 5 // 100
    return bx + bw / 2.0, by + bh / 2.0


def terminal_boot_open_xy(st: dict) -> tuple[float, float]:
    w = int(st.get('guiWidth') or 854)
    h = int(st.get('guiHeight') or 480)
    bw = max(72, w * 8 // 100)
    bx = max(8, w - bw * 2 - 20)
    by = h * 94 // 100
    bh = max(18, h * 5 // 100)
    return bx + bw / 2.0, by + bh / 2.0


def bulk_open_xy(st: dict) -> tuple[float, float]:
    w = int(st.get('guiWidth') or 854)
    h = int(st.get('guiHeight') or 480)
    bw = max(96, w * 12 // 100)
    bx = max(8, w // 2 - bw - 8)
    by = h * 78 // 100
    bh = h * 5 // 100
    return bx + bw / 2.0, by + bh / 2.0


def click(client, x: float, y: float, button: int = 0) -> dict:
    r = client.action('click', x=float(x), y=float(y), button=int(button))
    return r


def command(client, cmd: str) -> dict:
    r = client.action('command', command=cmd)
    if not r.get('ok'):
        raise RuntimeError(f'client command failed: {cmd}: {r}')
    return r


def box_ids(st: dict) -> list[str]:
    return sorted(b.get('id') for b in ((st.get('csgobox') or {}).get('boxes') or []) if b.get('id'))


def box_names(st: dict) -> dict[str, str]:
    return {b.get('id'): b.get('name') for b in ((st.get('csgobox') or {}).get('boxes') or []) if b.get('id')}


def text_markers(st: dict) -> list[str]:
    out = []
    for b in ((st.get('csgobox') or {}).get('textBlocks') or []):
        for line in b.get('lines') or []:
            t = line.get('text') if isinstance(line, dict) else str(line)
            if t:
                out.append(str(t))
    return out


def box_matches(st: dict, box_id: str) -> bool:
    return box_id in box_ids(st)


def loaded_mods(st: dict) -> list[str]:
    return sorted(str(m) for m in (st.get('mods') or []))
