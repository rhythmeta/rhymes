"""Build preview resources from the local chart inventory and sound banks.
Audio conversion requires vgmstream-cli, oggenc.
"""
import csv
import json
import os
import subprocess
import sys
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

base = Path(os.environ.get("ONGEKI_ROOT", Path.home() / "Downloads"))
target = Path(__file__).resolve().parents[1] / "output/ongeki-preview"
inventory = Path(sys.argv[1]) if len(sys.argv)>1 else base/"ongeki-notes-20270101-merged/charts.csv"
banks = {}
for pattern in ["SDDT*/package/mu3_Data/StreamingAssets/GameData/A*", "OneDrive_*/SDDT*/package/mu3_Data/StreamingAssets/GameData/A*", "OneDrive_*/option*/A*"]:
    for root in sorted(base.glob(pattern)):
        for path in root.glob("musicsource/musicsource*/music*.awb"):
            if path.stat().st_size:
                banks[path.stem] = path

def encode(key):
    path = target / "audio" / (key[5:] + ".ogg")
    if path.exists():
        return
    try:
        wave = subprocess.check_output(["vgmstream-cli","-i","-p",str(banks[key])],timeout=40)
        tmp = path.with_suffix(".part")
        subprocess.run(["oggenc","-Q","-q","2","-o",str(tmp),"-"],input=wave,check=True,timeout=60)
        tmp.replace(path)
    except Exception as error:
        print("Failed audio", key,error,flush=True)

for folder in ["audio","charts"]:
    (target/folder).mkdir(exist_ok=True,parents=True)
catalog = {}
queue = {}
with inventory.open(encoding="utf-8-sig") as stream:
    for row in csv.DictReader(stream):
        song = row["songId"]
        source = base/row["source"]
        music = ET.parse(source.with_name("Music.xml"))
        key = "music%04d" % int(music.findtext("MusicSourceName/id",row["musicId"]))
        if key in banks:
            queue[key] = None
        data = catalog.setdefault(song,dict(audio=key[5:] if key in banks else "",sheets={}))
        data["sheets"][row["difficulty"]] = source.read_text(encoding="utf-8-sig")
for song, data in catalog.items():
    (target/"charts"/(song+".json")).write_text(json.dumps(data,ensure_ascii=False))
print("Songs",len(catalog),"audio",len(queue),flush=True)
with ThreadPoolExecutor(7) as pool:
    for i,_ in enumerate(pool.map(encode,sorted(queue,key=lambda k:k[5:] not in {"0590","0591","0764","0771","8060","8090"}))):
        if i%50==0:
            print(i,flush=True)
