#!/usr/bin/env python3
"""Compile and run the fake-Minecraft reflection selftest for the universal LiveBridge.

Uses JDK 17 (the core targets --release 17), the compiled core classes and the
Gson jar from cp-v1_21_1, plus the fake net.minecraft.* / csgobox classes under
selftest/src. Writes build/livecheck/bridge_universal/selftest.json.
"""
from __future__ import annotations
import argparse, json, os, shutil, subprocess, sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import build as bridge_build  # build.py in scripts/livecheck/bridge_universal


def run(cmd, timeout=300):
    p = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
    return p.returncode, p.stdout.decode('utf-8', 'replace')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--jdk17', type=Path, default=Path(bridge_build.DEFAULT_JDKS['17']))
    args = ap.parse_args()
    build_root = bridge_build.BUILD_ROOT
    core_classes = build_root / '_core' / 'classes'
    if not core_classes.is_dir():
        print('[selftest] core classes missing; run build.py first', file=sys.stderr)
        return 2
    cp = bridge_build.parse_cp('v1_21_1')
    gson = next((e for e in cp if 'gson' in e.lower()), None)
    if not gson:
        print('[selftest] gson jar not found in cp-v1_21_1', file=sys.stderr)
        return 2
    st_dir = build_root / '_selftest'
    classes = st_dir / 'classes'
    work = st_dir / 'work'
    if classes.exists():
        shutil.rmtree(classes)
    if work.exists():
        shutil.rmtree(work)
    classes.mkdir(parents=True)
    work.mkdir(parents=True)
    srcs = sorted((HERE / 'src').rglob('*.java'))
    if not srcs:
        print('[selftest] no selftest sources', file=sys.stderr)
        return 2
    argfile = st_dir / '_javac.args'
    lines = ['-d', bridge_build.quote_arg(classes), '-encoding', 'UTF-8', '--release', '17', '-proc:none',
             '-Xlint:all,-processing,-serial,-classfile,-options,-path',
             '-cp', bridge_build.quote_arg(os.pathsep.join([str(core_classes), gson]))]
    lines += [bridge_build.quote_arg(s) for s in srcs]
    bridge_build.write_argfile(argfile, lines)
    rc, out = run([str(bridge_build._tool(args.jdk17, 'javac')), '-J-Duser.language=en', f'@{argfile}'])
    if rc != 0:
        print('[selftest] javac failed:')
        print(out[-8000:])
        return 1
    cp_run = os.pathsep.join([str(classes), str(core_classes), gson])
    rc, out = run([str(bridge_build._tool(args.jdk17, 'java')), '-cp', cp_run,
                   'com.csbox.livebridge.universal.core.BridgeSelfTest', str(work)], timeout=240)
    print(out.rstrip())
    report = work / 'selftest.json'
    if report.exists():
        shutil.copyfile(report, build_root / 'selftest.json')
        try:
            j = json.loads(report.read_text(encoding='utf-8'))
            print(f'[selftest] report: {build_root / "selftest.json"} ok={j.get("ok")} passed={j.get("passed")} failed={j.get("failed")}')
        except Exception:
            pass
    else:
        print('[selftest] no selftest.json produced', file=sys.stderr)
    return rc


if __name__ == '__main__':
    sys.exit(main())