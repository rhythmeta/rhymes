"""Collect JP CHUNITHM version snapshots. Run with python3 scripts/chuni_history.py."""
import json
import re
import subprocess
import unicodedata
from collections import Counter, defaultdict
from pathlib import Path

OUT = Path(__file__).resolve().parents[1] / "output/chuni-history"
REPO = OUT / "otoge-db"
URL = "https://dp4p6x0xfi5o9.cloudfront.net/chunithm/data.json"
REV = "2cb3e8435b3309301cc46dd5c44db146e3d11dc0"
SOURCES = {
    # Last catalog commit before each JP release (midnight JST), then current snapshot.
    version: f"{ref}:chunithm/data/music-ex.json" for version, ref in [
        ("LUMINOUS", "090d1b655642fe2b7fc0de77e1addd8da5adbbac"),
        ("LUMINOUS PLUS", "4d0b18b24f518b91605c8691b81195d6d8e1e928"),
        ("VERSE", "332fa4eb3d4037fbc40634cb1b0d834cd2baf1ac"),
        ("X-VERSE", "f21b26273152709da16a1d2de069d0a16edad497"),
        ("X-VERSE-X", "083027af84f345963c9cd22322a438c3ac88c0ba"),
        ("Mate", "257be6bc631b09e2d89cd51a1445af95ccd756d8"),
        ("Mate Plus", REV),
    ]
}
DIFFS = ["basic", "advanced", "expert", "master", "ultima"]


def key(title):
    return "".join(unicodedata.normalize("NFKC", title).casefold().split())


def save(name, data):
    (OUT / name).write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf8")


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    if not REPO.exists():
        subprocess.run(["git", "clone", "--filter=blob:none", "--no-checkout", "--single-branch",
                        "https://github.com/zvuc/otoge-db.git", str(REPO)], check=True)
    catalog = OUT / "catalog.json"
    if not catalog.exists():
        data = subprocess.check_output(["curl", "-fsSL", URL])
        json.loads(data)
        catalog.write_bytes(data)
    db = json.loads(catalog.read_bytes())
    songs = defaultdict(list)
    eligible = {}
    rejected = []
    for song in db["songs"]:
        if song["category"] == "WORLD'S END":
            continue
        songs[key(song["title"])].append(song)
        for sheet in song["sheets"]:
            if sheet["difficulty"] in DIFFS:
                eligible[song["songId"], sheet["difficulty"]] = sheet["noteCounts"]["total"]

    records = defaultdict(dict)
    unmatched = {}
    counts = {}
    for version, source in SOURCES.items():
        rows = json.loads(subprocess.check_output(["git", "show", source], cwd=REPO))
        rows = [r for r in rows if not r.get("we_kanji") and not r.get("we_star")]
        titles = Counter(key(r["title"]) for r in rows)
        matched = total = used = 0
        for row in rows:
            title = key(row["title"])
            candidates = songs[title]
            if len(candidates) > 1 or titles[title] > 1:
                candidates = [s for s in candidates if key(s["artist"]) == key(row["artist"])]
            if len(candidates) != 1:
                unmatched[row["id"]] = row["title"]
                continue
            matched += 1
            sid = candidates[0]["songId"]
            for diff in DIFFS:
                value = str(row.get(f"lev_{diff[:3]}_i", ""))
                if not re.fullmatch(r"\d{1,2}\.\d", value) or float(value) <= 0:
                    continue
                total += 1
                if (sid, diff) not in eligible:
                    continue
                notes = str(row.get(f"lev_{diff[:3]}_notes", ""))
                expected = eligible[sid, diff]
                level = row.get(f"lev_{diff[:3]}", "").rstrip("+")
                if (level != value.split(".")[0] or
                        (expected and notes.isdigit() and int(notes) != expected)):
                    rejected.append(dict(songId=sid, difficulty=diff, version=version,
                                         notes=notes, expected=expected, level=level, value=value))
                    continue
                history = records[sid, diff]
                if version in history:
                    raise ValueError((sid, diff, version))
                history[version] = float(value)
                used += 1
        counts[version] = dict(rows=len(rows), matched=matched, numericOnMatched=total, saved=used)

    changes = []
    for (sid, diff), history in sorted(records.items()):
        points = list(history.items())
        for (before, old), (after, new) in zip(points, points[1:]):
            if old != new:
                changes.append(dict(songId=sid, difficulty=diff, before=before, after=after,
                                    old=old, new=new, adjacent=list(SOURCES).index(after)
                                    == list(SOURCES).index(before) + 1))

    def stats(charts):
        return dict(songs=len({s for s, _ in charts}), charts=len(charts),
                    byDifficulty=dict(sorted(Counter(d for _, d in charts).items())))

    summary = dict(catalogDate=db["updateTime"], eligible=stats(eligible), versions=counts,
                   observations=sum(map(len, records.values())), anyData=stats(records),
                   multiple=stats([k for k,v in records.items() if len(v) >= 2]),
                   changed=stats([k for k,v in records.items() if len(set(v.values())) >= 2]),
                   transitions=len(changes), acrossGaps=sum(not c["adjacent"] for c in changes))
    save("history.json", [dict(songId=s, difficulty=d, multiverInternalLevelValue=v)
                          for (s,d),v in sorted(records.items())])
    save("changes.json", changes)
    save("rejected.json", rejected)
    save("unmatched.json", unmatched)
    save("summary.json", dict(summary, sources=SOURCES, catalog=URL))
    print(json.dumps(summary, ensure_ascii=False))


if __name__ == "__main__":
    main()
