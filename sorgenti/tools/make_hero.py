#!/usr/bin/env python3
"""Immagine di testa del README: immagini/hero.png (1920x720), con la stessa impaginazione della copertina di
MG4 Launcher SWI132 (tools/make_hero.py di quel repository): testo a sinistra, due schermi in cornice a destra.

Uso:  python3 tools/make_hero.py SCHERMATA_HOME [SCHERMATA_ASCOLTO] [uscita]
      python3 tools/make_hero.py --sopra HOME_LAUNCHER SCHERMATA_VOICE [uscita]     (1.0.0-beta.15)

Con --sopra la copertina mostra la sfera di Voice sopra la home dell'auto (home di MG4 Launcher SWI68, tema notte):
bagliore sul bordo, sfera in alto a sinistra, frase riconosciuta e "Prova a dire:" con due esempi, come l'overlay
vero (OverlayController). La sfera e' presa dalla schermata vera di Voice.

SCHERMATA_HOME è la schermata vera dell'app (1280x480 o 1920x720). Se manca SCHERMATA_ASCOLTO, lo schermo dietro
è una ricostruzione dell'ascolto: la sfera presa dalla schermata vera, su fondo scuro, con la scritta "In ascolto...".
Colori di MG4 Voice (non la palette MG4 del launcher: Voice ha la sua grafica). Nessun logo MG/SAIC.
Serve Pillow (pip install pillow).
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1920, 720
# colori di MG4 Voice (presi dalla schermata dell'app)
BG = (7, 10, 25)
PANEL = (17, 20, 40)
TRACK = (44, 48, 78)
TEXT = (242, 243, 245)
SUB = (160, 166, 190)
MAGENTA = (255, 92, 205)
CYAN = (64, 196, 255)

FONT_DIRS = ["/usr/share/fonts", "/usr/local/share/fonts", os.path.expanduser("~/.fonts"), "/System/Library/Fonts",
             "/Library/Fonts"]


def font(names, size):
    """Primo carattere trovato tra quelli indicati (Roboto, poi Inter, poi DejaVu)."""
    for n in names:
        for d in FONT_DIRS:
            for root, _, files in os.walk(d):
                if n in files:
                    return ImageFont.truetype(os.path.join(root, n), size)
    return ImageFont.load_default()


def medium(size):
    return font(["Roboto-Medium.ttf", "Inter-Medium.otf", "DejaVuSans-Bold.ttf"], size)


def regular(size):
    return font(["Roboto-Regular.ttf", "Inter-Regular.otf", "DejaVuSans.ttf"], size)


def italic(size):
    return font(["Roboto-Italic.ttf", "Inter-Italic.otf", "DejaVuSans-Oblique.ttf"], size)


def framed(img, width):
    """Schermata dentro la cornice dello schermo: bordo scuro arrotondato."""
    img = img.convert("RGB")
    h = round(width * img.height / img.width)
    img = img.resize((width, h), Image.LANCZOS)
    pad = 14
    fw, fh = width + 2 * pad, h + 2 * pad
    frame = Image.new("RGBA", (fw, fh), (0, 0, 0, 0))
    d = ImageDraw.Draw(frame)
    d.rounded_rectangle((0, 0, fw - 1, fh - 1), radius=30, fill=PANEL + (255,), outline=TRACK + (255,), width=2)
    mask = Image.new("L", (width, h), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, width - 1, h - 1), radius=18, fill=255)
    frame.paste(img, (pad, pad), mask)
    return frame


def shadow(size, blur=28, alpha=150):
    s = Image.new("RGBA", (size[0] + 4 * blur, size[1] + 4 * blur), (0, 0, 0, 0))
    ImageDraw.Draw(s).rounded_rectangle((2 * blur, 2 * blur, 2 * blur + size[0], 2 * blur + size[1]), radius=30,
                                        fill=(0, 0, 0, alpha))
    return s.filter(ImageFilter.GaussianBlur(blur)), 2 * blur


def listening(home):
    """Ricostruzione dello schermo di ascolto: sfera della schermata vera, al centro, con "In ascolto..."."""
    home = home.convert("RGB").resize((1280, 480), Image.LANCZOS)
    w, h = home.size
    scr = Image.new("RGB", (w, h), BG)
    # alone colorato ai bordi, come il bagliore dell'app quando ascolta
    glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    g = ImageDraw.Draw(glow)
    g.rectangle((0, 0, w, 10), fill=MAGENTA + (200,))
    g.rectangle((0, h - 10, w, h), fill=CYAN + (200,))
    scr = scr.convert("RGBA")
    scr.alpha_composite(glow.filter(ImageFilter.GaussianBlur(18)))
    # sfera presa dalla schermata vera (sopra la scritta "MG4 Voice", che inizia a y=265)
    sphere = home.crop((140, 100, 310, 270))
    m = Image.new("L", sphere.size, 0)
    ImageDraw.Draw(m).ellipse((8, 8, sphere.size[0] - 9, sphere.size[1] - 9), fill=255)
    m = m.filter(ImageFilter.GaussianBlur(10))
    sphere = sphere.resize((210, 210), Image.LANCZOS)
    m = m.resize((210, 210), Image.LANCZOS)
    # nella copertina lo schermo dietro si vede solo in alto: sfera e scritte stanno nei primi 350 px
    scr.paste(sphere, ((w - 210) // 2, 14), m)
    d = ImageDraw.Draw(scr)
    t = "In ascolto..."
    f = regular(44)
    tw = d.textlength(t, font=f)
    d.text(((w - tw) / 2, 228), t, font=f, fill=TEXT)
    t2 = "«metti ventuno gradi»"   # esempio di comando
    f2 = italic(30)
    tw2 = d.textlength(t2, font=f2)
    d.text(((w - tw2) / 2, 282), t2, font=f2, fill=SUB)
    return scr.convert("RGB")


def sphere_from(shot):
    """Sfera ritagliata dalla schermata vera di Voice (1280x480), con i bordi sfumati."""
    shot = shot.convert("RGB").resize((1280, 480), Image.LANCZOS)
    sp = shot.crop((140, 100, 310, 270))
    m = Image.new("L", sp.size, 0)
    ImageDraw.Draw(m).ellipse((6, 6, sp.size[0] - 7, sp.size[1] - 7), fill=255)
    return sp, m.filter(ImageFilter.GaussianBlur(10))


def glass_text(scr, xy, text, f, fill=(17, 20, 40, 150), color=TEXT, pad=(22, 10), radius=26):
    d = ImageDraw.Draw(scr)
    tw = d.textlength(text, font=f)
    a, b = f.getbbox("Ag")[1], f.getbbox("Ag")[3]
    box = (xy[0], xy[1], xy[0] + tw + 2 * pad[0], xy[1] + (b - a) + 2 * pad[1])
    layer = Image.new("RGBA", scr.size, (0, 0, 0, 0))
    ImageDraw.Draw(layer).rounded_rectangle(box, radius=radius, fill=fill, outline=(255, 255, 255, 40), width=2)
    scr.alpha_composite(layer)
    ImageDraw.Draw(scr).text((xy[0] + pad[0], xy[1] + pad[1] - a), text, font=f, fill=color)
    return box


def voice_over_home(home, shot):
    """Home dell'auto (1920x720) con l'overlay di Voice in ascolto."""
    scr = home.convert("RGBA").resize((1920, 720), Image.LANCZOS)
    w, h = scr.size
    # velo scuro a sinistra, come l'overlay (la home resta leggibile a destra)
    veil = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    vd = ImageDraw.Draw(veil)
    for x in range(w):
        a = int(235 * min(1.0, max(0.0, (0.8 - x / w) / 0.18)))
        vd.line((x, 0, x, h), fill=(5, 7, 15, a))
    scr.alpha_composite(veil)
    # bagliore sul bordo: magenta in alto, ciano in basso
    glow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    g = ImageDraw.Draw(glow)
    g.rectangle((0, 0, w, 14), fill=MAGENTA + (230,))
    g.rectangle((0, h - 14, w, h), fill=CYAN + (230,))
    g.rectangle((0, 0, 12, h), fill=(200, 110, 230, 170))
    g.rectangle((w - 12, 0, w, h), fill=(120, 150, 255, 170))
    scr.alpha_composite(glow.filter(ImageFilter.GaussianBlur(26)))
    # sfera in alto a sinistra
    sp, m = sphere_from(shot)
    size = 230
    halo = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(halo).ellipse((20, 0, 20 + size + 80, size + 80), fill=(150, 60, 200, 120))
    scr.alpha_composite(halo.filter(ImageFilter.GaussianBlur(40)))
    scr.paste(sp.resize((size, size), Image.LANCZOS), (60, 40), m.resize((size, size), Image.LANCZOS))
    # frase riconosciuta e suggerimenti
    d = ImageDraw.Draw(scr)
    sh = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(sh).text((320, 98), "metti ventuno gradi", font=medium(64), fill=(0, 0, 0, 200))
    scr.alpha_composite(sh.filter(ImageFilter.GaussianBlur(6)))
    d.text((320, 96), "metti ventuno gradi", font=medium(64), fill=TEXT)
    glass_text(scr, (322, 196), "Fatto: 21 gradi.", regular(32))
    x, y = 70, 560
    b = glass_text(scr, (x, y), "Prova a dire:", regular(34), fill=(17, 20, 40, 120), color=(225, 228, 240))
    x = b[2] + 14
    for t in ("apri il finestrino", "metti la radio"):
        b = glass_text(scr, (x, y), t, regular(34), fill=(40, 60, 90, 150), color=(230, 250, 255))
        x = b[2] + 14
    return scr.convert("RGB")


def main_sopra(argv):
    home = Image.open(argv[0])
    shot = Image.open(argv[1])
    out = argv[2] if len(argv) > 2 else os.path.join(os.path.dirname(__file__), "..", "immagini", "hero.png")
    hero = Image.new("RGBA", (W, H), BG + (255,))
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse((780, 40, 1400, 700), fill=(60, 20, 70, 170))
    gd.ellipse((1250, 40, 1980, 700), fill=(20, 45, 80, 190))
    hero.alpha_composite(glow.filter(ImageFilter.GaussianBlur(120)))
    front = framed(voice_over_home(home, shot), 1080)
    sh, off = shadow(front.size, alpha=190)
    fx, fy = 770, (H - front.size[1]) // 2
    hero.alpha_composite(sh, (fx - off, fy - off + 14))
    hero.alpha_composite(front, (fx, fy))
    d = ImageDraw.Draw(hero)
    x = 96
    d.text((x, 150), "MG4 Voice", font=medium(86), fill=TEXT)
    d.text((x, 258), "SWI68 · SWI69 · SWI132 · SWI133", font=regular(36), fill=SUB)
    bar = Image.new("RGBA", (64, 6))
    for i in range(64):
        c = tuple(round(MAGENTA[k] + (CYAN[k] - MAGENTA[k]) * i / 63) for k in range(3))
        ImageDraw.Draw(bar).line((i, 0, i, 5), fill=c + (255,))
    bm = Image.new("L", (64, 6), 0)
    ImageDraw.Draw(bm).rounded_rectangle((0, 0, 63, 5), radius=3, fill=255)
    hero.paste(bar, (x, 330), bm)
    d.text((x, 372), "L'assistente vocale offline", font=regular(38), fill=TEXT)
    d.text((x, 420), "per la tua MG4", font=regular(38), fill=TEXT)
    d.text((x, 488), "An offline voice assistant", font=italic(32), fill=SUB)
    d.text((x, 530), "for your MG4", font=italic(32), fill=SUB)
    hero.convert("RGB").save(out, optimize=True)
    print("scritta", os.path.normpath(out))


def main():
    if len(sys.argv) > 1 and sys.argv[1] == "--sopra":
        if len(sys.argv) < 4:
            sys.exit(__doc__)
        return main_sopra(sys.argv[2:])
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    home = Image.open(sys.argv[1])
    back_img = Image.open(sys.argv[2]) if len(sys.argv) > 2 and sys.argv[2] != "-" else listening(home)
    out = sys.argv[3] if len(sys.argv) > 3 else os.path.join(os.path.dirname(__file__), "..", "immagini", "hero.png")

    hero = Image.new("RGBA", (W, H), BG + (255,))
    # leggero alone dietro gli schermi (colori della sfera)
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse((900, 40, 1500, 700), fill=(60, 20, 70, 170))
    gd.ellipse((1300, 40, 1980, 700), fill=(20, 45, 80, 190))
    hero.alpha_composite(glow.filter(ImageFilter.GaussianBlur(120)))

    # schermo dietro (ascolto), più piccolo e spostato in alto a destra
    back = framed(back_img, 720)
    sh, off = shadow(back.size)
    bx, by = 1130, 52
    hero.alpha_composite(sh, (bx - off, by - off + 10))
    hero.alpha_composite(back, (bx, by))
    # schermo davanti (schermata vera dell'app)
    front = framed(home, 960)
    sh, off = shadow(front.size, alpha=190)
    fx, fy = 820, 262
    hero.alpha_composite(sh, (fx - off, fy - off + 14))
    hero.alpha_composite(front, (fx, fy))

    d = ImageDraw.Draw(hero)
    x = 96
    d.text((x, 150), "MG4 Voice", font=medium(86), fill=TEXT)
    d.text((x, 258), "SWI68 · SWI69 · SWI132 · SWI133", font=regular(40), fill=SUB)
    # trattino colorato con i colori della sfera (al posto del verde batteria del launcher)
    bar = Image.new("RGBA", (64, 6))
    for i in range(64):
        c = tuple(round(MAGENTA[k] + (CYAN[k] - MAGENTA[k]) * i / 63) for k in range(3))
        ImageDraw.Draw(bar).line((i, 0, i, 5), fill=c + (255,))
    bm = Image.new("L", (64, 6), 0)
    ImageDraw.Draw(bm).rounded_rectangle((0, 0, 63, 5), radius=3, fill=255)
    hero.paste(bar, (x, 330), bm)
    d.text((x, 372), "L'assistente vocale offline", font=regular(38), fill=TEXT)
    d.text((x, 420), "per la tua MG4", font=regular(38), fill=TEXT)
    d.text((x, 488), "An offline voice assistant", font=italic(32), fill=SUB)
    d.text((x, 530), "for your MG4", font=italic(32), fill=SUB)

    hero.convert("RGB").save(out, optimize=True)
    print("scritta", os.path.normpath(out))


if __name__ == "__main__":
    main()
