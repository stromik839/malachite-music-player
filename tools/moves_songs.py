#!/usr/bin/env python3
"""
A main folder with made-up songs for the test stand (src/stand): covers of different colours, words timed one
by one and by lines, a song without words, best moments, hearts. Usage: moves_songs.py FOLDER (ffmpeg is needed)
"""
import json
import os
import subprocess
import sys

ROOT = sys.argv[1]
os.makedirs(f"{ROOT}/.malachite/lyrics", exist_ok=True)
open(f"{ROOT}/.malachite/MALACHITE_LIBRARY", "w").write("Malachite main music folder. Do not delete.\n")

WORDS = "One line goes quietly after another, and every word of it is sung slowly. Then comes the next one!".split()


def lines(first, step, count, by_words=False, size=7):
    out = []
    for n in range(count):
        start = first + n * step
        words = [WORDS[(n * 3 + k) % len(WORDS)] for k in range(size if n % 3 else size - 3)]
        line = {"startMs": start, "text": " ".join(words)}
        if by_words:
            one = int(step * 0.8 / len(words))
            line["words"] = [{"startMs": start + k * one, "endMs": start + (k + 1) * one - 40, "text": w} for k, w in enumerate(words)]
            line["endMs"] = start + len(words) * one - 40
        out.append(line)
    return out


# artist, album, title, seconds, cover (an ffmpeg picture), lines, best moment (ms), heart
SONGS = [
    ("Red Band", "Red Album", "First Song", 100, "gradients=s=640x640:c0=red:c1=orange:x0=0:y0=0:x1=640:y1=640", lines(1000, 3600, 26, by_words=True), 62_000, True),
    ("Green Band", "Green Album", "Second Song With a Name Much Too Long for One Line", 140, "gradients=s=640x640:c0=lime:c1=navy:x0=0:y0=640:x1=640:y1=0", lines(1500, 4200, 32), 35_000, False),
    ("Blue Band", "Blue Album", "Third Song Without Words", 180, "gradients=s=640x640:c0=blue:c1=cyan:x0=0:y0=0:x1=640:y1=320", None, None, False),
    ("Grey Band", "Grey Album", "Fourth Song", 90, "color=s=640x640:c=gray,drawgrid=w=80:h=80:t=6:c=white", lines(8000, 3000, 26), 45_000, True),
    ("Plain Band", "Plain Album", "Fifth Song Without a Cover", 200, None, lines(500, 5000, 38), None, False),
]

tracks = {}
for artist, album, title, seconds, cover, text, best, heart in SONGS:
    folder = f"{artist}/{album}"
    os.makedirs(f"{ROOT}/{folder}", exist_ok=True)
    path = f"{folder}/{title}.mp3"
    # a beat over a tone that comes and goes: something for the visualizer
    sound = f"aevalsrc='0.3*sin(2*PI*110*t)*exp(-6*mod(t,0.5))+0.15*sin(2*PI*440*t)*(0.5+0.5*sin(2*PI*0.3*t))+0.08*sin(2*PI*1760*t)*exp(-9*mod(t+0.25,0.5))':d={seconds}"
    cmd = ["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", sound]
    if cover:
        picture = f"{ROOT}/.malachite/cover.jpg"
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", cover, "-frames:v", "1", picture], check=True)
        cmd += ["-i", picture, "-map", "0:a", "-map", "1:v", "-c:v", "copy", "-id3v2_version", "3", "-metadata:s:v", "comment=Cover (front)"]
    cmd += ["-metadata", f"artist={artist}", "-metadata", f"album={album}", "-metadata", f"title={title}", "-b:a", "64k", f"{ROOT}/{path}"]
    subprocess.run(cmd, check=True)
    user = {"favorite": heart, "addedAt": 1_790_000_000_000}
    if best:
        user["bestMomentMs"] = best
    if text:
        ident = title.replace(" ", "_")
        user["lyricsId"] = ident
        json.dump({"trackPath": path, "title": title, "artist": artist, "source": "made up", "savedAt": 1_790_000_000_000, "lyrics": {"lines": text, "synced": True}},
                  open(f"{ROOT}/.malachite/lyrics/{ident}.json", "w"))
    tracks[path] = user
json.dump({"createdAt": 1_790_000_000_000, "device": "", "tracks": tracks, "importedSources": {}, "ignoredSources": []}, open(f"{ROOT}/.malachite/library.json", "w"))
print(f"{len(tracks)} songs in {ROOT}")
