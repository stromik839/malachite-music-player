#!/usr/bin/env python3
"""
Banner for Malachite in the player's own look: a dark window, the icon and the name on the left,
on the right the song screen – synced lyrics with the note filling up in a break, the seek bar
with the best moment and the play buttons.

Texts and the version are in TEXTS below. Run:  python3 brand/make_banner.py
→ brand/banner-telegram.svg (+ .png when rsvg-convert is there). Every label is plain text in the
SVG, so it can be edited in Figma or Inkscape. The lyrics on the screen are made up.
"""
import base64
import os
import shutil
import subprocess

# ---------------- TEXTS ----------------
TITLE = "Malachite"
LINES = ["Офлайн-плеер, который сам", "наводит порядок в музыке."]
PILLS = ["v0.2", "Android 8+", "Без рекламы"]
SONG, ARTIST, ALBUM = "Северный ветер", "Тихий берег", "Огни над водой"
LYRICS = [  # (text, state): past, now, note, next
    ("Мы шли по краю ночи", "past"),
    ("И город спал без нас", "past"),
    ("", "note"),
    ("Скажи, что это лето", "now"),
    ("Не кончится сейчас", "next"),
]
NOTE_FILL = 0.62

# ---------------- COLOURS (dark theme, malachite accent) ----------------
BG, BG2 = "#0C0F0E", "#121816"
CARD = "#1A1F1D"
T1, T2, T3 = "#F1F4F2", "#A3ABA7", "#6E7773"
LINE = "rgba(241,244,242,0.12)"
ACCENT = "#2E8B57"
ACCENT_SOFT = "#5FBF8A"
FONT = "Comfortaa, Google Sans, Roboto, Noto Sans, sans-serif"

W, H = 1920, 1080
HERE = os.path.dirname(os.path.abspath(__file__))
ICON = os.path.join(HERE, "..", "fastlane", "metadata", "android", "ru-RU", "images", "icon.png")


def esc(s):
    return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def text(x, y, s, size, fill=T1, weight=400, anchor="start", extra=""):
    return (f'<text x="{x}" y="{y}" font-family="{FONT}" font-size="{size}" font-weight="{weight}" '
            f'fill="{fill}" text-anchor="{anchor}" {extra}>{esc(s)}</text>')


NOTE = ("M11 4.4C11 3.35 11.9 2.65 12.9 2.95C15.9 3.85 18.6 5.65 19.35 8.55C19.6 9.5 18.95 10.45 17.95 10.5"
        "C17.25 10.55 16.65 10.1 16.4 9.45C15.85 8.05 14.75 7.25 13.5 6.85V16.8C13.5 19.25 11.45 21 8.85 21"
        "C6.35 21 4.5 19.4 4.5 17.25C4.5 15.1 6.35 13.5 8.85 13.5C9.65 13.5 10.4 13.68 11 14V4.4Z")


def note(cx, cy, size, fill):
    k = size / 24
    x, y = cx - size / 2, cy - size / 2
    top, bottom = 2.65, 21.0
    level = bottom - (bottom - top) * fill
    # water with a wavy surface, clipped to the note
    wave = f"M0 {level}"
    for i in range(0, 25):
        import math
        wave += f" L{i} {level + 0.9 * math.sin(i / 24 * 6.6 + 0.8)}"
    wave += " L24 24 L0 24 Z"
    return (f'<g transform="translate({x} {y}) scale({k})">'
            f'<clipPath id="noteclip"><path d="{NOTE}"/></clipPath>'
            f'<path d="{NOTE}" fill="{T1}" fill-opacity="0.28"/>'
            f'<path d="{wave}" fill="{ACCENT_SOFT}" clip-path="url(#noteclip)"/></g>')


def phone(x, y, w, h):
    out = [f'<g id="phone" transform="translate({x} {y})">',
           f'<rect width="{w}" height="{h}" rx="64" fill="#050606" stroke="{LINE}" stroke-width="3"/>',
           f'<rect x="14" y="14" width="{w - 28}" height="{h - 28}" rx="52" fill="url(#screen)"/>']
    cx = w / 2
    out.append(text(cx, 92, "Сейчас играет", 22, T3, anchor="middle"))
    out.append(text(cx, 126, ALBUM, 26, T2, anchor="middle"))
    ly = 230
    for s, state in LYRICS:
        if state == "note":
            out.append(note(cx, ly - 6, 76, NOTE_FILL))
            ly += 92
            continue
        size, fill, op = (40, T1, 1) if state == "now" else (34, T1, 0.32 if state == "past" else 0.5)
        if state == "now":
            # the sung part of the line in the accent
            out.append(f'<text x="{cx}" y="{ly}" font-family="{FONT}" font-size="{size}" font-weight="700" text-anchor="middle" xml:space="preserve">'
                       f'<tspan fill="{ACCENT_SOFT}">{esc(s[:11])}</tspan><tspan fill="{T1}">{esc(s[11:])}</tspan></text>')
        else:
            out.append(text(cx, ly, s, size, fill, 600, "middle", f'fill-opacity="{op}"'))
        ly += 66
    by = h - 330
    out.append(text(48, by, SONG, 38, T1, 700))
    out.append(text(48, by + 44, ARTIST, 28, ACCENT_SOFT))
    sy = by + 100
    out.append(f'<rect x="48" y="{sy}" width="{w - 96}" height="16" rx="8" fill="{T1}" fill-opacity="0.12"/>')
    out.append(f'<rect x="48" y="{sy}" width="{(w - 96) * 0.38}" height="16" rx="8" fill="{ACCENT}"/>')
    out.append(f'<rect x="{48 + (w - 96) * 0.62}" y="{sy - 10}" width="5" height="36" rx="2" fill="{T1}" fill-opacity="0.8"/>')
    out.append(text(48, sy + 52, "1:24", 22, T3))
    out.append(text(w - 48, sy + 52, "3:41", 22, T3, anchor="end"))
    cy = sy + 130
    out.append(f'<circle cx="{cx}" cy="{cy}" r="56" fill="{ACCENT}"/>')
    out.append(f'<rect x="{cx - 17}" y="{cy - 22}" width="11" height="44" rx="3" fill="{BG}"/>'
               f'<rect x="{cx + 6}" y="{cy - 22}" width="11" height="44" rx="3" fill="{BG}"/>')
    for dx, flip in ((-160, -1), (160, 1)):
        px = cx + dx
        out.append(f'<path d="M{px - 18 * flip} {cy - 20} L{px + 12 * flip} {cy} L{px - 18 * flip} {cy + 20} Z" fill="{T1}"/>'
                   f'<rect x="{px + 12 * flip - (5 if flip > 0 else 0)}" y="{cy - 20}" width="5" height="40" rx="2" fill="{T1}"/>')
    out.append('</g>')
    return "".join(out)


def build():
    icon = ""
    if os.path.isfile(ICON):
        b64 = base64.b64encode(open(ICON, "rb").read()).decode()
        icon = f'<image x="150" y="250" width="150" height="150" href="data:image/png;base64,{b64}" clip-path="url(#iconclip)"/>'
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">',
             '<defs>',
             f'<radialGradient id="bg" cx="0.78" cy="0.35" r="0.9"><stop offset="0" stop-color="#14241C"/><stop offset="1" stop-color="{BG}"/></radialGradient>',
             f'<linearGradient id="screen" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#16231D"/><stop offset="0.6" stop-color="{BG2}"/><stop offset="1" stop-color="{BG}"/></linearGradient>',
             '<clipPath id="iconclip"><rect x="150" y="250" width="150" height="150" rx="36"/></clipPath>',
             '</defs>',
             f'<rect width="{W}" height="{H}" fill="url(#bg)"/>',
             icon,
             text(150, 560, TITLE, 132, T1, 700),
             text(154, 650, LINES[0], 46, T2),
             text(154, 712, LINES[1], 46, T2)]
    px = 154
    for p in PILLS:
        w = 34 + len(p) * 21
        parts.append(f'<rect x="{px}" y="780" width="{w}" height="62" rx="31" fill="{CARD}" stroke="{LINE}" stroke-width="2"/>')
        parts.append(text(px + w / 2, 821, p, 28, T1, 600, "middle"))
        px += w + 18
    parts.append(phone(1180, 70, 560, 940))
    parts.append('</svg>')
    return "\n".join(parts)


if __name__ == "__main__":
    svg = os.path.join(HERE, "banner-telegram.svg")
    open(svg, "w").write(build())
    if shutil.which("rsvg-convert"):
        subprocess.run(["rsvg-convert", svg, "-o", svg[:-4] + ".png"], check=True)
    print(svg)
