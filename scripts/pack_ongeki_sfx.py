"""Bake the MU3 1.50 autoplay cues for Android. Requires numpy, vgmstream-cli and ffmpeg."""
from pathlib import Path
import json
import os
import subprocess

import numpy as np

library = Path(os.environ.get("ONGEKI_ROOT", Path.home() / "Downloads"))
bank = next(library.glob("SDDT_1.50*/package/mu3_Data/StreamingAssets/Sound/MU3.acb"))
target = Path(__file__).resolve().parents[1] / "android/app/src/main/assets/ongeki/sfx"
target.mkdir(parents=True, exist_ok=True)
metadata = subprocess.check_output(["vgmstream-cli", "-m", "-I", "-s", "1", "-S", "0", bank])
waves = {item["streamInfo"]["index"]: item for item in map(json.loads, metadata.splitlines())}


def layer(index, volume=1., cents=0, voice=False):
    """1-based memory AWB stream, relative level and pitch from the cue sheet."""
    source = bank.with_suffix(".awb") if voice else bank
    native = 48000 if voice else waves[index]["sampleRate"]
    rate = round(native * 2 ** (cents / 1200))
    wav = subprocess.check_output(["vgmstream-cli", "-i", "-s", str(index), "-p", source])
    pcm = subprocess.check_output([
        "ffmpeg", "-v", "error", "-i", "-", "-af", f"asetrate={rate},aresample=48000",
        "-ac", "2", "-f", "f32le", "-"
    ], input=wav)
    return np.frombuffer(pcm, dtype="<f4").reshape(-1, 2) * volume


def cue(number, gain, *layers, fade=None):
    # Bake fixed layers together. Keep independently looping waves separate.
    out = np.zeros((max(map(len, layers)), 2), dtype=np.float32)
    for track in layers:
        out[:len(track)] += track
    if fade:
        start, end = (ms * 48 for ms in fade)
        out = out[:end]
        out[start:] *= np.linspace(1, 0, len(out) - start)[:, None]
    out *= gain
    pcm = np.rint(out.clip(-1, 1) * 32767).astype("<i2")
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "s16le", "-ar", "48000",
                    "-ac", "2", "-i", "-", "-c:a", "flac", target / f"{number}.flac"],
                   input=pcm.tobytes(), check=True)


# Sequence 87 is the default ONGEKI critical tap. The third layer is also
# used by the optional CHUNITHM tap preset, but is not the full cue.
cue(1, .31, layer(99), layer(178, .75), layer(195, .61))
cue(2, .36, layer(96), fade=(400, 2400))  # EX, also referenced by CR side/flick
cue(3, .45, layer(125, .45, 200), layer(88, .34), layer(100), fade=(296, 1600))
cue(4, .34, layer(27, .88, 600), layer(28, .61, 200), fade=(100, 1300))
cue(5, .56, layer(90, .085, 100), layer(36, 1., 100), fade=(400, 1600))
cue(6, .42, layer(98))                    # hold release
cue(7, .30, layer(176))                   # answer sound
cue(8, .32, layer(34, 1., 30))            # count in
cue(9, .09, layer(88), fade=(125, 800))   # passing shell
cue(10, .30, layer(180, .64, -300), layer(31, .66, 500), layer(32, .66))
# Both hold categories use cue 41; the sustained waves have different loop points.
cue(11, .14, layer(181))
cue(12, .16, layer(29))
cue(13, .24, layer(28))
cue(14, .15, layer(101))
# Beam notice and firing each combine a one-shot attack and an independent loop.
cue(15, .08, layer(35, 1., 300))
cue(16, .29, layer(79))
cue(17, .29, layer(28))
cue(18, .29, layer(29, 1., 300))
# Voice_Character 001004 (center), vo_battle_damage_01 through _03.
for i in range(3):
    cue(19 + i, .4, layer(1579 + i, voice=True))
# PlayerView.damage also plays the generic impact, including on beam hits.
cue(22, .27, layer(180))
