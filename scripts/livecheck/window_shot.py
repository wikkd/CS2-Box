#!/usr/bin/env python3
"""window_shot.py — 真实客户端窗口的像素截取与差分（视觉回归的最小闭环）

LiveCheck 只能断言「屏幕类名 / 菜单字段」，无法发现「背景全黑」「模型没画」
「文字压成一团」这类纯视觉回归。首选路径是 LiveBridge 的 `screenshot`
动作（游戏内 `Screenshot.grab`，跨平台真实帧缓冲）；本模块提供窗口级兜底：
Windows 用 GDI `PrintWindow(PW_RENDERFULLCONTENT)`, macOS 用 `screencapture`
按前台窗口区域抓取（GLFW/OpenGL 窗口在 Windows 上可能抓成全黑，由调用方
判定为跳过而不是失败），并提供：

- `capture(pid, out_path)`：截图 + 统计（均值/标准差/纯黑占比）；
- `compare(a, b)`：两张图的平均绝对差与变化像素占比；
- CLI：`capture --pid N --out P` / `diff A B`。

视觉回归的完整流程是「先截图存基线，后逐次比对」，基线本身需要维护者目视
认可（渲染有动画、抗锯齿、主题差异），因此本模块只提供抓取与差分能力，
基线文件放 `scripts/livecheck/baselines/`，由人工确认后入库。
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

sys.stdout.reconfigure(encoding="utf-8")
sys.stderr.reconfigure(encoding="utf-8")


def _find_window(pid: int | None) -> int:
    """Find the largest visible top-level window owned by ``pid`` (or a Minecraft title)."""
    import ctypes
    from ctypes import wintypes

    user32 = ctypes.windll.user32
    proto = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
    best = [0, 0]
    title_match = [0, 0]

    def consider(hwnd):
        if not user32.IsWindowVisible(hwnd):
            return
        rect = wintypes.RECT()
        if not user32.GetWindowRect(hwnd, ctypes.byref(rect)):
            return
        area = max(0, rect.right - rect.left) * max(0, rect.bottom - rect.top)
        if area <= 0:
            return
        if pid is not None:
            owner = wintypes.DWORD()
            user32.GetWindowThreadProcessId(hwnd, ctypes.byref(owner))
            if owner.value == int(pid) and area > best[1]:
                best[0], best[1] = hwnd, area
        length = user32.GetWindowTextLengthW(hwnd)
        if length:
            buf = ctypes.create_unicode_buffer(length + 1)
            user32.GetWindowTextW(hwnd, buf, length + 1)
            if 'minecraft' in buf.value.lower() and area > title_match[1]:
                title_match[0], title_match[1] = hwnd, area

    def cb(hwnd, _):
        consider(hwnd)
        return True

    user32.EnumWindows(proto(cb), 0)
    return best[0] or title_match[0]


def _mac_window_bounds(pid: int | None) -> str:
    """Return 'x,y,w,h' for the largest frontmost window owned by pid on macOS."""
    import subprocess

    if pid is None:
        script = ('tell application "System Events" to tell front process\n'
                  '  set w to first window\n'
                  '  return (item 1 of position of w as text) & "," & (item 2 of position of w as text) & "," & (item 1 of size of w as text) & "," & (item 2 of size of w as text)\n'
                  'end tell')
    else:
        script = (f'tell application "System Events" to tell (first process whose unix id is {int(pid)})\n'
                  '  set w to first window\n'
                  '  return (item 1 of position of w as text) & "," & (item 2 of position of w as text) & "," & (item 1 of size of w as text) & "," & (item 2 of size of w as text)\n'
                  'end tell')
    r = subprocess.run(['osascript', '-e', script], capture_output=True, text=True, timeout=12)
    bounds = (r.stdout or '').strip()
    if r.returncode != 0 or not bounds:
        raise RuntimeError(f'no visible window for pid={pid}: {(r.stderr or "").strip()}')
    return bounds


def _capture_macos(pid: int | None, out_path) -> dict:
    import subprocess

    out_path = Path(out_path)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    bounds = _mac_window_bounds(pid)
    r = subprocess.run(['screencapture', '-x', '-R', bounds, str(out_path)],
                       capture_output=True, text=True, timeout=20)
    if r.returncode != 0 or not out_path.is_file():
        raise RuntimeError(f'screencapture failed: {(r.stderr or "").strip()}')
    return {'path': str(out_path), **stats(out_path), 'bounds': bounds}


def capture(pid: int | None, out_path) -> dict:
    """Grab the client window into a PNG; returns image stats."""
    if sys.platform == 'darwin':
        return _capture_macos(pid, out_path)

    import ctypes
    from ctypes import wintypes

    from PIL import Image  # pillow is available in the maintainer environment

    out_path = Path(out_path)
    out_path.parent.mkdir(parents=True, exist_ok=True)

    hwnd = _find_window(pid)
    if not hwnd:
        raise RuntimeError(f'no visible window for pid={pid}')

    user32 = ctypes.windll.user32
    gdi32 = ctypes.windll.gdi32
    rect = wintypes.RECT()
    user32.GetWindowRect(hwnd, ctypes.byref(rect))
    width, height = rect.right - rect.left, rect.bottom - rect.top
    if width <= 0 or height <= 0:
        raise RuntimeError(f'window has empty size {width}x{height}')

    hdc_screen = user32.GetWindowDC(hwnd)
    hdc_mem = gdi32.CreateCompatibleDC(hdc_screen)
    bitmap = gdi32.CreateCompatibleBitmap(hdc_screen, width, height)
    gdi32.SelectObject(hdc_mem, bitmap)
    try:
        # 2 = PW_RENDERFULLCONTENT (Windows 8.1+): required for GPU/OpenGL windows.
        ok = user32.PrintWindow(hwnd, hdc_mem, 2)
        if not ok:
            gdi32.BitBlt(hdc_mem, 0, 0, width, height, hdc_screen, 0, 0, 0x00CC0020)

        class BITMAPINFOHEADER(ctypes.Structure):
            _fields_ = [
                ('biSize', wintypes.DWORD), ('biWidth', wintypes.LONG),
                ('biHeight', wintypes.LONG), ('biPlanes', wintypes.WORD),
                ('biBitCount', wintypes.WORD), ('biCompression', wintypes.DWORD),
                ('biSizeImage', wintypes.DWORD), ('biXPelsPerMeter', wintypes.LONG),
                ('biYPelsPerMeter', wintypes.LONG), ('biClrUsed', wintypes.DWORD),
                ('biClrImportant', wintypes.DWORD),
            ]

        header = BITMAPINFOHEADER()
        header.biSize = ctypes.sizeof(BITMAPINFOHEADER)
        header.biWidth = width
        header.biHeight = -height  # top-down
        header.biPlanes = 1
        header.biBitCount = 32
        header.biCompression = 0
        buffer = ctypes.create_string_buffer(width * height * 4)
        gdi32.GetDIBits(hdc_mem, bitmap, 0, height, buffer, ctypes.byref(header), 0)
        image = Image.frombuffer('RGBA', (width, height), buffer, 'raw', 'BGRA', 0, 1)
        image = image.convert('RGB')
    finally:
        gdi32.DeleteObject(bitmap)
        gdi32.DeleteDC(hdc_mem)
        user32.ReleaseDC(hwnd, hdc_screen)

    image.save(out_path)
    return {'path': str(out_path), **stats(out_path)}


def stats(path) -> dict:
    from PIL import Image
    import numpy as np

    arr = np.asarray(Image.open(path).convert('RGB'), dtype=np.float32)
    gray = arr.mean(axis=2)
    return {
        'width': int(arr.shape[1]),
        'height': int(arr.shape[0]),
        'mean': round(float(gray.mean()), 2),
        'std': round(float(gray.std()), 2),
        'black_ratio': round(float((gray < 4.0).mean()), 3),
    }


def compare(baseline, current) -> dict:
    import numpy as np
    from PIL import Image

    a = np.asarray(Image.open(baseline).convert('RGB'), dtype=np.float32)
    b = np.asarray(Image.open(current).convert('RGB'), dtype=np.float32)
    if a.shape != b.shape:
        return {'shape_mismatch': True, 'baseline': list(a.shape), 'current': list(b.shape)}
    delta = np.abs(a - b).mean(axis=2)
    return {
        'shape_mismatch': False,
        'mean_abs_diff': round(float(delta.mean()), 2),
        'changed_ratio': round(float((delta > 20.0).mean()), 3),
    }


def main() -> int:
    ap = argparse.ArgumentParser(description='Capture or diff a client window screenshot')
    sub = ap.add_subparsers(dest='cmd', required=True)

    cap = sub.add_parser('capture')
    cap.add_argument('--pid', type=int, default=None)
    cap.add_argument('--out', required=True)

    dif = sub.add_parser('diff')
    dif.add_argument('baseline')
    dif.add_argument('current')

    args = ap.parse_args()
    if args.cmd == 'capture':
        print(capture(args.pid, args.out))
        return 0
    print(compare(args.baseline, args.current))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
