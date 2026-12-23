import json, zipfile, hashlib, re
from pathlib import Path
m = json.load(open('build/livecheck/bridge_universal/manifest.json', encoding='utf-8'))
print('modules', len(m['modules']), 'selftest', m['selftest']['ok'], m['selftest']['passed'], m['selftest']['failed'])
for x in m['modules']:
    j = Path(x['jar']); b = j.read_bytes()
    assert hashlib.sha256(b).hexdigest() == x['jar_sha256'], 'sha mismatch ' + x['module']
    z = zipfile.ZipFile(j); names = z.namelist()
    assert z.testzip() is None
    assert names[0] == 'META-INF/MANIFEST.MF'
    meta = x['metadata']
    mt = z.read(meta).decode('utf-8')
    boot = x['bootstrap'].replace('.', '/') + '.class'
    assert boot in names, boot
    if meta.endswith('.json'):
        assert '"client"' in mt and x['bootstrap'] in mt
    else:
        lv = re.search(r'loaderVersion="([^"]+)"', mt).group(1)
        print(f"{x['module']:14s} {x['loader']:8s} metadata={meta:28s} loaderVersion={lv:6s} entries={len(names):2d} bootstrap={boot.split('/')[-1]} sha={x['jar_sha256'][:12]}")
        continue
    print(f"{x['module']:14s} {x['loader']:8s} metadata={meta:28s} entries={len(names):2d} bootstrap={boot.split('/')[-1]} sha={x['jar_sha256'][:12]}")
print('all jar + metadata + sha checks OK')