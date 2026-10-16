#!/usr/bin/env python3
"""Génère le logo et les icônes de lancement de Nexus.

Le mark n'est plus une série de cercles imbriqués : c'est un « N » dessiné en
trois capsules à bouts ronds (deux montants + la diagonale), rempli d'un
dégradé violet → magenta, avec un nœud lumineux au centre — le point où les
trois branches se croisent : c'est la marque « Nexus ».

Production (pure stdlib, zlib) :
  - mipmap-{dpi}/ic_launcher.png       icône héritée (carré) ;
  - mipmap-{dpi}/ic_launcher_round.png  icône héritée (ronde) ;
  - mipmap-{dpi}/ic_launcher_foreground.png   mark seul, dans la zone sûre ;
  - mipmap-{dpi}/ic_launcher_background.png   fond noir + halo violet ;
  - mipmap-{dpi}/ic_launcher_monochrome.png   mark blanc (icônes thémées 13+).

L'anticrénelage se fait par sur-échantillonnage 3×3 des distances signées :
les bords restent propres à toutes les tailles.

Usage : python3 tools/gen_icon.py [--preview]
  --preview  affiche le mark en ASCII (contrôle de lisibilité, aucun fichier
             n'est écrit) : sert à vérifier que le logo se lit comme un « N ».
"""

import math
import os
import struct
import sys
import zlib

# --- Palette (identique au reste de l'application) --------------------------
BG = (10, 10, 15)             # #0A0A0F, fond noir profond
VIOLET = (157, 78, 255)       # #9D4EFF
MAGENTA = (255, 61, 139)      # #FF3D8B
NODE = (246, 238, 255)        # nœud lumineux, presque blanc

# --- Géométrie du mark, en unités normalisées [-0.5, 0.5] -------------------
STROKE = 0.075                # épaisseur d'un trait
HALF = STROKE / 2
SPAN = 0.21 - HALF            # demi-hauteur des montants (bouts arrondis inclus)
STEM = 0.1425                 # écart des montants à l'axe vertical
GLOW = 0.15                   # rayon du halo extérieur
NODE_RADIUS = 0.055           # rayon du nœud central


def _segment_distance(px, py, ax, ay, bx, by):
    """Distance d'un point au segment [A, B] (capsule sans rayon)."""
    vx, vy = bx - ax, by - ay
    wx, wy = px - ax, py - ay
    length2 = vx * vx + vy * vy
    t = 0.0 if length2 == 0 else max(0.0, min(1.0, (wx * vx + wy * vy) / length2))
    dx, dy = px - (ax + t * vx), py - (ay + t * vy)
    return math.hypot(dx, dy)


def mark_distance(u, v):
    """Distance signée (non signée ici) au « N » : montants + diagonale."""
    return min(
        _segment_distance(u, v, -STEM, -SPAN, -STEM, SPAN),   # montant gauche
        _segment_distance(u, v, STEM, -SPAN, STEM, SPAN),     # montant droit
        _segment_distance(u, v, -STEM, -SPAN, STEM, SPAN),    # diagonale
    )


def _lerp(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))


def _gradient(v):
    """Violet en haut, magenta en bas : le dégradé de la marque."""
    t = max(0.0, min(1.0, (v + 0.21) / 0.42))
    return _lerp(VIOLET, MAGENTA, t)


def mark_rgba(u, v, color=None):
    """Pixel du mark seul (alpha 0 en dehors), nœud lumineux compris.

    [color] remplace le dégradé (icône monochrome : blanc uni).
    """
    d = mark_distance(u, v)
    if d > GLOW:
        return (0, 0, 0, 0)

    rgb = color if color is not None else _gradient(v)

    if d <= HALF:
        # Trait plein.
        alpha = 1.0
    else:
        # Halo extérieur : décroissance douce, jamais un bord dur.
        alpha = max(0.0, (GLOW - d) / (GLOW - HALF)) ** 2 * 0.55
        if color is None:
            rgb = VIOLET

    # Nœud central : renforce la marque, là où les trois branches se croisent.
    if d <= HALF + NODE_RADIUS:
        node = max(0.0, 1.0 - math.hypot(u, v) / (HALF + NODE_RADIUS)) ** 2
        if node > 0:
            # Le nœud éclaircit le mark au centre. Sur une icône monochrome
            # (color imposée) seule l'opacité compte : le système applique sa
            # propre teinte, et mêler une couleur ici laisserait des pixels
            # non blancs dans un masque censé être d'une seule couleur.
            if color is None:
                rgb = _lerp(rgb, NODE, node * 0.85)
            alpha = max(alpha, node * 0.9)

    return (rgb[0], rgb[1], rgb[2], round(alpha * 255))


def background_rgba(u, v, color=None):
    """Fond : noir profond + halo violet centré (coins plus sombres)."""
    d = math.hypot(u, v)
    t = max(0.0, 1.0 - d / 0.62) ** 2
    rgb = _lerp(BG, (46, 24, 74), t * 0.9)
    if color is not None:
        rgb = color
    return (rgb[0], rgb[1], rgb[2], 255)


def _sample(pixel_fn, u, v, step, samples=3):
    """Moyenne des échantillons d'un pixel (u, v) : bords propres, pas d'escalier."""
    tr = tg = tb = ta = 0
    offset = (samples - 1) / 2
    for i in range(samples):
        for j in range(samples):
            px = pixel_fn(u + (i - offset) * step, v + (j - offset) * step)
            tr += px[0]
            tg += px[1]
            tb += px[2]
            ta += px[3]
    n = samples * samples
    return (tr // n, tg // n, tb // n, ta // n)


def _over(top, bottom):
    """Composition alpha « top par-dessus bottom ». """
    ta = top[3] / 255
    ba = bottom[3] / 255
    out_a = ta + ba * (1 - ta)
    if out_a <= 0:
        return (0, 0, 0, 0)
    out = tuple(
        round((top[i] * ta + bottom[i] * ba * (1 - ta)) / out_a)
        for i in range(3)
    )
    return (out[0], out[1], out[2], round(out_a * 255))


def _pixel_fn(size, layers, samples=3):
    """Fonction pixel d'une image carrée [size], composée des [layers]."""
    step = 1.0 / (size * samples)

    def pixel(x, y):
        u = (x + 0.5) / size - 0.5
        v = (y + 0.5) / size - 0.5
        out = (0, 0, 0, 0)
        for layer in layers:
            out = _over(_sample(layer, u, v, step, samples), out)
        return out

    return pixel


def chunk(tag, data):
    c = struct.pack(">I", len(data)) + tag + data
    return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)


def write_png(path, size, pixel_fn):
    raw = b""
    for y in range(size):
        raw += b"\x00" + b"".join(bytes(pixel_fn(x, y)) for x in range(size))
    png = (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(raw, 9))
        + chunk(b"IEND", b"")
    )
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


def _outline(u, v, half_width=0.5):
    """Appartenance au carré (carré hérité) ou au disque (icône ronde)."""
    return abs(u) <= half_width and abs(v) <= half_width


def _circle(u, v):
    return math.hypot(u, v) <= 0.5


def _scaled(layer, factor):
    """Agrandit une couche : les coordonnées sont divisées par [factor]."""
    return lambda u, v: layer(u / factor, v / factor)


# Les icônes héritées ne subissent aucun masque système : le mark y occupe
# plus de place. 1,5 laisse encore le mark inscrit dans le cercle de l'icône
# ronde (coin à 0,42 pour un rayon de 0,5), donc jamais rogné.
LEGACY_MARK_SCALE = 1.5

# Une icône adaptative est masquée par le système : la zone garantie visible
# est un disque de 66 dp dans un canevas de 108 dp, soit un rayon de 0,306.
# Mesuré, le mark et son halo atteignent 0,345 : le halo serait rogné par un
# masque circulaire. 0,94 ramène l'ensemble à ~0,325, sous la limite.
FOREGROUND_SCALE = 0.94


def _masked(layer, mask):
    def pixel(u, v):
        return layer(u, v) if mask(u, v) else (0, 0, 0, 0)

    return pixel


def legacy_pixel(u, v):
    """Icône héritée : fond puis mark agrandi, découpés au carré."""
    if not _outline(u, v):
        return (0, 0, 0, 0)
    return _over(_scaled(mark_rgba, LEGACY_MARK_SCALE)(u, v), background_rgba(u, v))


def round_pixel(u, v):
    """Icône ronde : même composition, découpée au disque."""
    if not _circle(u, v):
        return (0, 0, 0, 0)
    return _over(_scaled(mark_rgba, LEGACY_MARK_SCALE)(u, v), background_rgba(u, v))


# Tailles : icônes héritées (48 dp … 192 dp) et couches d'adaptive icon
# (108 dp, la zone sûre étant le disque central de 66 dp).
LEGACY = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
ADAPTIVE = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
ROOT = "/root/nexus/app/src/main/res"


def generate():
    for dpi, size in LEGACY.items():
        base = f"{ROOT}/mipmap-{dpi}"
        write_png(f"{base}/ic_launcher.png", size, _pixel_fn(size, [legacy_pixel]))
        write_png(f"{base}/ic_launcher_round.png", size, _pixel_fn(size, [round_pixel]))

    foreground = _scaled(mark_rgba, FOREGROUND_SCALE)

    def monochrome(u, v):
        """Mark blanc uni, même géométrie que la couche avant (icônes thémées)."""
        return mark_rgba(u / FOREGROUND_SCALE, v / FOREGROUND_SCALE, color=(255, 255, 255))

    for dpi, size in ADAPTIVE.items():
        base = f"{ROOT}/mipmap-{dpi}"
        # Couche avant : le mark seul, dans la zone sûre (le système applique
        # le masque). Le fond est une couche séparée : le halo ne doit pas
        # être rogné avec le mark.
        write_png(f"{base}/ic_launcher_foreground.png", size, _pixel_fn(size, [foreground]))
        write_png(f"{base}/ic_launcher_background.png", size, _pixel_fn(size, [background_rgba]))
        write_png(f"{base}/ic_launcher_monochrome.png", size, _pixel_fn(size, [monochrome]))

    print("icônes générées :", ", ".join(sorted(LEGACY) + sorted(ADAPTIVE)))


def preview(size=44):
    """Aperçu ASCII du mark : contrôle de lisibilité sans ouvrir d'image."""
    ramp = " .:-=+*#%@"
    print(f"aperçu du mark ({size}×{size}, '@' = trait plein) :")
    for y in range(size):
        line = ""
        for x in range(size):
            u = (x + 0.5) / size - 0.5
            v = (y + 0.5) / size - 0.5
            alpha = mark_rgba(u, v)[3] / 255
            line += ramp[min(len(ramp) - 1, int(alpha * (len(ramp) - 1) + 0.5))]
        print("  " + line)


if __name__ == "__main__":
    if "--preview" in sys.argv:
        preview()
    else:
        generate()
