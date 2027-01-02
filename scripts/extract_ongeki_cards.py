"""Export source textures for pack_ongeki_cards.cjs. Pass a scratch directory,
the ongekid collectibles.json file, then StreamingAssets and option/A* directories
in update order. Run with uv run --with UnityPy python.
"""
import json
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import UnityPy

out, catalog, *roots = map(Path, sys.argv[1:])
out.mkdir(exist_ok=True, parents=True)
art = {}
for root in roots:
    art.update((p.name, p) for p in (root / 'assets').glob('ui_card_*'))

base = roots[0].parent
for asset in ['sharedassets1.assets', 'sharedassets9.assets', 'resources.assets']:
    for obj in UnityPy.load(str(base / asset)).objects:
        if obj.type.name != 'Sprite':
            continue
        name = obj.peek_name() or ''
        if name.startswith(('UI_CMN_PrintMark_', 'UI_CMN_AttributeIcon_')):
            obj.read().image.save(out / f'{name}.png')

def export(row):
    i = row['id']
    key = f'ui_card_chara_{i:06d}_p'
    if key not in art or f'ui_card_{i:06d}' not in art:
        return None
    for name in [key, f'ui_card_{i:06d}']:
        path = out / f'{name}.png'
        if not path.exists() or path.stat().st_mtime < art[name].stat().st_mtime:
            tex = next(o for o in UnityPy.load(str(art[name])).objects if o.type.name == 'Texture2D')
            tex.read().image.save(path, compress_level=1)
    return dict(id=i, rare=row['rare'])

with ThreadPoolExecutor(5) as pool:
    rows = pool.map(export, (r for r in json.loads(catalog.read_text()) if r['kind'] == 'card' and r.get('image')))
    (out / 'cards.json').write_text(json.dumps([r for r in rows if r]))
