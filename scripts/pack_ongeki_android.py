"""Bake the supplied Unity play assets into the native preview pack.

Run after extract_ongeki_materials.py, with UnityPy, Pillow and numpy.
The web viewer has its own smaller list of materials.
"""
from io import BytesIO
import json
import os
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

import numpy as np
from PIL import Image
import UnityPy
from UnityPy.helpers.MeshHelper import MeshHandler

root = Path(__file__).resolve().parents[1]
source = root / 'output/ongeki-chart-materials'
target = root / 'android/app/src/main/assets/ongeki'
library = Path(os.environ.get('ONGEKI_ROOT', Path.home() / 'Downloads'))
game = next(library.glob('SDDT_1.50*/package/mu3_Data'))
assets = game / 'StreamingAssets/assets'
materials = {p.stem: json.loads(p.read_text()) for p in (source / 'materials').glob('*.json')}
textures = {k: m['textures']['_MainTex']['texture'] for k, m in materials.items()
            if m['textures'].get('_MainTex', {}).get('texture')}
env = UnityPy.load(str(game / 'sharedassets10.assets'))
meshes = {}
for obj in env.objects:
    if obj.assets_file.name == 'sharedassets10.assets' and obj.type.name == 'Mesh':
        mesh = obj.read()
        meshes[mesh.m_Name] = mesh


def geometry(mesh):
    h = MeshHandler(mesh)
    h.process()
    return np.array(h.m_Vertices), np.array(h.m_UV0), [t for part in h.get_triangles() for t in part]


def image(name):
    return Image.open(source / 'textures' / (name + '.png')).convert('RGBA')


def store(name, data):
    pack.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)


def sprite(name, im):
    f = BytesIO()
    im.save(f, 'PNG')
    store(name + '.png', f.getvalue())


def laser(name, rows, frame):
    # FX_Unlit_Rate_3Tex. All three samplers use bilinear repeat. There is
    # no time uniform in this pass. Preserve HDR until the final clamp.
    m = materials[name]
    y, x = np.mgrid[:384, :96]
    v = (y + .5) / 384
    # Each mesh row spans U=0..1. Warp to its original width before projection.
    u = ((x + .5) / 96 - .5) / np.interp(v, *zip(*rows)) + .5
    # FX_CopyMat_SetColor2_Pulse overrides the serialized static tint.
    tint = m['colors']['_TintColor']
    if name == 'Laser_Rate':
        tint = (1., 0., .6, .266) if frame % 4 < 2 else (.933824, .185391, .541542, 1.)
    rgba = np.array(tint)
    rgba[:3] *= 2 ** m['floats']['_Exposure']
    rgba[3] *= m['floats']['_Opacity']
    for slot in ('_MainTex', '_Tex2', '_Tex3'):
        t = m['textures'][slot]
        tex = np.asarray(image(t['texture']), dtype=float) / 255
        h, w = tex.shape[:2]
        s = (u * t['scale'][0] + t['offset'][0]) * w - .5
        r = (1 - v * t['scale'][1] - t['offset'][1]) * h - .5
        if name == 'Laser_Rate' and slot == '_MainTex':
            s += .02 * frame * w
            r += .07 * frame * h
        i, j = np.floor(s).astype(int), np.floor(r).astype(int)
        a, b = (s-i)[..., None], (r-j)[..., None]
        def row(n):
            return tex[n % h, i % w] * (1-a) + tex[n % h, (i+1) % w] * a
        rgba = rgba * (row(j) * (1-b) + row(j+1) * b)
    rgba[(u<0)|(u>1)] = 0
    sprite(name+'_'+str(frame), Image.fromarray(np.rint(255 * rgba.clip(0, 1)).astype('uint8')))


def raster(dst, zbuf, vertices, uv, faces, tex, repeat=False):
    """Orthographic view of a prefab, with a shared per-pixel depth buffer."""
    h, w = dst.shape[:2]
    th, tw = tex.shape[:2]
    for face in faces:
        ids = list(face)
        tri = vertices[ids]
        x0, y0 = np.maximum(0, np.floor(tri[:, :2].min(axis=0)).astype(int))
        x1, y1 = np.minimum([w, h], np.ceil(tri[:, :2].max(axis=0)).astype(int))
        if x0 >= x1 or y0 >= y1:
            continue
        (a,b),(c,d),(e,f) = tri[:, :2]
        det = (d-f)*(a-e)+(e-c)*(b-f)
        if abs(det) < 1e-7:
            continue
        yy, xx = np.ogrid[y0:y1, x0:x1]
        x, y = xx+.5-e, yy+.5-f
        l = ((d-f)*x+(e-c)*y)/det
        m = ((f-b)*x+(a-e)*y)/det
        n = 1-l-m
        iy, ix = np.where(np.minimum(np.minimum(l,m),n) >= -1e-6)
        if not len(ix):
            continue
        weights = np.column_stack((l[iy,ix],m[iy,ix],n[iy,ix]))
        z = weights @ tri[:,2]
        u,v = (weights @ uv[ids]).T
        tx = ((u % 1 if repeat else u)*tw).astype(int).clip(0,tw-1)
        color = tex[((1-v)*th).astype(int).clip(0,th-1),tx]
        iy += y0
        ix += x0
        keep = (z >= zbuf[iy,ix]) & (color[:,3] > 4)
        dst[iy[keep],ix[keep]] = color[keep]
        zbuf[iy[keep],ix[keep]] = z[keep]


def model(key):
    prefab = json.loads((source / 'prefabs' / (key+'.json')).read_text())
    mine = key.startswith('nt_mine')
    w,h = (448,400) if key=='nt_flick' else (384,256)
    for layer in ('base','light'):
        pixels = np.zeros((h,w,4),dtype='uint8')
        depth = np.full((h,w),-np.inf)
        def order(node):
            mesh = next((r.get("mesh") or "" for r in node["renderers"]), "")
            return next((i for i, part in enumerate(("frame","out","core","line")) if part in mesh),4)
        for node in sorted(prefab['nodes'], key=order):
            for renderer in node['renderers']:
                name = renderer.get('mesh')
                if not renderer['materials']:
                    continue
                mat = renderer['materials'][0]
                if not name or not renderer['enabled'] or (layer=='light') != mat.endswith('_add'):
                    continue
                if key=='nt_end_wht' and mat!='nt_tap_base':
                    continue
                if key.startswith('nt_holdend_') and not name.startswith(('nt_tap_end_', 'nt_tap_frame_std')):
                    continue
                xyz,uv,tri = geometry(meshes[name])
                transform = node['transform']
                xyz = xyz * transform['scale'] + transform['position']
                x,y,z = xyz.T
                if mine:
                    p = np.column_stack((w*(.5+x*.46),h*(.5-z*.42),y))
                else:
                    # View down the field, slightly above the model.
                    p = np.column_stack((w/2+x*96,h/2-(y*.92+z*.392)*96,y*.392-z*.92))
                if mat=='nt_flick_line':
                    texture = np.array([[np.array(materials[mat]['colors']['_TintColor'])*255]],dtype='uint8')
                else:
                    texture = np.asarray(image(textures[mat]))
                # Concentric shells are painted in material order. Only triangles
                # within a single shell share a depth test.
                depth.fill(-np.inf)
                raster(pixels,depth,p,uv,tri,texture,name=='nt_flick_arrow')
        if pixels.any():
            sprite(key if layer=='base' else key+'_light',Image.fromarray(pixels))


def glow(key, mesh):
    # Particle renderer "hakko" uses an untextured mesh, not the tap artwork.
    prefab = json.loads((source/'prefabs'/(key+'.json')).read_text())
    node = next(n for n in prefab['nodes'] if n['name']=='hakko')
    xyz,uv,tri = geometry(meshes[mesh])
    x,y,z = (xyz*node['transform']['scale']).T
    p = np.column_stack((256+x*96,144-(y*.92+z*.392)*96,y*.392-z*.92))
    pixels = np.zeros((288,512,4),dtype='uint8')
    raster(pixels,np.full((288,512),-np.inf),p,uv,tri,np.full((1,1,4),255,dtype='uint8'))
    sprite(key,Image.fromarray(pixels))


def player(num):
    name = 'ch_%06d' % num
    bundle = UnityPy.load(str(assets/name))
    tex = next(o.read().image for o in bundle.objects if o.type.name=='Texture2D'
               and o.read().m_Name==name+'_body_di').convert('RGBA')
    pixels = np.zeros((320,320,4),dtype='uint8')
    depth = np.full((320,320),-np.inf)
    for obj in bundle.objects:
        if obj.type.name!='Mesh' or obj.read().m_Name not in ('mesh_body','mesh_head'):
            continue
        xyz,uv,tri = geometry(obj.read())
        x,y,z = xyz.T
        p = np.column_stack((160+x*245,287-(y*.88+z*.475)*245,y*.475-z*.88))
        raster(pixels,depth,p,uv,tri,np.asarray(tex),True)
    sprite(name,Image.fromarray(pixels).resize((200,200),Image.Resampling.LANCZOS))


def judgments():
    # The judgment atlas lives in a different scene from the counters.
    ui = UnityPy.load(str(game / 'sharedassets9.assets'))
    text = next(o.read() for o in ui.objects if o.type.name == 'Sprite'
                and o.read().m_Name == 'UI_PLY_Judgment_Text_CriticalBreak')
    sprite('critical_break', text.image)
    numbers = next(o.read().image for o in env.objects if o.type.name == 'Sprite'
                   and o.read().m_Name == 'UI_NUM_36pt_00')
    for i in range(10):
        x, y = i % 4, i // 4
        sprite('combo_' + str(i), numbers.crop((x*40,y*43,x*40+40,y*43+43)))


def stage():
    bundle = UnityPy.load(str(assets/'fx_chapter_bg_0400101'))
    texture = next(o.read() for o in bundle.objects if o.type.name == 'Texture2D'
                   and o.read().m_Name == 'FX_UI_BG_SLC_0400101')
    im = texture.image.convert('RGB')
    im.thumbnail((1024,576), Image.Resampling.LANCZOS)
    im.save(target/'stage400101.webp', quality=86)


def header_sprite(item):
    # UnityPy returns the trimmed atlas region. The UI uses the full sprite
    # rect, with textureRectOffset measured from its bottom-left corner.
    image = item.image
    size = round(item.m_Rect.width), round(item.m_Rect.height)
    if image.size == size:
        return image
    offset = item.m_RD.textureRectOffset
    result = Image.new('RGBA', size)
    result.paste(image, (round(offset.x), size[1] - round(offset.y) - image.height))
    return result


def header():
    # ANM_CMN_UserDeta_01, ANM_SWH_UserBP_00 and ANM_PLY_PlayMusic_00.
    # The player's own plate is loaded separately from the profile.
    sprites = {
        'UI_CMN_Signage_UserRank_BG_05': 'hud_ribbon',
        'UI_CMN_Signage_UserRank_Rank_22': 'hud_soka',
        'UI_CMN_Signage_UserLevel_hyphen': 'hud_level',
        'UI_CMN_Signage_UserName_BG': 'hud_name',
        'UI_CMN_Signage_CharaIcon_base': 'hud_frame',
        'UI_NUM_24pt_00': 'hud_bp',
        'UI_NUM_50pt_01_MusicLevel': 'hud_music_level',
        'UI_NUM_24pt_MusicLevel_Plus': 'hud_plus',
    }
    for i, rarity in enumerate(['normal', 'silver', 'gold', 'platinum', 'rainbow']):
        sprites[f'UI_CMN_Signage_UserTitle_0{i}'] = 'hud_title_' + rarity
    for kind in ['Basic', 'Advanced', 'Expert', 'Master', 'Lunatic', 'Mirror_On', 'Mirror_Off']:
        sprites['UI_PLY_Userinfo_MusicBase_' + kind] = 'hud_' + kind.lower()
    for i, color in enumerate(['Bule', 'Green', 'Orange', 'Red', 'Purple', 'Bronze',
                               'Silver', 'Gold', 'Platinum', 'Rainbow', 'Rainbow', 'Rainbow']):
        key = f'UI_NUM_30pt_Rating_{i:02}{color}'
        sprites[key] = f'hud_rating_{i}'
        sprites[key + '_Header'] = f'hud_rating_label_{i}'
    for filename in ['resources.assets', 'sharedassets1.assets']:
        scene = UnityPy.load(str(game / filename))
        for obj in scene.objects:
            if obj.assets_file.name != filename:
                continue
            if obj.type.name == 'Sprite':
                item = obj.read()
                if item.m_Name in sprites:
                    sprite(sprites.pop(item.m_Name), header_sprite(item))
            elif obj.type.name == 'Material':
                material = obj.read()
                if material.m_Name == 'UI_ANM_NUM_Rating_Rainbow':
                    mask = dict(material.m_SavedProperties.m_TexEnvs)['_MaskTex'].m_Texture.read().image
                    shine = Image.new('RGBA', mask.size, 'white')
                    shine.putalpha(mask.getchannel('R'))
                    sprite('hud_shine', shine)
    if sprites:
        raise ValueError(f'Missing header sprites: {list(sprites)}')
    icon = UnityPy.load(str(assets / 'ui_card_icon_100001_s'))
    sprite('hud_avatar', next(o.read().image for o in icon.objects if o.type.name == 'Texture2D'))


target.mkdir(parents=True,exist_ok=True)
temp = target/'play.zip.part'
with ZipFile(temp,'w') as pack:
    xyz,uv,_ = geometry(meshes['FX_Laser_Poly'])
    rows = sorted([round(float(v),6),round(float(x*2),6)] for (x,_,_),(_,v) in zip(xyz,uv) if x>0)
    laser('Laser_Rate3', rows, 0)
    # (.02, -.07) UV per 60 Hz frame, both offsets repeat after 100 frames.
    for frame in range(100):
        laser('Laser_Rate', rows, frame)
    for k in ['nt_flick','nt_end_wht','nt_hold_wht',
              'nt_tap_blk','nt_tap_sblk','nt_hold_blk','nt_end_blk'] + [
        'nt_'+kind+'_'+color for color in ['red','grn','blu','vio','pur']
        for kind in (['tap','hold','holdend'] if color in ('pur','vio') else ['tap','end'])
    ] + ['nt_mine'+kind+'2_'+color for color in ['red','pur','blk'] for kind in ['needle','rect']]:
        model(k)
    glow('nt_ex_red','nt_tap_glow')
    glow('nt_ex_flick','nt_tap_frame_org')
    for tone in ['pur','vio']:
        glow('nt_ex_'+tone,'nt_tap_out_'+tone)
        glow('nt_exhold_'+tone,'nt_hold_out_'+tone)
    for n in (1001,1002,1004):
        player(n)
    judgments()
    header()
    stage()
    names = set('''fd_sidewall fd_checkline fd_circuit01 fd_circuit02 fd_charaline fd_charazone fd_startline
        nt_mine_red nt_mine_pur nt_mine_blk nt_mine_blk_core_inside nt_mine_blk_glow_dark
        nt_mine_red_sparkptn nt_bell_01 nt_bell_02 nt_bell_shadow01
        FX_Prepare_Line FX_Prepare_Line2 Charge_Circle Charge_Light Bullet_Flower2
        FX_Laser_01Prepare_Line_Border FX_Laser_02Start_Needle
        Tap_Wave Tap_Core Tap_Refraction Hold_Charge Hold_Core Hold_Flower Release_Launch Release_Shine
        CatchBell_Shine CatchBell_Particle CatchBell_Ghost CatchBell_Wave Explode_Twinkle
        Bullet_Flower Bullet_CoreShine Bullet_Needle'''.split())
    files = {textures[n] for n in names}
    files.update(p.stem for p in (source/'textures').glob('nt_line*.png'))
    for name in sorted(files):
        im = image(name)
        if name=='fd_circuit01':
            im.thumbnail((1024,1024))
        sprite(name,im)
    store('aliases.json',json.dumps({k:textures[k] for k in sorted(names)}).encode())
temp.replace(target/'play.zip')
