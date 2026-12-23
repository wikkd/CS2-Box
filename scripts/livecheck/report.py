#!/usr/bin/env python3
"""Structured report for LiveCheck (real-client + dedicated-server runtime tests)."""
from __future__ import annotations
import json, time
from pathlib import Path


class Reporter:
    def __init__(self, out_dir: Path, seed: int, meta: dict | None = None):
        self.out_dir = Path(out_dir)
        self.out_dir.mkdir(parents=True, exist_ok=True)
        self.seed = seed
        self.meta = dict(meta or {})
        self.rows: list[dict] = []
        self.t0 = time.time()

    def add(self, section: str, name: str, ok: bool, detail: str = '', *, warn: bool = False,
            evidence: str | None = None, duration: float | None = None):
        verdict = 'PASS' if ok else ('WARN' if warn else 'FAIL')
        row = {'section': section, 'name': name, 'verdict': verdict, 'detail': str(detail)}
        if evidence:
            row['evidence'] = evidence
        if duration is not None:
            row['duration_s'] = round(duration, 2)
        self.rows.append(row)
        icon = {'PASS': 'PASS', 'FAIL': 'FAIL', 'WARN': 'WARN'}[verdict]
        print(f'  [{icon}] {name}' + (f' — {detail}' if detail else ''), flush=True)
        return row

    def check(self, *args, **kw):
        """Flexible check: (section, name, cond, detail) or (name, cond, detail) [section='sync']."""
        if len(args) == 3:
            section = kw.pop('section', 'sync')
            name, cond, detail = args
        elif len(args) == 4:
            section, name, cond, detail = args
        else:
            raise TypeError(f'Reporter.check expects 3 or 4 positional args, got {len(args)}')
        return self.add(section, name, bool(cond), detail, **kw)

    def skip(self, section: str, name: str, detail: str = ''):
        row = {'section': section, 'name': name, 'verdict': 'SKIP', 'detail': str(detail)}
        self.rows.append(row)
        print(f'  [SKIP] {name}' + (f' — {detail}' if detail else ''), flush=True)
        return row

    def counts(self) -> dict:
        out = {'PASS': 0, 'FAIL': 0, 'WARN': 0, 'SKIP': 0}
        for r in self.rows:
            out[r['verdict']] = out.get(r['verdict'], 0) + 1
        return out

    def finish(self, extra: dict | None = None) -> tuple[Path, Path]:
        counts = self.counts()
        verdict = 'FAIL' if counts['FAIL'] else ('PASS' if counts['PASS'] else 'SKIP')
        data = {
            'verdict': verdict,
            'seed': self.seed,
            'elapsed_s': round(time.time() - self.t0, 1),
            'counts': counts,
            'meta': {**self.meta, **(extra or {})},
            'rows': self.rows,
            'finished_at': time.strftime('%Y-%m-%d %H:%M:%S'),
        }
        jp = self.out_dir / 'report.json'
        jp.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding='utf-8')
        md = [f'# CS2-Box LiveCheck 报告', '',
              f'- 结论: **{verdict}** — {counts["PASS"]} PASS / {counts["FAIL"]} FAIL / {counts["WARN"]} WARN / {counts["SKIP"]} SKIP',
              f'- 种子: `{self.seed}`',
              f'- 耗时: {data["elapsed_s"]}s',
              f'- 时间: {data["finished_at"]}', '']
        for k, v in data['meta'].items():
            md.append(f'- {k}: {v}')
        md += ['', '## 用例明细', '', '| 分区 | 判定 | 用例 | 详情 |', '|---|---|---|---|']
        for r in self.rows:
            d = r['detail'].replace('|', '\\|').replace('\n', ' ')[:400]
            md.append(f'| {r["section"]} | {r["verdict"]} | {r["name"]} | {d} |')
        md.append('')
        mp = self.out_dir / 'report.md'
        mp.write_text('\n'.join(md), encoding='utf-8')
        print(f'\nREPORT: {verdict} {counts} -> {mp}', flush=True)
        return mp, jp
