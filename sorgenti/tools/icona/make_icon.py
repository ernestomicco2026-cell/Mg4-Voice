#!/usr/bin/env python3
"""1.0.0-beta.17: icona di MG4 Voice sul modello comune delle app MG4 (MG4 Energia 0.2.0, res/drawable/ic_energia.xml):
vettore 96x96 dp, riquadro scuro #15171B con angoli di raggio 20, simbolo grande al centro, riga colorata sotto
(x 20-76, y 86-90). Voice tiene il suo verde (#3DDC97) per il microfono e per la riga.

Scrive app/res/drawable/ic_assistant.xml (l'icona dell'app, vettore: vale per tutte le densita') e, con rsvg-convert,
le anteprime PNG: icone/voice.png 192x192 per lo Store e quelle per il resoconto.
Uso:  python3 tools/icona/make_icon.py [cartella_png]
"""
import os, subprocess, sys

BG, GREEN = "#15171B", "#3DDC97"
FRAME = "M20,0h56a20,20 0 0 1 20,20v56a20,20 0 0 1 -20,20h-56a20,20 0 0 1 -20,-20v-56a20,20 0 0 1 20,-20z"  # come Energia
BAR = "M20,86h56v4h-56z"                                                                                     # come Energia
CAPSULE = "M48,12a11,11 0 0 1 11,11v20a11,11 0 0 1 -22,0v-20a11,11 0 0 1 11,-11z"
ARC = "M27,42a21,21 0 0 0 42,0"          # tratto di 6
STEM = "M45,63h6v12h-6z"
BASE = "M36,74h24a3,3 0 0 1 0,6h-24a3,3 0 0 1 0,-6z"

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, "..", ".."))


def vector():
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- 1.0.0-beta.17: icona sul modello comune delle app MG4 (come MG4 Energia), microfono e riga nel verde di Voice.
     Generata da tools/icona/make_icon.py: non modificare a mano. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="96dp" android:height="96dp"
    android:viewportWidth="96" android:viewportHeight="96">
    <path android:fillColor="{BG}" android:pathData="{FRAME}"/>
    <path android:fillColor="{GREEN}" android:pathData="{CAPSULE}"/>
    <path android:strokeColor="{GREEN}" android:strokeWidth="6" android:strokeLineCap="round" android:pathData="{ARC}"/>
    <path android:fillColor="{GREEN}" android:pathData="{STEM}"/>
    <path android:fillColor="{GREEN}" android:pathData="{BASE}"/>
    <path android:fillColor="{GREEN}" android:pathData="{BAR}"/>
</vector>
'''


def svg():
    return f'''<svg xmlns="http://www.w3.org/2000/svg" width="96" height="96" viewBox="0 0 96 96">
<path fill="{BG}" d="{FRAME}"/><path fill="{GREEN}" d="{CAPSULE}"/>
<path fill="none" stroke="{GREEN}" stroke-width="6" stroke-linecap="round" d="{ARC}"/>
<path fill="{GREEN}" d="{STEM}"/><path fill="{GREEN}" d="{BASE}"/><path fill="{GREEN}" d="{BAR}"/></svg>
'''


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "icone")
    with open(os.path.join(ROOT, "app", "res", "drawable", "ic_assistant.xml"), "w") as f:
        f.write(vector())
    os.makedirs(out, exist_ok=True)
    s = os.path.join(out, "voice.svg")
    with open(s, "w") as f:
        f.write(svg())
    # densita' di Android: mdpi 48, hdpi 72, xhdpi 96, xxhdpi 144, xxxhdpi 192 (il vettore le copre tutte)
    for px, name in ((192, "voice.png"), (48, "voice-mdpi.png"), (72, "voice-hdpi.png"), (96, "voice-xhdpi.png"),
                     (144, "voice-xxhdpi.png")):
        subprocess.check_call(["rsvg-convert", "-w", str(px), "-h", str(px), "-o", os.path.join(out, name), s])
    print("icona scritta:", out)


if __name__ == "__main__":
    main()
