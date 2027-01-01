"""Build the web material set and the independent Android play pack."""
import json
import os
import UnityPy
import re
import runpy
import shutil
from pathlib import Path

root = Path(__file__).resolve().parents[1]
web = root / "web/ongeki"
out = root / "output/ongeki-preview"
(out/"texture").mkdir(parents=True,exist_ok=True)
server = runpy.run_path(str(web/"server.py"))
pack = server["material_pack"]()
data = json.loads(pack)
assert data.get("prefabs"), "Export the preview materials first"
names = {p["material"] for parts in data["prefabs"].values() for p in parts}
names.update(re.findall(r'"([\w]+)"', (web/"materials.js").read_text().split("const names=new Set([")[1].split("])")[0]))
for color in ["red","grn","blu","vio","pur"]:
    names.update(["nt_line_"+color,"nt_linehold_"+color,"nt_linehold_"+color+"_add"])
# Export the concert stage from the same local game library as the note meshes.
library = Path(os.environ.get("ONGEKI_ROOT", Path.home() / "Downloads"))
bundle = next(library.glob("SDDT*/package/mu3_Data/StreamingAssets/assets/fx_chapter_bg_0000002"))
scene = next(tex for obj in UnityPy.load(str(bundle)).objects if obj.type.name == "Texture2D"
             and (tex := obj.read()).m_Name == "FX_UI_BG_SLC_0000002")
scene.image.save(root/"output/ongeki-chart-materials/textures/concert.png")
names.add("concert")
for name in names:
    filename = data["textures"].get(name,name)+".png"
    source = root/"output/ongeki-chart-materials/textures"/filename
    if source.is_file():
        shutil.copyfile(source,out/"texture"/filename)
(out/"materials.json").write_bytes(pack)

if __name__ == "__main__":
    runpy.run_path(str(root/"scripts/pack_ongeki_android.py"), run_name="__main__")
