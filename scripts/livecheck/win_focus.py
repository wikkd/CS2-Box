"""Bring a Java client window (by PID) to the foreground (Windows / macOS)."""
from __future__ import annotations
import sys, time

def focus_pid(pid: int) -> int:
    if sys.platform == 'darwin':
        import subprocess
        script = (f'tell application "System Events" to set frontmost of '
                  f'(first process whose unix id is {int(pid)}) to true')
        try:
            r = subprocess.run(['osascript', '-e', script], capture_output=True, timeout=8)
            return 1 if r.returncode == 0 else 0
        except Exception:
            return 0
    if sys.platform != 'win32': return 0
    import ctypes
    from ctypes import wintypes
    user32 = ctypes.windll.user32
    proto = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
    found = []
    def cb(hwnd, _):
        p = wintypes.DWORD()
        user32.GetWindowThreadProcessId(hwnd, ctypes.byref(p))
        if p.value == int(pid) and user32.IsWindowVisible(hwnd):
            found.append(hwnd)
        return True
    user32.EnumWindows(proto(cb), 0)
    n = 0
    for h in found:
        try:
            user32.ShowWindow(h, 9)  # SW_RESTORE
            user32.SetForegroundWindow(h)
            user32.BringWindowToTop(h)
            n += 1
        except Exception:
            pass
    return n

if __name__ == '__main__':
    print(focus_pid(int(sys.argv[1])))
