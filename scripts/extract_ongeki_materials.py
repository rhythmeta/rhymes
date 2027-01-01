#!/usr/bin/env python3
"""Decode the ONGEKI in-game chart materials from an SDDT Unity dump.

The play scene stores its note/field/effect prefabs in a sharedassets file
(sharedassets10.assets in 1.50.00).  This script walks those prefabs, resolves
their Material/Shader/Texture2D/Mesh references, and writes a self-contained
pack (PNG + JSON) for a renderer.
"""

from __future__ import annotations

import argparse
import collections
import json
import math
import re
import struct
from pathlib import Path

import UnityPy
from PIL import Image, ImageDraw


BLEND_MODES = {
    0: "Zero",
    1: "One",
    2: "DstColor",
    3: "SrcColor",
    4: "OneMinusDstColor",
    5: "SrcAlpha",
    6: "OneMinusSrcColor",
    7: "DstAlpha",
    8: "OneMinusDstAlpha",
    9: "SrcAlphaSaturate",
    10: "OneMinusSrcAlpha",
}

FORMAT_BYTES = {
    0: 4, 1: 2, 2: 1, 3: 1, 4: 2, 5: 2, 6: 1, 7: 1, 8: 2, 9: 2, 10: 4, 11: 4
}

EFFECT_ROOTS = {
    "Tap", "Hold", "Release", "Explode", "FX_Tap_Hit", "FX_Tap_Break",
    "FX_Tap_CBreak", "FX_Tap_PBreak", "FX_Hold_White", "FX_Release_Hit",
    "FX_Release_Break", "FX_Release_CBreak", "FX_Release_PBreak",
    "FX_Catch_Bell",
}

FIELD_ROOTS = {
    "fd_field", "fd_charaline", "fd_checkbar", "fd_guidpole", "FieldShadow",
    "PrimitiveMesh", "NotesPrimitiveManager",
}


def round_list(values, digits=5):
    return [round(float(v), digits) for v in values]


def keyword_list(value):
    if not value:
        return []
    if isinstance(value, str):
        return value.split()
    return list(value)


def read_components(data, offset, fmt, dim, count, stride):
    formats = {0: "f", 1: "e", 2: "B", 3: "b", 4: "H", 5: "h",
               6: "B", 7: "b", 8: "H", 9: "h", 10: "I", 11: "i"}
    code = formats.get(fmt, "f")
    scale = 1.0
    if fmt == 2:
        scale = 1.0 / 255.0
    elif fmt == 4:
        scale = 1.0 / 65535.0
    elif fmt == 5:
        scale = 1.0 / 32767.0
    values = []
    for i in range(count):
        row = struct.unpack_from("<" + code * dim, data, offset + i * stride)
        values.append([v * scale for v in row])
    return values


def mesh_payload(mesh):
    vd = mesh.m_VertexData
    data = vd.m_DataSize
    count = vd.m_VertexCount
    channels = {
        i: (c.offset, c.format, c.dimension)
        for i, c in enumerate(vd.m_Channels) if c.dimension
    }
    # These Unity 5 meshes interleave all attributes within a single vertex stream.
    if any(vd.m_Channels[i].stream != 0 for i in channels):
        raise ValueError(f"{mesh.m_Name}: multiple vertex streams are not supported")
    stride = max(
        off + dim * FORMAT_BYTES.get(fmt, 4)
        for off, fmt, dim in channels.values()
    )
    out = {
        "name": mesh.m_Name,
        "vertexCount": count,
        "channels": {
            str(i): {"offset": off, "format": fmt, "dimension": dim}
            for i, (off, fmt, dim) in channels.items()
        },
        "subMeshes": [
            {"firstByte": s.firstByte, "indexCount": s.indexCount,
             "topology": s.topology}
            for s in mesh.m_SubMeshes
        ],
    }
    for key, channel in (("positions", 0), ("normals", 1), ("colors", 2),
                         ("uv0", 3), ("uv1", 4), ("tangents", 7)):
        if channel not in channels:
            continue
        off, fmt, dim = channels[channel]
        rows = read_components(data, off, fmt, dim, count, stride)
        if key == "positions":
            out[key] = [round_list(r) for r in rows]
        elif key == "colors":
            out[key] = [round_list(r, 4) for r in rows]
        elif key == "uv0":
            out["uvs"] = [round_list(r) for r in rows]
        else:
            out[key] = [round_list(r) for r in rows]
    raw = bytes(mesh.m_IndexBuffer)
    index_format = getattr(mesh, "m_IndexFormat", None)
    if index_format is None:
        # Unity 5.6 leaves this unset; infer it from the serialized buffer.
        first_count = mesh.m_SubMeshes[0].indexCount if mesh.m_SubMeshes else 0
        index_format = 0 if first_count * 2 == len(raw) else 1
    code = "H" if index_format == 0 else "I"
    size = 2 if index_format == 0 else 4
    n = len(raw) // size
    indices = list(struct.unpack_from("<" + code * n, raw, 0)) if n else []
    out["indices"] = indices
    if out["subMeshes"]:
        sub = out["subMeshes"][0]
        start = sub["firstByte"] // size
        out["triangles"] = indices[start:start + sub["indexCount"]]
    return out


def minmax_curve(curve):
    if curve is None:
        return None
    keys = []
    try:
        for k in curve.maxCurve.m_Curve:
            keys.append([round(k.time, 4), round(k.value, 4)])
    except Exception:
        pass
    return {
        "mode": getattr(curve, "minMaxState", None),
        "scalar": round(float(getattr(curve, "scalar", 0)), 5),
        "minScalar": round(float(getattr(curve, "minScalar", 0)), 5),
        "keys": keys,
    }


def gradient_payload(grad):
    if grad is None:
        return None
    def color(c):
        return [round(c.r, 4), round(c.g, 4), round(c.b, 4), round(c.a, 4)]
    return {
        "mode": getattr(grad, "minMaxState", None),
        "maxColor": color(grad.maxColor) if getattr(grad, "maxColor", None) else None,
        "minColor": color(grad.minColor) if getattr(grad, "minColor", None) else None,
    }


def particle_payload(ps):
    im = ps.InitialModule
    return {
        "lengthInSec": round(float(ps.lengthInSec), 4),
        "looping": bool(ps.looping),
        "playOnAwake": bool(ps.playOnAwake),
        "prewarm": bool(ps.prewarm),
        "simulationSpeed": round(float(ps.simulationSpeed), 4),
        "startDelay": minmax_curve(ps.startDelay),
        "maxParticles": int(im.maxNumParticles),
        "startLifetime": minmax_curve(im.startLifetime),
        "startSpeed": minmax_curve(im.startSpeed),
        "startSize": minmax_curve(im.startSize),
        "startColor": gradient_payload(im.startColor),
        "gravityModifier": minmax_curve(im.gravityModifier),
    }


class Exporter:
    def __init__(self, root: Path, out: Path, include_intro: bool = False):
        self.root = root
        self.out = out
        self.include_intro = include_intro
        self.env = UnityPy.load(str(root))
        self.by_file = collections.defaultdict(list)
        for obj in self.env.objects:
            self.by_file[obj.assets_file.name].append(obj)
        self.gameplay_file = self.find_gameplay_file()
        self.objs = {o.path_id: o for o in self.by_file[self.gameplay_file]}
        self.material_cache = {}
        self.texture_cache = {}
        self.texture_records = {}
        self.mesh_records = {}
        self.shader_records = {}
        self.prefab_records = {}
        self.material_uses = collections.defaultdict(set)
        self.build_graph()

    def find_gameplay_file(self):
        hits = collections.Counter()
        for obj in self.env.objects:
            if obj.type.name != "GameObject":
                continue
            try:
                name = obj.read().m_Name
            except Exception:
                continue
            if name in ("nt_tap_pur", "fd_field", "NotesPrimitiveManager"):
                hits[obj.assets_file.name] += 1
        if hits:
            return hits.most_common(1)[0][0]
        return "sharedassets10.assets"

    def build_graph(self):
        self.go_name = {}
        self.go_comps = {}
        self.tr_go = {}
        self.tr_father = {}
        self.tr_children = collections.defaultdict(list)
        for pid, obj in self.objs.items():
            if obj.type.name == "GameObject":
                try:
                    d = obj.read()
                    self.go_name[pid] = d.m_Name
                    self.go_comps[pid] = [c.component.path_id for c in d.m_Component]
                except Exception:
                    pass
            elif obj.type.name in ("Transform", "RectTransform"):
                try:
                    d = obj.read()
                    self.tr_go[pid] = d.m_GameObject.path_id
                    self.tr_father[pid] = d.m_Father.path_id
                    self.tr_children[d.m_Father.path_id].append(pid)
                except Exception:
                    pass
        self.go_tr = {v: k for k, v in self.tr_go.items()}
        self.roots = {}
        for tr, go in self.tr_go.items():
            if self.tr_father.get(tr, 0) == 0 and go in self.go_name:
                self.roots.setdefault(self.go_name[go], go)

    def is_core_root(self, name):
        if name in FIELD_ROOTS or name in EFFECT_ROOTS:
            return True
        if name.startswith(("nt_", "FX_Bullet", "FX_Laser")):
            return True
        if name.startswith(("Evt_Flick_", "Evt_CR_Flick_")):
            return True
        if self.include_intro and name.startswith(("FX_BattleStart", "Evt_WaveShift")):
            return True
        return False

    def category_for(self, name):
        if name.startswith(("nt_",)):
            return "notes"
        if name.startswith(("fd_", "FieldShadow", "PrimitiveMesh", "NotesPrimitiveManager")):
            return "field"
        if name.startswith("FX_Bullet"):
            return "bullet"
        if name.startswith("FX_Laser"):
            return "beam"
        if name.startswith(("FX_BattleStart", "Evt_WaveShift")):
            return "intro"
        return "effects"

    def material_category(self, name):
        if name.startswith("fd_") or name in ("ShadowPlane", "Primitive"):
            return "field"
        if name.startswith("nt_"):
            return "notes"
        if name.startswith("Bullet_"):
            return "bullet"
        if name.startswith(("FX_Laser", "Laser_", "FX_Prepare", "Charge_")):
            return "beam"
        if name.startswith(("FX_BattleStart", "Evt_BattleStart", "Evt_WS_", "FX_Evt_",
                            "FX_GridExperiment", "Trigon", "Quad_Wall", "WF_",
                            "Graphics_Pipe", "Tetrahedron", "Evt_Battlestart")):
            return "intro"
        return "effects"

    def resolve_material(self, ptr):
        try:
            mat = ptr.read()
        except Exception:
            return None
        key = (ptr.assetsfile.name if ptr.assetsfile else "?", ptr.path_id)
        if key not in self.material_cache:
            self.material_cache[key] = mat
        return mat

    def material_tex_names(self, mat):
        result = {}
        for prop, env in (mat.m_SavedProperties.m_TexEnvs or []):
            if not env.m_Texture or not env.m_Texture.path_id:
                continue
            try:
                tex = env.m_Texture.read()
            except Exception:
                continue
            if tex.object_reader.type.name == "Texture2D":
                result[prop] = tex.m_Name
        return result

    def shader_payload(self, mat):
        name = None
        passes = []
        props = []
        try:
            if not mat.m_Shader.path_id:
                return name, passes, props
            shader = mat.m_Shader.read()
            parsed = getattr(shader, "m_ParsedForm", None)
            name = getattr(parsed, "m_Name", None) or shader.m_Name
            if parsed:
                for p in parsed.m_PropInfo.m_Props or []:
                    props.append({
                        "name": p.m_Name, "type": p.m_Type,
                        "description": p.m_Description,
                        "default": round_list([p.m_DefValue_0_, p.m_DefValue_1_,
                                               p.m_DefValue_2_, p.m_DefValue_3_]),
                    })
                for sub in parsed.m_SubShaders or []:
                    for p in sub.m_Passes or []:
                        st = p.m_State
                        def val(x):
                            return getattr(x, "val", x)
                        b = st.rtBlend0
                        passes.append({
                            "name": p.m_Name,
                            "keywords": list(p.m_NameIndices.keys()) if hasattr(p.m_NameIndices, "keys") else [],
                            "cull": val(st.culling), "zTest": val(st.zTest),
                            "zWrite": val(st.zWrite),
                            "blend": {
                                "src": BLEND_MODES.get(int(val(b.srcBlend)), val(b.srcBlend)),
                                "dst": BLEND_MODES.get(int(val(b.destBlend)), val(b.destBlend)),
                                "srcAlpha": BLEND_MODES.get(int(val(b.srcBlendAlpha)), val(b.srcBlendAlpha)),
                                "dstAlpha": BLEND_MODES.get(int(val(b.destBlendAlpha)), val(b.destBlendAlpha)),
                                "op": val(b.blendOp),
                            },
                            "tags": [(t.k, t.v) for t in (p.m_Tags.tags if hasattr(p.m_Tags, "tags") else [])],
                        })
        except Exception:
            pass
        return name, passes, props

    def blend_label(self, keywords, passes):
        kw = " ".join(keywords or [])
        if "BLEND_ADD" in kw or "_ALPHABLEND_ON" in kw:
            return "additive"
        if "BLEND_BASIC" in kw:
            return "alpha"
        if passes:
            b = passes[0]["blend"]
            src, dst = b["src"], b["dst"]
            if src == "One" and dst == "One":
                return "additive"
            if src == "One" and dst == "OneMinusSrcColor":
                return "additive-soft"
            if src == "SrcAlpha" and dst == "One":
                return "additive-alpha"
            if src == "SrcAlpha" and dst == "OneMinusSrcAlpha":
                return "alpha"
            if src == "One" and dst == "Zero":
                return "opaque"
            if src == "One" and dst == "OneMinusSrcAlpha":
                return "premultiplied"
        return "custom"

    def collect_prefab(self, name, go, seen=None):
        if seen is None:
            seen = set()
        if go in seen:
            return None
        seen.add(go)
        nodes = []
        materials = set()
        meshes = set()

        def node(go_id, parent_path, local_tr, depth):
            node_name = self.go_name.get(go_id, f"#{go_id}")
            path = f"{parent_path}/{node_name}" if parent_path else node_name
            node_obj = {
                "path": path,
                "name": node_name,
                "transform": local_tr,
                "renderers": [],
            }
            mesh_filter_mesh = None
            comp_objs = []
            for cid in self.go_comps.get(go_id, []):
                obj = self.objs.get(cid)
                if not obj:
                    continue
                try:
                    data = obj.read()
                except Exception:
                    continue
                comp_objs.append((obj, data))
                if obj.type.name == "MeshFilter":
                    try:
                        if data.m_Mesh.path_id:
                            mesh = data.m_Mesh.read()
                            mesh_filter_mesh = mesh.m_Name
                            meshes.add(mesh.m_Name)
                            self.mesh_records.setdefault(mesh.m_Name, mesh)
                    except Exception:
                        pass
            for obj, data in comp_objs:
                tn = obj.type.name
                if tn in ("MeshRenderer", "SkinnedMeshRenderer"):
                    mats = []
                    for p in getattr(data, "m_Materials", []) or []:
                        mat = self.resolve_material(p)
                        if mat:
                            mats.append(mat.m_Name)
                            materials.add(mat.m_Name)
                            self.material_uses[mat.m_Name].add(name)
                    node_obj["renderers"].append({
                        "type": tn, "mesh": mesh_filter_mesh,
                        "materials": mats, "enabled": bool(getattr(data, "m_Enabled", True)),
                    })
                elif tn == "ParticleSystemRenderer":
                    mats = []
                    for p in getattr(data, "m_Materials", []) or []:
                        mat = self.resolve_material(p)
                        if mat:
                            mats.append(mat.m_Name)
                            materials.add(mat.m_Name)
                            self.material_uses[mat.m_Name].add(name)
                    node_obj["renderers"].append({
                        "type": tn, "materials": mats,
                        "enabled": bool(getattr(data, "m_Enabled", True)),
                        "renderMode": getattr(data, "m_RenderMode", None),
                        "sortMode": getattr(data, "m_SortMode", None),
                        "lengthScale": round(float(getattr(data, "m_LengthScale", 0)), 4),
                        "velocityScale": round(float(getattr(data, "m_VelocityScale", 0)), 4),
                    })
                elif tn in ("LineRenderer", "TrailRenderer"):
                    mats = []
                    for p in getattr(data, "m_Materials", []) or []:
                        mat = self.resolve_material(p)
                        if mat:
                            mats.append(mat.m_Name)
                            materials.add(mat.m_Name)
                            self.material_uses[mat.m_Name].add(name)
                    node_obj["renderers"].append({"type": tn, "materials": mats})
                elif tn == "SpriteRenderer":
                    mats = []
                    for p in getattr(data, "m_Materials", []) or []:
                        mat = self.resolve_material(p)
                        if mat:
                            mats.append(mat.m_Name)
                            materials.add(mat.m_Name)
                            self.material_uses[mat.m_Name].add(name)
                    node_obj["renderers"].append({"type": tn, "materials": mats})
                elif tn == "ParticleSystem":
                    try:
                        node_obj["particle"] = particle_payload(data)
                    except Exception:
                        pass
            nodes.append(node_obj)
            tr_id = self.go_tr.get(go_id)
            for child_tr in self.tr_children.get(tr_id, []):
                child_go = self.tr_go.get(child_tr)
                if child_go:
                    child_obj = self.objs.get(child_tr)
                    child_local = {}
                    try:
                        ct = child_obj.read()
                        child_local = {
                            "position": round_list([ct.m_LocalPosition.x, ct.m_LocalPosition.y, ct.m_LocalPosition.z]),
                            "rotation": round_list([ct.m_LocalRotation.x, ct.m_LocalRotation.y, ct.m_LocalRotation.z, ct.m_LocalRotation.w]),
                            "scale": round_list([ct.m_LocalScale.x, ct.m_LocalScale.y, ct.m_LocalScale.z]),
                        }
                    except Exception:
                        pass
                    node(child_go, path, child_local, depth + 1)

        root_tr_id = self.go_tr.get(go)
        root_tr = {}
        if root_tr_id:
            try:
                t = self.objs[root_tr_id].read()
                root_tr = {
                    "position": round_list([t.m_LocalPosition.x, t.m_LocalPosition.y, t.m_LocalPosition.z]),
                    "rotation": round_list([t.m_LocalRotation.x, t.m_LocalRotation.y, t.m_LocalRotation.z, t.m_LocalRotation.w]),
                    "scale": round_list([t.m_LocalScale.x, t.m_LocalScale.y, t.m_LocalScale.z]),
                }
            except Exception:
                pass
        node(go, "", root_tr, 0)
        return {
            "name": name,
            "category": self.category_for(name),
            "nodes": nodes,
            "materials": sorted(materials),
            "meshes": sorted(meshes),
        }

    def export_materials(self):
        names = set()
        for name in self.roots:
            if self.is_core_root(name):
                prefab = self.collect_prefab(name, self.roots[name])
                if prefab:
                    self.prefab_records[name] = prefab
                    names.update(prefab["materials"])
        # include materials referenced by renderers but missed by the tree walker
        for mat_name, uses in self.material_uses.items():
            if uses:
                names.add(mat_name)
        material_objs = {}
        for obj in self.by_file[self.gameplay_file]:
            if obj.type.name != "Material":
                continue
            try:
                mat = obj.read()
            except Exception:
                continue
            if mat.m_Name in names and mat.m_Name not in material_objs:
                material_objs[mat.m_Name] = (obj, mat)
        return material_objs

    def export_texture(self, tex, category):
        name = tex.m_Name
        if name in self.texture_records:
            return self.texture_records[name]
        try:
            image = tex.image
        except Exception:
            return None
        safe = re.sub(r"[^A-Za-z0-9_.+-]+", "_", name)
        path = self.out / "textures" / f"{safe}.png"
        path.parent.mkdir(parents=True, exist_ok=True)
        image.save(path)
        record = {
            "name": name,
            "file": f"textures/{safe}.png",
            "width": image.width,
            "height": image.height,
            "mode": image.mode,
            "category": category,
            "source": tex.assets_file.name,
            "pathId": tex.object_reader.path_id,
            "format": getattr(tex, "m_TextureFormat", None),
            "mipCount": getattr(tex, "m_MipCount", None),
            "filterMode": getattr(getattr(tex, "m_TextureSettings", None), "m_FilterMode", None),
            "wrapMode": getattr(getattr(tex, "m_TextureSettings", None), "m_WrapMode", None),
        }
        self.texture_records[name] = record
        return record

    def export_all(self):
        (self.out / "textures").mkdir(parents=True, exist_ok=True)
        (self.out / "materials").mkdir(parents=True, exist_ok=True)
        (self.out / "meshes").mkdir(parents=True, exist_ok=True)
        (self.out / "prefabs").mkdir(parents=True, exist_ok=True)

        material_objs = self.export_materials()
        materials_manifest = {}
        for name, (obj, mat) in sorted(material_objs.items()):
            shader, passes, props = self.shader_payload(mat)
            keywords = keyword_list(mat.m_ShaderKeywords)
            colors = {
                k: [round(v.r, 5), round(v.g, 5), round(v.b, 5), round(v.a, 5)]
                for k, v in (mat.m_SavedProperties.m_Colors or [])
            }
            floats = {k: round(float(v), 5) for k, v in (mat.m_SavedProperties.m_Floats or [])}
            tex_envs = {}
            for prop, env in (mat.m_SavedProperties.m_TexEnvs or []):
                entry = {
                    "offset": [round(env.m_Offset.x, 5), round(env.m_Offset.y, 5)],
                    "scale": [round(env.m_Scale.x, 5), round(env.m_Scale.y, 5)],
                }
                if env.m_Texture and env.m_Texture.path_id:
                    try:
                        tex = env.m_Texture.read()
                        if tex.object_reader.type.name == "Texture2D":
                            rec = self.export_texture(tex, self.material_category(name))
                            if rec:
                                entry["texture"] = rec["name"]
                                entry["file"] = rec["file"]
                        else:
                            entry["runtimeTexture"] = getattr(tex, "m_Name", None)
                    except Exception:
                        entry["runtimeTexture"] = "unresolved"
                tex_envs[prop] = entry
            cat = self.material_category(name)
            payload = {
                "name": name,
                "category": cat,
                "source": {"file": self.gameplay_file, "pathId": obj.path_id},
                "usedBy": sorted(self.material_uses.get(name, [])),
                "shader": shader,
                "keywords": keywords,
                "renderQueue": getattr(mat, "m_CustomRenderQueue", None),
                "blend": self.blend_label(keywords, passes),
                "passes": passes,
                "shaderProperties": props,
                "colors": colors,
                "floats": floats,
                "textures": tex_envs,
                "validKeywords": keyword_list(getattr(mat, "m_ValidKeywords", [])),
                "invalidKeywords": keyword_list(getattr(mat, "m_InvalidKeywords", [])),
            }
            (self.out / "materials" / f"{re.sub(r'[^A-Za-z0-9_.+-]+', '_', name)}.json").write_text(
                json.dumps(payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            materials_manifest[name] = {
                "category": cat,
                "file": f"materials/{re.sub(r'[^A-Za-z0-9_.+-]+', '_', name)}.json",
                "shader": shader,
                "blend": payload["blend"],
                "keywords": keywords,
                "textures": {
                    k: v.get("file") for k, v in tex_envs.items() if v.get("file")
                },
                "usedBy": payload["usedBy"],
            }
            if shader and shader not in self.shader_records:
                self.shader_records[shader] = {
                    "name": shader, "passes": passes, "properties": props,
                }

        # Lane and guide textures are loaded by code rather than referenced by a
        # serialized Material, so include them explicitly.
        extra = []
        for fname in (self.gameplay_file, "resources.assets"):
            for obj in self.by_file.get(fname, []):
                if obj.type.name != "Texture2D":
                    continue
                try:
                    tex = obj.read()
                    n = tex.m_Name
                except Exception:
                    continue
                if n.startswith("nt_line"):
                    cat = "lanes"
                elif n.startswith("mu3_nt_"):
                    cat = "guides"
                else:
                    continue
                rec = self.export_texture(tex, cat)
                if rec:
                    extra.append(rec)
        extra_by_name = {r["name"]: r for r in extra}

        # Meshes
        mesh_manifest = {}
        for name, mesh in sorted(self.mesh_records.items()):
            try:
                payload = mesh_payload(mesh)
            except Exception:
                continue
            safe = re.sub(r"[^A-Za-z0-9_.+-]+", "_", name)
            (self.out / "meshes" / f"{safe}.json").write_text(
                json.dumps(payload, ensure_ascii=False, separators=(",", ":")) + "\n",
                encoding="utf-8")
            mesh_manifest[name] = {
                "file": f"meshes/{safe}.json",
                "vertexCount": payload["vertexCount"],
                "triangleCount": len(payload.get("triangles", [])) // 3,
                "hasColors": "colors" in payload,
                "hasUV": "uvs" in payload,
            }

        # Prefabs
        prefab_manifest = {}
        for name, prefab in sorted(self.prefab_records.items()):
            safe = re.sub(r"[^A-Za-z0-9_.+-]+", "_", name)
            (self.out / "prefabs" / f"{safe}.json").write_text(
                json.dumps(prefab, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
            prefab_manifest[name] = {
                "category": prefab["category"],
                "file": f"prefabs/{safe}.json",
                "materials": prefab["materials"],
                "meshes": prefab["meshes"],
            }

        (self.out / "shaders.json").write_text(
            json.dumps(self.shader_records, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

        # Convenience note index.
        notes = collections.defaultdict(list)
        for name in prefab_manifest:
            if not name.startswith("nt_"):
                continue
            if name.startswith(("nt_barline", "nt_chrbar", "nt_tap_pur_bar")):
                kind = "bar"
            elif "exhold" in name:
                kind = "exhold"
            elif "holdend" in name or name.startswith("nt_end_"):
                kind = "holdend"
            elif "hold" in name:
                kind = "hold"
            elif "flick" in name:
                kind = "flick"
            elif "bell" in name:
                kind = "bell"
            elif "mineneedle" in name:
                kind = "mine-needle"
            elif "minerect" in name:
                kind = "mine-rect"
            elif "mine" in name:
                kind = "mine"
            elif name.startswith("nt_ex_"):
                kind = "extap"
            else:
                kind = "tap"
            notes[kind].append(name)
        note_index = {k: sorted(v) for k, v in notes.items()}

        manifest = {
            "schema": "ongeki-chart-materials/1",
            "source": {
                "root": str(self.root),
                "gameplayFile": self.gameplay_file,
                "unityVersion": next(iter(self.by_file[self.gameplay_file])).assets_file.unity_version,
            },
            "scope": "ONGEKI playfield: field, notes, hit effects, bullets and lasers. "
                     "Per-song Stage scenes, UI/HUD and audio are not included.",
            "counts": {
                "materials": len(materials_manifest),
                "textures": len(self.texture_records),
                "meshes": len(mesh_manifest),
                "prefabs": len(prefab_manifest),
                "shaders": len(self.shader_records),
            },
            "materials": materials_manifest,
            "textures": self.texture_records,
            "extraTextures": extra_by_name,
            "meshes": mesh_manifest,
            "prefabs": prefab_manifest,
            "notes": note_index,
        }
        (self.out / "manifest.json").write_text(
            json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        self.write_contact_sheet()
        self.write_readme(manifest)
        return manifest

    def write_contact_sheet(self):
        records = list(self.texture_records.values())
        if not records:
            return
        cols = 6
        cell_w, cell_h = 220, 190
        rows = math.ceil(len(records) / cols)
        sheet = Image.new("RGB", (cols * cell_w, rows * cell_h), (22, 24, 34))
        draw = ImageDraw.Draw(sheet)
        for i, rec in enumerate(records):
            path = self.out / rec["file"]
            try:
                im = Image.open(path).convert("RGBA")
            except Exception:
                continue
            im.thumbnail((cell_w - 16, cell_h - 36))
            bg = Image.new("RGBA", im.size, (72, 74, 92, 255))
            bg.alpha_composite(im)
            x = (i % cols) * cell_w + (cell_w - im.width) // 2
            y = (i // cols) * cell_h + 8 + (cell_h - 36 - im.height) // 2
            sheet.paste(bg.convert("RGB"), (x, y))
            draw.text(((i % cols) * cell_w + 6, (i // cols) * cell_h + cell_h - 24),
                      rec["name"][:30], fill=(225, 230, 242))
        sheet.save(self.out / "contact-sheet.png")

    def write_readme(self, manifest):
        c = manifest["counts"]
        lines = [
            "# ONGEKI 游戏内谱面材质包",
            "",
            f"来源：`{self.root}`（Unity {manifest['source']['unityVersion']}，"
            f"`{self.gameplay_file}`）。",
            "",
            "从游玩场景的预制体反查并解码：轨道/判定线、全部音符变体、命中特效、"
            "子弹与激光。每个材质保留 shader、关键字、混合模式、渲染队列、颜色、"
            "浮点参数与贴图环境（tiling/offset），贴图解码为保留透明通道的 PNG。",
            "",
            f"- 材质：{c['materials']}",
            f"- 贴图：{c['textures']}（含 {len(manifest['extraTextures'])} 张轨道线与引导贴图）",
            f"- 网格：{c['meshes']}",
            f"- 预制体：{c['prefabs']}",
            f"- 着色器：{c['shaders']}",
            "",
            "## 文件",
            "",
            "- `manifest.json`：总索引，含材质/贴图/网格/预制体/音符分类与相互引用。",
            "- `materials/*.json`：单个材质的完整参数与 shader pass 状态。",
            "- `textures/*.png`：解码后的 RGBA 贴图；`extraTextures` 是代码动态加载的轨道线/引导贴图。",
            "- `meshes/*.json`：顶点、法线、UV、顶点色、索引与子网格。",
            "- `prefabs/*.json`：节点层级、局部变换、渲染器、材质、网格与粒子参数。",
            "- `shaders.json`：用到的 shader 属性与混合/深度状态。",
            "- `contact-sheet.png`：全部贴图缩略图。",
            "",
            "## 注意",
            "",
            "- `nt_tap_base` / `nt_tap_end` 是调色板贴图；音符颜色由网格 UV 的 U 坐标选条带决定。",
            "- `StageRenderTexture`、`EffectCamera_FX_Gate` 等是运行时 RenderTexture，无法从静态资源解码。",
            "- 逐曲背景属于 `Assets/Scenes/Stage/st_XXXX.unity`，不在本包范围内。",
            "- `textures/` 中 `mu3_nt_*` 是引导/教程用的完整音符图；`nt_line*` 是轨道与长条线材质。",
            "- 重新生成：`python scripts/extract_ongeki_materials.py --root <SDDT目录> --out output/ongeki-chart-materials`。",
            "",
        ]
        (self.out / "README.md").write_text("\n".join(lines), encoding="utf-8")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--root", required=True, help="SDDT_... directory or its package/mu3_Data")
    parser.add_argument("--out", required=True, help="output directory")
    parser.add_argument("--include-intro", action="store_true",
                        help="also include battle-start / wave-shift transition materials")
    args = parser.parse_args()
    root = Path(args.root).expanduser()
    if (root / "package" / "mu3_Data").is_dir():
        root = root / "package" / "mu3_Data"
    if not (root / "sharedassets10.assets").is_file() and not list(root.glob("sharedassets*.assets")):
        raise SystemExit(f"not a mu3_Data directory: {root}")
    out = Path(args.out).expanduser()
    out.mkdir(parents=True, exist_ok=True)
    manifest = Exporter(root, out, include_intro=args.include_intro).export_all()
    print(json.dumps(manifest["counts"], ensure_ascii=False))
    print(f"wrote {out}")


if __name__ == "__main__":
    main()
