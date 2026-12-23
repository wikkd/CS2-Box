#!/usr/bin/env python3
"""Adapted-integration mod units for seeded permutation testing.

A unit is a self-consistent bundle of jars (a compat mod plus its required
dependencies). The permutation runner picks units, shuffles their order and
stages the jars under numeric filename prefixes so NeoForge's mod discovery
order changes too. The real client's installed TLM 1.5.4 jar is used as the
tlm unit; every other jar comes from the established 1.21.1 NeoForge run
environment (v1_21_1/runs/client/mods).
"""
from __future__ import annotations
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent.parent
RUN_MODS = ROOT / 'v1_21_1' / 'runs' / 'client' / 'mods'
POOL = ROOT / 'build' / 'livecheck' / 'mods'

# mod id -> (label, [jar names], implied units)
UNITS: dict[str, dict] = {
    'tlm': {'label': 'TouhouLittleMaid 1.5.4', 'jars': ['touhoulittlemaid-1.5.4-neoforge+mc1.21.1.jar'], 'pool': POOL},
    'tacz': {'label': 'TACZ 1.1.8-r6', 'jars': ['tacz-1.1.8-hotfix-r6.jar']},
    'create': {'label': 'Create 6.0.10 + Aeronautics + Sable + Jetpack',
               'jars': ['create-1.21.1-6.0.10.jar', 'sable-neoforge-1.21.1-2.0.6.jar',
                        'create-aeronautics-bundled-1.21.1-1.3.2.jar', 'create_jetpack-forge-5.2.1.jar']},
    'immersive_aircraft': {'label': 'Immersive Aircraft 1.7.0',
                           'jars': ['immersive_aircraft-neoforge-1.7.0+1.21.1.jar']},
    'slashblade': {'label': 'SlashBlade: Resharped 2.1.9 + KotlinForForge',
                   'jars': ['SlashBladeResharped-2.1.9-1.21.1.jar', 'kotlinforforge-5.12.0.jar']},
    'superbwarfare': {'label': 'Superb Warfare 0.8.9.2 + KotlinForForge',
                      'jars': ['superbwarfare-0.8.9.2.jar', 'kotlinforforge-5.12.0.jar']},
    'kaleidoscope': {'label': 'Kaleidoscope Cookery + 9 addons',
                     'jars': ['kaleidoscopecookery-1.6.0-neoforge+mc1.21.1.jar', 'kaleidoscope_lib-1.1.1-neoforge+mc1.21.1.jar',
                              'kaleidoscope_grilling-1.1.1-neoforge1.21.1.jar', 'kaleidoscopetavern-1.2.0-neoforge+mc1.21.1.jar',
                              'kaleidoscopedoll-1.4.2-neoforge+mc1.21.1.jar', 'kaleidoscope_chinesefood-1.2.0-neoforge+1.21.1.jar',
                              'kaleidoscope_nether-1.1.4-neoforge+mc1.21.1.jar', 'kaleidoscope_dim_wine-1.5.8-mc1.21.1-neoforge.jar',
                              'kaleidoscope_world_liquor-1.1.12-neoforge+1.21.1.jar', 'kaleidoscope_end-1.1.0-neoforge+mc1.21.1.jar',
                              'kaleidoscope_bloodwine-1.1.0.jar']},
    'modulargolems': {'label': 'Modular Golems 3.1.44 + L2Library',
                      'jars': ['modulargolems-3.1.44.jar', 'l2library-3.0.10.jar']},
    'prefab': {'label': 'Prefab 1.0.9', 'jars': ['prefab-neoforge-1.0.9.jar']},
    'artifacts': {'label': 'Artifacts 13.2.5 + Curios',
                  'jars': ['artifacts-neoforge-13.2.5.jar', 'curios-neoforge-9.6.1+1.21.1.jar']},
    'curios': {'label': 'Curios 9.6.1', 'jars': ['curios-neoforge-9.6.1+1.21.1.jar']},
    'sophisticated': {'label': 'Sophisticated Backpacks + Core',
                      'jars': ['sophisticatedbackpacks-1.21.1-3.26.21.2249.jar', 'sophisticatedcore-1.21.1-1.5.37.2482.jar']},
    'epicfight': {'label': 'Epic Fight + Player Animator',
                  'jars': ['epic-fight-21.17.3.1-mc1.21.1-neoforge.jar', 'player-animation-lib-forge-2.0.4+1.21.1.jar']},
    'wthit': {'label': 'WTHIT + BadPackets', 'jars': ['wthit-1.21.1-neo-12.10.2.jar', 'badpackets-neo-0.8.2.jar']},
    'jade': {'label': 'Jade', 'jars': ['jade-1211.jar']},
    'entity_features': {'label': 'Entity Model/Texture Features',
                        'jars': ['entity_model_features-3.3.12-1.21-neoforge.jar', 'entity_texture_features-7.2.7-1.21-neoforge.jar']},
    'daffas': {'label': "Daffa's Arsenal 3.8.0.2 (needs TACZ)",
               'jars': ['daffasarsenal-3.8.0.2_neoforge.jar'], 'implies': ['tacz']},
}

# Units that should never share a trial (both register the same HUD layer).
CONFLICTS = [('wthit', 'jade')]

# main mod ids each unit is expected to register (for loaded-mod assertions)
UNIT_MODIDS: dict[str, list[str]] = {
    'tlm': ['touhou_little_maid'],
    'tacz': ['tacz'],
    'create': ['create', 'aeronautics_bundled', 'sable', 'create_jetpack'],
    'immersive_aircraft': ['immersive_aircraft'],
    'slashblade': ['slashblade'],
    'superbwarfare': ['superbwarfare'],
    'kaleidoscope': ['kaleidoscope_cookery', 'kaleidoscope_lib', 'kaleidoscope_grilling',
                     'kaleidoscope_tavern', 'kaleidoscope_doll', 'kaleidoscope_chinesefood',
                     'kaleidoscope_nether', 'kaleidoscope_dim_wine', 'kaleidoscope_world_liquor',
                     'kaleidoscope_end', 'kaleidoscope_bloodwine'],
    'modulargolems': ['modulargolems', 'l2library'],
    'prefab': ['prefab'],
    'artifacts': ['artifacts', 'curios'],
    'curios': ['curios'],
    'sophisticated': ['sophisticatedbackpacks', 'sophisticatedcore'],
    'epicfight': ['epicfight', 'playeranimator'],
    'wthit': ['wthit', 'badpackets'],
    'jade': ['jade'],
    'entity_features': ['entity_model_features', 'entity_texture_features'],
    'daffas': ['daffasarsenal'],
}


def unit_files(unit: str) -> list[Path]:
    spec = UNITS[unit]
    base = spec.get('pool', RUN_MODS)
    out = []
    for j in spec['jars']:
        p = Path(base) / j
        if not p.is_file():
            raise FileNotFoundError(f'integration unit {unit}: missing jar {p}')
        out.append(p)
    return out


def expand_units(chosen: list[str]) -> list[str]:
    out = []
    for u in chosen:
        if u not in out:
            out.append(u)
        for dep in UNITS[u].get('implies', []):
            if dep not in out:
                out.append(dep)
    # reject conflicting pairs by dropping the later one
    for a, b in CONFLICTS:
        if a in out and b in out:
            out.remove(b)
    return out


def stage_units(chosen: list[str], dest: Path, order: list[str] | None = None) -> list[tuple[Path, str]]:
    """Copy all jars for chosen units into dest with shuffled load-order prefixes.

    Returns [(src, staged_name)] and writes a manifest next to dest.
    """
    import hashlib, json, shutil
    chosen = expand_units(chosen)
    order = list(order or chosen)
    dest = Path(dest)
    if dest.exists():
        shutil.rmtree(dest)
    dest.mkdir(parents=True, exist_ok=True)
    seen: dict[str, Path] = {}
    pairs: list[tuple[Path, str]] = []
    idx = 0
    for u in order:
        if u not in chosen:
            continue
        for src in unit_files(u):
            if src.name in seen:
                continue
            seen[src.name] = src
            name = f'{idx:02d}__{src.name}'
            shutil.copy2(src, dest / name)
            pairs.append((src, name))
            idx += 1
    (dest / '_manifest.json').write_text(json.dumps({
        'units': order, 'files': [{'src': str(s), 'staged': n} for s, n in pairs]
    }, ensure_ascii=False, indent=2), encoding='utf-8')
    return pairs


if __name__ == '__main__':
    for u in UNITS:
        print(u, 'OK' if all(p.is_file() for p in unit_files(u)) else 'MISSING')
