#!/usr/bin/env python3
"""
Propositions d'icônes de FluxerHooks (Android + Linux).

Chaque proposition est dessinée comme une vraie icône adaptative Android : grille de 108 dp,
calque d'arrière-plan, calque de premier plan (zone sûre : cercle de 66 dp au centre) et calque
monochrome (icônes à thème d'Android 13+). L'icône bureau en est composée (carré arrondi + ombre).

    python3 design/icones/generate.py      → design/icones/index.html et design/icones/svg/
"""
import base64
import html
import math
import pathlib

OUT = pathlib.Path(__file__).resolve().parent
SVG_DIR = OUT / "svg"

# ─────────────────────────── couleurs ───────────────────────────

FLUXER = "#4641D9"  # couleur de marque de Fluxer (hsl 242 70 55)


def _lin(c):
    c /= 255
    return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4


def luminance(hexa):
    h = hexa.lstrip("#")
    r, g, b = (int(h[i:i + 2], 16) for i in (0, 2, 4))
    return 0.2126 * _lin(r) + 0.7152 * _lin(g) + 0.0722 * _lin(b)


def contrast(a, b):
    la, lb = sorted((luminance(a), luminance(b)), reverse=True)
    return (la + 0.05) / (lb + 0.05)


def mix(a, b, t):
    a, b = a.lstrip("#"), b.lstrip("#")
    ca = [int(a[i:i + 2], 16) for i in (0, 2, 4)]
    cb = [int(b[i:i + 2], 16) for i in (0, 2, 4)]
    return "#" + "".join(f"{round(x + (y - x) * t):02X}" for x, y in zip(ca, cb))


# ─────────────────────────── briques SVG ───────────────────────────

def shadow(fid, color, opacity, blur, dy):
    return (f'<filter id="{fid}" x="-30%" y="-30%" width="160%" height="160%">'
            f'<feDropShadow dx="0" dy="{dy}" stdDeviation="{blur}" flood-color="{color}" flood-opacity="{opacity}"/></filter>')


def lin(gid, c1, c2, x1=0, y1=0, x2=1, y2=1, o1=1, o2=1):
    return (f'<linearGradient id="{gid}" x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}">'
            f'<stop offset="0" stop-color="{c1}" stop-opacity="{o1}"/><stop offset="1" stop-color="{c2}" stop-opacity="{o2}"/></linearGradient>')


def rad(gid, c, op, cx, cy, r):
    return (f'<radialGradient id="{gid}" cx="{cx}" cy="{cy}" r="{r}">'
            f'<stop offset="0" stop-color="{c}" stop-opacity="{op}"/><stop offset="1" stop-color="{c}" stop-opacity="0"/></radialGradient>')


def cookie_path(cx, cy, r, amp, lobes, steps=360):
    pts = []
    for i in range(steps):
        t = 2 * math.pi * i / steps
        rr = r + amp * math.cos(lobes * t)
        pts.append(f"{cx + rr * math.sin(t):.2f} {cy - rr * math.cos(t):.2f}")
    return "M" + " L".join(pts) + " Z"


# Glyphe « crochet d'envoi » : le crochet dont l'œil est une flèche (envoyer) et la pointe un hameçon.
def send_hook(color, w=8.5, extra=""):
    h = w / 2
    return (f'<path d="M60 44 V60 A11.5 11.5 0 0 1 37 60 V57" fill="none" stroke="{color}" stroke-width="{w}" '
            f'stroke-linecap="butt" stroke-linejoin="round"{extra}/>'
            f'<path d="M{37 - h} 57.4 L{37 - h} 50 L{37 - h + 1.2} 42.5 L{37 + h + 4.2} 52.6 L{37 + h} 52.4 L{37 + h} 57.4 Z" '
            f'fill="{color}" stroke="{color}" stroke-width="0.8" stroke-linejoin="round"/>'
            f'<path d="M49.5 45.5 L60 30 L70.5 45.5 Q60 42.2 49.5 45.5 Z" fill="{color}" stroke="{color}" stroke-width="1.2" stroke-linejoin="round"/>')


# ─────────────────────────── propositions ───────────────────────────
# Chaque proposition : bg(p, pal), fg(p, pal), mono(p) → contenu SVG dans la grille 108 × 108.

CONCEPTS = []


def concept(**kw):
    CONCEPTS.append(kw)
    return kw


# 1 ─ Bulle-crochet
def bulle_bg(p, c):
    return (f'<defs>{lin(p + "bg", c["bg1"], c["bg2"])}{rad(p + "hl", "#FFFFFF", 0.30, 0.25, 0.18, 0.75)}</defs>'
            f'<rect width="108" height="108" fill="url(#{p}bg)"/><rect width="108" height="108" fill="url(#{p}hl)"/>')


def bulle_fg(p, c):
    return (f'<defs>{shadow(p + "sh", c["shadow"], 0.45, 1.7, 1.8)}{lin(p + "pa", "#FFFFFF", c["paper2"], 0, 0, 0, 1)}</defs>'
            f'<g filter="url(#{p}sh)">'
            f'<rect x="35" y="28" width="45" height="34" rx="11" fill="url(#{p}pa)"/>'
            f'<path d="M47 57 V70.5 A7.5 7.5 0 0 1 32 70.5 V66.5" fill="none" stroke="{c["paper2"]}" stroke-width="7" stroke-linecap="butt"/>'
            f'{HOOK_TIP.format(c=c["paper2"])}'
            f'</g>'
            f'<rect x="43" y="37" width="19" height="5.5" rx="2.75" fill="{c["ink"]}"/>'
            f'<rect x="43" y="47" width="29" height="5.5" rx="2.75" fill="{c["ink2"]}"/>')


HOOK_TIP = '<path d="M28.5 67 L28.5 62 L29.6 56.5 L39.3 64.4 L35.5 64.2 L35.5 67 Z" fill="{c}" stroke="{c}" stroke-width="0.8" stroke-linejoin="round"/>'


def bulle_mono(p):
    return (f'<defs><mask id="{p}m"><rect width="108" height="108" fill="#fff"/>'
            f'<rect x="43" y="37" width="19" height="5.5" rx="2.75" fill="#000"/><rect x="43" y="47" width="29" height="5.5" rx="2.75" fill="#000"/></mask></defs>'
            f'<g fill="currentColor" mask="url(#{p}m)"><rect x="35" y="28" width="45" height="34" rx="11"/></g>'
            f'<path d="M47 57 V70.5 A7.5 7.5 0 0 1 32 70.5 V66.5" fill="none" stroke="currentColor" stroke-width="7"/>'
            f'{HOOK_TIP.format(c="currentColor")}')


concept(
    key="bulle", name="Bulle-crochet",
    pitch="Une bulle de message dont la queue devient un crochet : « des messages, envoyés par crochet (hook) ».",
    inspi="Bulles des messageries (Signal, Messages, Telegram) et pictogrammes de webhooks.",
    diff="La queue de la bulle n'est pas un triangle : c'est un hameçon, propre à FluxerHooks. Pas de vagues (logo de Fluxer).",
    effects=["Dégradé diagonal violet (lumière en haut à gauche)", "Halo radial doux", "Papier légèrement bleuté + ombre portée colorée"],
    bg=bulle_bg, fg=bulle_fg, mono=bulle_mono,
    pal={"bg1": "#6A64F6", "bg2": "#3631C2", "ink": FLUXER, "ink2": "#A8A5F4", "paper2": "#E9E8FF", "shadow": "#16107A", "glyph": "#FFFFFF"},
    dev={"bg1": "#D86F12", "bg2": "#B84A06", "ink": "#C2560A", "ink2": "#F2B98A", "paper2": "#FFF0E3", "shadow": "#6A2600", "glyph": "#FFFFFF"},
)


# 2 ─ Carte embed
def embed_bg(p, c):
    return (f'<defs>{lin(p + "bg", c["bg1"], c["bg2"], 0, 0, 0.6, 1)}{rad(p + "gl", c["glow"], 0.60, 0.78, 0.18, 0.7)}</defs>'
            f'<rect width="108" height="108" fill="url(#{p}bg)"/><rect width="108" height="108" fill="url(#{p}gl)"/>')


def embed_fg(p, c):
    return (f'<defs>{shadow(p + "sh", "#05051A", 0.55, 2.2, 2.2)}{lin(p + "pa", "#FFFFFF", "#ECEEF8", 0, 0, 0, 1)}'
            f'{lin(p + "im", c["accent"], c["accent2"], 0, 0, 1, 0)}'
            f'<clipPath id="{p}cc"><rect x="30" y="36" width="44" height="36" rx="7"/></clipPath></defs>'
            f'<rect x="37" y="29" width="40" height="36" rx="7" fill="{c["back"]}" opacity="0.65" transform="rotate(9 57 47)"/>'
            f'<g filter="url(#{p}sh)"><rect x="30" y="36" width="44" height="36" rx="7" fill="url(#{p}pa)"/></g>'
            f'<rect x="30" y="36" width="5" height="36" fill="{c["accent"]}" clip-path="url(#{p}cc)"/>'
            f'<rect x="40" y="42" width="21" height="4.6" rx="2.3" fill="#20214A"/>'
            f'<rect x="40" y="50" width="27" height="3.6" rx="1.8" fill="#B4B7CF"/>'
            f'<rect x="40" y="56" width="20" height="3.6" rx="1.8" fill="#B4B7CF"/>'
            f'<rect x="40" y="62.5" width="17" height="4.5" rx="2" fill="url(#{p}im)"/>'
            f'<circle cx="70.5" cy="69" r="9.6" fill="{c["badge"]}" stroke="{c["ring"]}" stroke-width="2.4"/>'
            f'<path d="M66.6 72.9 L74.2 65.3 M68.9 65.3 H74.2 V70.6" fill="none" stroke="#FFFFFF" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/>')


def embed_mono(p):
    return (f'<defs><mask id="{p}m"><rect width="108" height="108" fill="#fff"/>'
            f'<rect x="40" y="42" width="21" height="4.6" rx="2.3" fill="#000"/><rect x="40" y="50" width="27" height="3.6" rx="1.8" fill="#000"/>'
            f'<rect x="40" y="56" width="20" height="3.6" rx="1.8" fill="#000"/>'
            f'<circle cx="70.5" cy="69" r="12" fill="#000"/></mask>'
            f'<mask id="{p}b"><rect width="108" height="108" fill="#fff"/>'
            f'<path d="M66.6 72.9 L74.2 65.3 M68.9 65.3 H74.2 V70.6" fill="none" stroke="#000" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/></mask></defs>'
            f'<rect x="30" y="36" width="44" height="36" rx="7" fill="currentColor" mask="url(#{p}m)"/>'
            f'<circle cx="70.5" cy="69" r="9.6" fill="currentColor" mask="url(#{p}b)"/>')


concept(
    key="embed", name="Carte embed",
    pitch="Une carte d'embed (barre de couleur, titre, texte, image) prête à partir, avec sa pastille d'envoi.",
    inspi="Aperçus d'embeds des éditeurs de webhooks et cartes « rich preview » des messageries.",
    diff="Mise en page originale (carte inclinée en arrière, pastille d'envoi menthe) ; aucune forme de Fluxer ni de Discord.",
    effects=["Fond nuit profond (sombre d'abord)", "Lueur violette en haut à droite", "Carte claire surélevée (ombre douce), pastille cerclée de la couleur du fond"],
    bg=embed_bg, fg=embed_fg, mono=embed_mono,
    pal={"bg1": "#2B2C6A", "bg2": "#111229", "glow": "#7A74FF", "back": "#8D88FF", "accent": FLUXER, "accent2": "#8E8AFF", "badge": "#0F9F6E", "ring": "#1A1B45", "glyph": "#FFFFFF"},
    dev={"bg1": "#4A2A12", "bg2": "#170D06", "glow": "#FF9A3D", "back": "#FFB066", "accent": "#E07812", "accent2": "#FFC27A", "badge": "#0F9F6E", "ring": "#2E1A0B", "glyph": "#FFFFFF"},
)


# 3 ─ Crochet d'envoi
def envoi_bg(p, c):
    return (f'<defs>{lin(p + "bg", c["bg1"], c["bg2"])}{rad(p + "gl", c["glow"], 0.65, 0.92, 0.95, 0.65)}'
            f'{rad(p + "hl", "#FFFFFF", 0.22, 0.2, 0.12, 0.6)}</defs>'
            f'<rect width="108" height="108" fill="url(#{p}bg)"/><rect width="108" height="108" fill="url(#{p}gl)"/>'
            f'<rect width="108" height="108" fill="url(#{p}hl)"/>')


def envoi_fg(p, c):
    return (f'<defs>{shadow(p + "sh", c["shadow"], 0.45, 1.8, 2)}</defs>'
            f'<g filter="url(#{p}sh)">{send_hook("#FFFFFF")}</g>'
            f'<path d="M38 33.5 Q38.6 38.4 43.5 39 Q38.6 39.6 38 44.5 Q37.4 39.6 32.5 39 Q37.4 38.4 38 33.5 Z" fill="{c["spark"]}"/>')


def envoi_mono(p):
    return (send_hook("currentColor") +
            '<path d="M38 33.5 Q38.6 38.4 43.5 39 Q38.6 39.6 38 44.5 Q37.4 39.6 32.5 39 Q37.4 38.4 38 33.5 Z" fill="currentColor"/>')


concept(
    key="envoi", name="Crochet d'envoi",
    pitch="Un seul trait fort : un crochet dont l'œil est une flèche d'envoi et la pointe un hameçon. Lisible jusqu'à 16 px.",
    inspi="Icônes « glyphe unique » des apps récentes (Material 3 Expressive : couleur franche, formes pleines).",
    diff="Le crochet-flèche est un dessin propre ; l'étincelle ambrée rappelle le contenu riche (embeds, markdown).",
    effects=["Dégradé violet → indigo", "Seconde lueur magenta en bas à droite (profondeur)", "Reflet en haut à gauche + ombre colorée sous le glyphe"],
    bg=envoi_bg, fg=envoi_fg, mono=envoi_mono,
    pal={"bg1": "#665EF7", "bg2": "#3326B3", "glow": "#C24ED8", "spark": "#FFC542", "shadow": "#14095A", "glyph": "#FFFFFF"},
    dev={"bg1": "#D86F12", "bg2": "#B04206", "glow": "#E0442E", "spark": "#FFF1C2", "shadow": "#5C2100", "glyph": "#FFFFFF"},
)


# 4 ─ Monogramme F-crochet
def lettre_bg(p, c):
    return (f'<defs>{lin(p + "sh", "#FFFFFF", "#FFFFFF", 0, 0, 0, 0.6, 0.20, 0)}{lin(p + "dk", "#000000", "#000000", 0, 0.55, 0, 1, 0, 0.22)}</defs>'
            f'<rect width="108" height="108" fill="{c["bg1"]}"/><rect width="108" height="108" fill="url(#{p}sh)"/>'
            f'<rect width="108" height="108" fill="url(#{p}dk)"/>')


LETTRE = ('<path d="M42 33 V68 A7.5 7.5 0 0 0 57 68 V64" fill="none" stroke="{c}" stroke-width="9" stroke-linecap="round" stroke-linejoin="round"/>'
          '<path d="M42 33 H66 M42 49.5 H60" fill="none" stroke="{c}" stroke-width="9" stroke-linecap="round"/>')


def lettre_fg(p, c):
    return (f'<defs>{shadow(p + "sh", c["shadow"], 0.5, 1.4, 2.2)}</defs>'
            f'<g filter="url(#{p}sh)">{LETTRE.format(c="#FFFFFF")}</g>'
            f'<circle cx="57" cy="64" r="2.2" fill="{c["dot"]}"/>')


def lettre_mono(p):
    return LETTRE.format(c="currentColor")


concept(
    key="lettre", name="Monogramme F-crochet",
    pitch="Le « F » de FluxerHooks, dont le pied se recourbe en crochet. La continuité directe du logo actuel, mais qui a du sens.",
    inspi="Monogrammes géométriques à traits arrondis (apps de développeur, outils CLI).",
    diff="Lettre dessinée ici (traits de 9 dp, extrémités rondes comme les vagues de Fluxer, mais une forme différente).",
    effects=["Aplat violet de Fluxer (identité forte, aucun dégradé à salir)", "Lustre blanc en haut, ombrage en bas (volume discret)", "Point ambré au bout du crochet"],
    bg=lettre_bg, fg=lettre_fg, mono=lettre_mono,
    pal={"bg1": FLUXER, "shadow": "#130C6B", "dot": "#FFC542", "glyph": "#FFFFFF"},
    dev={"bg1": "#D2640C", "shadow": "#5C2100", "dot": "#FFF1C2", "glyph": "#FFFFFF"},
)


# 5 ─ Bulle de nœuds
BUBBLE_PATH = ("M41 31 H67 A8 8 0 0 1 75 39 V55 A8 8 0 0 1 67 63 H51 L42 72 V63 H41 A8 8 0 0 1 33 55 V39 A8 8 0 0 1 41 31 Z")


def noeuds_bg(p, c):
    return (f'<defs><radialGradient id="{p}bg" cx="0.5" cy="0.42" r="0.78"><stop offset="0" stop-color="{c["bg1"]}"/>'
            f'<stop offset="1" stop-color="{c["bg2"]}"/></radialGradient>{rad(p + "gl", c["glow"], 0.45, 0.5, 0.45, 0.45)}</defs>'
            f'<rect width="108" height="108" fill="url(#{p}bg)"/><rect width="108" height="108" fill="url(#{p}gl)"/>')


def noeuds_fg(p, c):
    ring = c["bg2"]
    return (f'<defs>{lin(p + "st", c["s1"], c["s2"])}{shadow(p + "gw", c["s1"], 0.55, 2.2, 0)}</defs>'
            f'<g filter="url(#{p}gw)"><path d="{BUBBLE_PATH}" fill="none" stroke="url(#{p}st)" stroke-width="5" stroke-linejoin="round"/></g>'
            f'<rect x="42" y="41" width="20" height="4.5" rx="2.25" fill="{c["text"]}"/>'
            f'<rect x="42" y="49.5" width="13" height="4.5" rx="2.25" fill="{c["text"]}" opacity="0.7"/>'
            f'<circle cx="33" cy="44" r="5.4" fill="#FFFFFF" stroke="{ring}" stroke-width="2.2"/>'
            f'<circle cx="75" cy="50" r="5.4" fill="{c["n2"]}" stroke="{ring}" stroke-width="2.2"/>'
            f'<circle cx="42" cy="72" r="5.4" fill="{c["n3"]}" stroke="{ring}" stroke-width="2.2"/>')


def noeuds_mono(p):
    return (f'<defs><mask id="{p}m"><rect width="108" height="108" fill="#fff"/>'
            f'<circle cx="33" cy="44" r="7.6" fill="#000"/><circle cx="75" cy="50" r="7.6" fill="#000"/><circle cx="42" cy="72" r="7.6" fill="#000"/></mask></defs>'
            f'<path d="{BUBBLE_PATH}" fill="none" stroke="currentColor" stroke-width="5" stroke-linejoin="round" mask="url(#{p}m)"/>'
            f'<rect x="42" y="41" width="20" height="4.5" rx="2.25" fill="currentColor"/><rect x="42" y="49.5" width="13" height="4.5" rx="2.25" fill="currentColor"/>'
            f'<circle cx="33" cy="44" r="5.4" fill="currentColor"/><circle cx="75" cy="50" r="5.4" fill="currentColor"/><circle cx="42" cy="72" r="5.4" fill="currentColor"/>')


concept(
    key="noeuds", name="Bulle de nœuds",
    pitch="Une bulle tracée comme un circuit : trois nœuds (toi, le salon, le webhook) reliés par le message.",
    inspi="Schémas d'intégrations et d'automatisations (graphes de nœuds), icônes néon des apps sombres.",
    diff="Le pictogramme classique des webhooks (trois cercles en triangle) n'est pas repris : les nœuds sont posés sur le contour d'une bulle.",
    effects=["Fond anthracite de l'ancienne app (#16171B) éclairé au centre", "Contour en dégradé violet → cyan avec lueur (néon)", "Nœuds cerclés de la couleur du fond pour se détacher"],
    bg=noeuds_bg, fg=noeuds_fg, mono=noeuds_mono,
    pal={"bg1": "#2A2B4E", "bg2": "#16171B", "glow": "#4641D9", "s1": "#8F8AFF", "s2": "#3FD3EE", "text": "#D6D4FF", "n2": "#3FD3EE", "n3": "#FFB547", "glyph": "#8F8AFF"},
    dev={"bg1": "#4A3020", "bg2": "#16171B", "glow": "#E07812", "s1": "#FFB547", "s2": "#FF6B4A", "text": "#FFE3C4", "n2": "#FF6B4A", "n3": "#8F8AFF", "glyph": "#FFB547"},
)


# 6 ─ Verre liquide
def verre_bg(p, c):
    return (f'<defs>{lin(p + "bg", c["bg1"], c["bg2"])}<filter id="{p}bl" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="9"/></filter></defs>'
            f'<rect width="108" height="108" fill="url(#{p}bg)"/>'
            f'<g filter="url(#{p}bl)"><circle cx="26" cy="30" r="26" fill="{c["b1"]}"/><circle cx="86" cy="34" r="22" fill="{c["b2"]}"/>'
            f'<circle cx="66" cy="90" r="28" fill="{c["b3"]}"/><circle cx="18" cy="92" r="18" fill="{c["b4"]}"/></g>')


def verre_fg(p, c):
    return (f'<defs>{shadow(p + "sh", c["shadow"], 0.40, 2.6, 2.4)}'
            f'{lin(p + "fr", "#FFFFFF", "#FFFFFF", 0, 0, 0.3, 1, 0.86, 0.64)}{lin(p + "rim", "#FFFFFF", "#FFFFFF", 0, 0, 1, 1, 0.95, 0.35)}'
            f'<clipPath id="{p}cp"><rect x="27" y="28" width="54" height="48" rx="16"/></clipPath>'
            f'<filter id="{p}bl" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="6"/></filter></defs>'
            f'<g filter="url(#{p}sh)"><rect x="27" y="28" width="54" height="48" rx="16" fill="#FFFFFF" fill-opacity="0.01"/></g>'
            f'<g clip-path="url(#{p}cp)"><g filter="url(#{p}bl)" opacity="0.55"><circle cx="26" cy="30" r="26" fill="{c["b1"]}"/>'
            f'<circle cx="86" cy="34" r="22" fill="{c["b2"]}"/><circle cx="66" cy="90" r="28" fill="{c["b3"]}"/></g>'
            f'<rect x="27" y="28" width="54" height="48" fill="url(#{p}fr)"/>'
            f'<path d="M33 36 Q36 31 44 30.5" fill="none" stroke="#FFFFFF" stroke-width="2" stroke-linecap="round" opacity="0.95"/></g>'
            f'<rect x="27.5" y="28.5" width="53" height="47" rx="15.5" fill="none" stroke="url(#{p}rim)" stroke-width="1.2"/>'
            f'<g transform="translate(54 53) scale(0.64) translate(-53.5 -52)">{send_hook(c["ink"], w=8.5)}</g>')


def verre_mono(p):
    return f'<g transform="translate(54 53) scale(0.82) translate(-53.5 -52)">{send_hook("currentColor", w=8.5)}</g>'


concept(
    key="verre", name="Verre liquide",
    pitch="Une plaque de verre dépoli posée sur des lueurs de couleur, avec le crochet d'envoi gravé dedans.",
    inspi="Matériaux « verre » de 2025-2026 (Liquid Glass d'Apple, flou teinté des fonds Android récents).",
    diff="Pas de forme ni de couleur d'Apple : composition propre (taches violet / cyan / rose de FluxerHooks), verre simulé sans flou du système.",
    effects=["Taches de couleur floutées (profondeur)", "Verre dépoli : dégradé de blanc + réfraction des taches + liseré lumineux", "Reflet spéculaire en haut à gauche, glyphe violet foncé pour le contraste"],
    bg=verre_bg, fg=verre_fg, mono=verre_mono,
    pal={"bg1": "#2C2275", "bg2": "#171340", "b1": "#6C63FF", "b2": "#2FC2E4", "b3": "#E256C4", "b4": "#7B5CFF", "ink": "#3B2FC4", "shadow": "#0D0930", "glyph": "#3B2FC4"},
    dev={"bg1": "#5A2A0C", "bg2": "#2A1206", "b1": "#FF9A2E", "b2": "#FFD166", "b3": "#F2545B", "b4": "#E07812", "ink": "#B44A06", "shadow": "#2A1206", "glyph": "#B44A06"},
)


# 7 ─ Cookie expressif (clair)
COOKIE = cookie_path(54, 54, 26.5, 1.9, 9)
RETOUR = ('<path d="M41 41 H67 M41 50 H61" fill="none" stroke="{c}" stroke-width="5" stroke-linecap="round"/>'
          '<path d="M41 59 H56.5 A6 6 0 0 1 56.5 71 H51" fill="none" stroke="{c}" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>'
          '<path d="M52.2 65.6 L45.6 71 L52.2 76.4 Z" fill="{c}" stroke="{c}" stroke-width="1" stroke-linejoin="round"/>')


def cookie_bg(p, c):
    return (f'<defs>{lin(p + "bg", c["bg1"], c["bg2"], 0, 0, 0.4, 1)}</defs><rect width="108" height="108" fill="url(#{p}bg)"/>')


def cookie_fg(p, c):
    return (f'<defs>{lin(p + "ck", c["c1"], c["c2"])}{shadow(p + "sh", c.get("shadow", c["c2"]), 0.45, 2.2, 2.4)}'
            f'{rad(p + "hl", "#FFFFFF", 0.28, 0.3, 0.2, 0.6)}</defs>'
            f'<g filter="url(#{p}sh)"><path d="{COOKIE}" fill="url(#{p}ck)"/></g><path d="{COOKIE}" fill="url(#{p}hl)"/>'
            f'<g transform="translate(0 -1.2)">{RETOUR.format(c=c.get("glyph", "#FFFFFF"))}</g>')


def cookie_mono(p):
    return (f'<defs><mask id="{p}m"><rect width="108" height="108" fill="#fff"/><g transform="translate(0 -1.2)">{RETOUR.format(c="#000")}</g></mask></defs>'
            f'<path d="{COOKIE}" fill="currentColor" mask="url(#{p}m)"/>')


concept(
    key="cookie", name="Cookie expressif",
    pitch="La forme festonnée « cookie » de Material 3 Expressive, sur fond clair, avec un message qui se termine en crochet de retour (envoyer).",
    inspi="Bibliothèque de formes de Material 3 Expressive (Android 16) et icônes claires des apps Google récentes.",
    diff="Forme générique de Material, mais glyphe propre (lignes de texte + crochet de retour) ; la seule proposition claire, pour les fonds d'écran sombres.",
    effects=["Fond lavande lumineux (se détache des fonds sombres)", "Cookie violet en dégradé, ombre teintée (pas grise)", "Reflet doux en haut à gauche"],
    bg=cookie_bg, fg=cookie_fg, mono=cookie_mono,
    pal={"bg1": "#F4F2FF", "bg2": "#D9D5FF", "c1": "#625CF2", "c2": "#3A33C6", "glyph": "#FFFFFF"},
    dev={"bg1": "#FFF4E8", "bg2": "#FFD9B5", "c1": "#D86F12", "c2": "#C0500A", "glyph": "#FFFFFF"},
)


# ─────────────────────────── compositions ───────────────────────────

_uid = [0]


def uid():
    _uid[0] += 1
    return f"i{_uid[0]}_"


def svg(view, body, size=None):
    s = f' width="{size}" height="{size}"' if size else ""
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{view}"{s}>{body}</svg>'


def squircle(cx=54, cy=54, a=36, n=4.4, steps=120):
    pts = []
    for i in range(steps):
        t = 2 * math.pi * i / steps
        ct, st = math.cos(t), math.sin(t)
        x = cx + a * math.copysign(abs(ct) ** (2 / n), ct)
        y = cy + a * math.copysign(abs(st) ** (2 / n), st)
        pts.append(f"{x:.2f} {y:.2f}")
    return "M" + " L".join(pts) + " Z"


MASKS = {
    "cercle": '<circle cx="54" cy="54" r="36"/>',
    "squircle": f'<path d="{squircle()}"/>',
    "arrondi": '<rect x="18" y="18" width="72" height="72" rx="15"/>',
    "goutte": '<path d="M54 18 A36 36 0 0 0 18 54 A36 36 0 0 0 54 90 H82 A8 8 0 0 0 90 82 V54 A36 36 0 0 0 54 18 Z"/>',
}


def adaptive(c, variant="pal", mask="cercle"):
    p = uid()
    pal = c[variant]
    body = (f'<defs><clipPath id="{p}mask">{MASKS[mask]}</clipPath></defs>'
            f'<g clip-path="url(#{p}mask)">{c["bg"](p + "b", pal)}{c["fg"](p + "f", pal)}</g>')
    return svg("18 18 72 72", body)


def desktop(c, variant="pal"):
    """Icône bureau : carré arrondi (marge pour l'ombre), premier plan agrandi à 118 %."""
    p = uid()
    pal = c[variant]
    body = (f'<defs><clipPath id="{p}sq"><rect x="8" y="7" width="92" height="92" rx="22"/></clipPath>'
            f'{shadow(p + "ds", "#000000", 0.35, 2.2, 1.6)}'
            f'{lin(p + "edge", "#FFFFFF", "#FFFFFF", 0, 0, 0, 1, 0.35, 0.0)}</defs>'
            f'<rect x="8" y="7" width="92" height="92" rx="22" fill="#000" filter="url(#{p}ds)" opacity="0.6"/>'
            f'<g clip-path="url(#{p}sq)">{c["bg"](p + "b", pal)}'
            f'<g transform="translate(54 53) scale(1.18) translate(-54 -54)">{c["fg"](p + "f", pal)}</g></g>'
            f'<rect x="8.5" y="7.5" width="91" height="91" rx="21.5" fill="none" stroke="url(#{p}edge)" stroke-width="1"/>')
    return svg("0 0 108 108", body)


def themed(c, bg, fg):
    """Icône à thème d'Android 13+ : le calque monochrome teinté par Material You."""
    p = uid()
    body = (f'<defs><clipPath id="{p}mask">{MASKS["cercle"]}</clipPath></defs>'
            f'<g clip-path="url(#{p}mask)"><rect width="108" height="108" fill="{bg}"/>'
            f'<g style="color:{fg}">{c["mono"](p)}</g></g>')
    return svg("18 18 72 72", body)


def layer(c, which, variant="pal"):
    p = uid()
    pal = c[variant]
    if which == "bg":
        body = c["bg"](p, pal)
    elif which == "fg":
        body = f'{c["fg"](p, pal)}<circle cx="54" cy="54" r="33" fill="none" stroke="#FF3B6B" stroke-width="0.5" stroke-dasharray="2 1.5"/>'
    else:
        body = f'<g style="color:#E9EAF0">{c["mono"](p)}</g>'
    return svg("0 0 108 108", body)


def uri(s):
    return "data:image/svg+xml;base64," + base64.b64encode(s.encode()).decode()


def img(s, size, cls="", alt=""):
    return f'<img src="{uri(s)}" width="{size}" height="{size}" class="{cls}" alt="{html.escape(alt)}">'


# ─────────────────────────── contrastes ───────────────────────────

LIGHT_WP, DARK_WP = "#EEF0F5", "#0F1014"


def grade(r, edge=False):
    if edge:
        return ("ok", "Se détache") if r >= 3 else ("info", "Se fond")
    if r >= 4.5:
        return "ok", "Excellent"
    if r >= 3:
        return "ok", "Bon"
    return "bad", "Faible"


def bg_stops(pal):
    return [pal[k] for k in ("bg1", "bg2") if k in pal]


def contrast_rows(c, variant):
    pal = c[variant]
    rows = []
    glyph = pal["glyph"]
    if c["key"] == "embed":
        pairs = [("Carte blanche / fond", "#FFFFFF", bg_stops(pal)), ("Flèche blanche / pastille", "#FFFFFF", [pal["badge"]])]
    elif c["key"] == "verre":
        frost = mix(pal["b1"], "#FFFFFF", 0.78)
        pairs = [("Glyphe / verre dépoli", glyph, [frost, mix(pal["b3"], "#FFFFFF", 0.62)])]
    elif c["key"] == "cookie":
        pairs = [("Glyphe / cookie", glyph, [pal["c1"], pal["c2"]]), ("Cookie / fond clair", pal["c2"], bg_stops(pal))]
    elif c["key"] == "noeuds":
        pairs = [("Contour / fond", pal["s1"], bg_stops(pal)), ("Contour (2ᵉ teinte) / fond", pal["s2"], bg_stops(pal))]
    elif c["key"] == "bulle":
        pairs = [("Bulle blanche / fond", "#FFFFFF", bg_stops(pal)), ("Texte / bulle", pal["ink"], ["#FFFFFF", pal["paper2"]])]
    else:
        pairs = [("Glyphe blanc / fond", glyph, bg_stops(pal))]
    for label, fgc, bgs in pairs:
        r = min(contrast(fgc, b) for b in bgs)
        rows.append((label, r))
    avg = mix(*bg_stops(pal), 0.5) if len(bg_stops(pal)) == 2 else bg_stops(pal)[0]
    rows.append(("Silhouette / fond d'écran clair", contrast(avg, LIGHT_WP)))
    rows.append(("Silhouette / fond d'écran sombre", contrast(avg, DARK_WP)))
    return rows


# ─────────────────────────── page HTML ───────────────────────────

CSS = """
:root{--bg:#121318;--card:#1B1C22;--card2:#23242C;--txt:#E9EAF0;--mut:#9A9CAB;--line:#2E303A;--brand:#4641D9;--ok:#2FBF71;--bad:#E8505B}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--txt);font:15px/1.5 "Radio Canada Big","Inter",system-ui,sans-serif}
header{padding:48px 6vw 24px;background:radial-gradient(1200px 400px at 20% -10%,#2b2870 0,transparent 70%)}
h1{font-size:34px;margin:0 0 8px;letter-spacing:-.02em}
h2{font-size:24px;margin:0;letter-spacing:-.01em}
h3{font-size:13px;margin:22px 0 10px;text-transform:uppercase;letter-spacing:.08em;color:var(--mut);font-weight:600}
p{margin:6px 0}
.lead{color:var(--mut);max-width:880px}
main{padding:0 6vw 64px}
.overview{display:grid;grid-template-columns:repeat(auto-fill,minmax(128px,1fr));gap:16px;margin:28px 0 8px}
.ov{background:var(--card);border:1px solid var(--line);border-radius:18px;padding:18px 10px 14px;text-align:center;text-decoration:none;color:var(--txt);transition:transform .15s,border-color .15s}
.ov:hover{transform:translateY(-3px);border-color:var(--brand)}
.ov .n{font-size:28px;font-weight:700;color:var(--mut);line-height:1}
.ov .t{margin-top:8px;font-weight:600}
.home{display:flex;gap:26px;flex-wrap:wrap;justify-content:center;padding:28px;border-radius:24px;margin:10px 0 36px}
.home figure{margin:0;text-align:center;width:76px}
.home figcaption{font-size:12px;margin-top:6px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.wp-dark{background:linear-gradient(160deg,#0f1014,#1d1f2b)}
.wp-light{background:linear-gradient(160deg,#f4f5f9,#dfe2ec);color:#1b1c22}
.wp-photo{background:linear-gradient(160deg,#ff9a8b 0%,#a77bd8 45%,#3a5bd9 100%)}
.wp-photo figcaption{color:#fff;text-shadow:0 1px 2px #0008}
.card{background:var(--card);border:1px solid var(--line);border-radius:24px;padding:28px;margin:28px 0}
.head{display:flex;gap:28px;align-items:center;flex-wrap:wrap}
.head .num{font-size:15px;color:var(--mut);font-weight:600}
.hero{filter:drop-shadow(0 18px 30px #0007)}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(310px,1fr));gap:22px}
.box{background:var(--card2);border-radius:16px;padding:16px}
.row{display:grid;grid-template-columns:repeat(4,56px);gap:10px 16px;align-items:end}
.row figcaption{white-space:nowrap}
.row figure{margin:0;text-align:center}
.row figcaption{font-size:11.5px;color:var(--mut);margin-top:4px}
.sizes{align-items:center}
.panel{padding:12px 14px;border-radius:12px;display:flex;gap:12px;align-items:center}
.panel.dark{background:#0d0e12}.panel.light{background:#eceef3}
.pix{image-rendering:auto}
.swatches{display:flex;gap:8px;flex-wrap:wrap}
.sw{display:flex;align-items:center;gap:6px;font:12px ui-monospace,monospace;color:var(--mut)}
.sw i{width:18px;height:18px;border-radius:6px;display:inline-block;border:1px solid #fff2}
table{width:100%;border-collapse:collapse;font-size:13px}
td{padding:6px 4px;border-bottom:1px solid var(--line)}
td.r{text-align:right;font-variant-numeric:tabular-nums;white-space:nowrap}
.tag{font-size:11px;padding:2px 8px;border-radius:99px;margin-left:6px}
.tag.ok{background:#2FBF7126;color:#5FE09A}.tag.info{background:#9A9CAB26;color:#C9CBD6}.tag.bad{background:#E8505B26;color:#FF8A92}
ul{margin:6px 0;padding-left:18px}
.layers{display:flex;gap:12px;flex-wrap:wrap}
.layers figure{margin:0;text-align:center}
.layers img{background:repeating-conic-gradient(#2a2b33 0 25%,#202128 0 50%) 0 0/12px 12px;border-radius:10px}
.note{font-size:13px;color:var(--mut)}
.pill{display:inline-block;background:#4641D933;color:#B9B6FF;border-radius:99px;padding:2px 10px;font-size:12px;margin-right:6px}
footer{color:var(--mut);font-size:13px;padding:0 6vw 48px}
"""


def page():
    out = []
    a = out.append
    a('<!DOCTYPE html><html lang="fr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">')
    a('<title>FluxerHooks — propositions d\'icônes</title>')
    a(f'<style>{CSS}</style></head><body>')
    a('<header><h1>FluxerHooks — nouvelles icônes</h1>')
    a('<p class="lead">Sept propositions pour la version Rust : icône Android adaptative (arrière-plan, premier plan, calque '
      'monochrome des icônes à thème) et icône Linux, chacune en version <b>FluxerHooks</b> (violet de Fluxer) et '
      '<b>FluxerHooks Dev / Canary</b> (orange, comme Fluxer Canary). Contrastes calculés selon le WCAG ; '
      'les icônes graphiques visent au moins 3:1.</p>')
    a('<p class="lead"><span class="pill">FluxerHooks</span> Une app gratuite pour créer, prévisualiser et envoyer des messages riches '
      'sur Fluxer : contenu, embeds et conteneurs, fichiers, salons, fils et forums, par webhook ou par ton bot, modèles et plusieurs comptes.</p></header><main>')

    # vue d'ensemble (avec l'icône actuelle pour comparer)
    current = OUT.parent.parent / "ui" / "desktopApp" / "icons" / "fluxerhooks.png"
    a('<div class="overview">')
    if current.is_file():
        data = base64.b64encode(current.read_bytes()).decode()
        a(f'<div class="ov" style="opacity:.75"><div class="n">—</div><img src="data:image/png;base64,{data}" width="96" height="96" '
          f'style="margin:8px 0" alt="Icône actuelle"><div class="t">Actuelle</div></div>')
    for i, c in enumerate(CONCEPTS, 1):
        a(f'<a class="ov" href="#{c["key"]}"><div class="n">{i}</div>{img(desktop(c), 96, alt=c["name"])}<div class="t">{c["name"]}</div></a>')
    a('</div>')
    a('''<div class="card" style="margin-top:20px"><h2>Mon avis</h2><div class="grid" style="margin-top:12px">
<div class="box"><h3 style="margin-top:0">Lisibles jusqu'à 16 px</h3><p><b>4. Monogramme</b> et <b>3. Crochet d'envoi</b> :
un seul glyphe blanc et épais, contraste de 4,7 à 7:1, calque monochrome net. Ce sont les plus sûrs pour la barre des
tâches Linux et les notifications.</p></div>
<div class="box"><h3 style="margin-top:0">Racontent le mieux l'app</h3><p><b>2. Carte embed</b> (on voit tout de suite
un message riche) et <b>1. Bulle-crochet</b> (message + crochet). Plus de détails : très beaux en grand, un peu chargés
en 16 px.</p></div>
<div class="box"><h3 style="margin-top:0">Les plus dans l'air du temps</h3><p><b>6. Verre liquide</b> et <b>7. Cookie
expressif</b>. Le verre devient flou en petit ; le cookie clair se fond dans les fonds d'écran clairs (mais ressort très
bien sur les sombres).</p></div>
<div class="box"><h3 style="margin-top:0">Ma recommandation</h3><p><b>3. Crochet d'envoi</b> : il est propre à
FluxerHooks (un crochet qui envoie), garde le violet de Fluxer sans reprendre ses vagues, tient en 16 px et sa version
Dev orange se distingue au premier coup d'œil, comme Fluxer Canary. Alternative sobre : <b>4. Monogramme</b>.</p></div>
</div></div>''')

    # écrans d'accueil
    for cls, title in (("wp-dark", "Fond d'écran sombre"), ("wp-light", "Fond d'écran clair"), ("wp-photo", "Fond d'écran coloré")):
        a(f'<h3>Écran d\'accueil Android — {title} (masque rond, 64 px)</h3><div class="home {cls}">')
        for i, c in enumerate(CONCEPTS, 1):
            a(f'<figure>{img(adaptive(c), 64, alt=c["name"])}<figcaption>{i}. {html.escape(c["name"])}</figcaption></figure>')
        a('</div>')

    for i, c in enumerate(CONCEPTS, 1):
        a(f'<section class="card" id="{c["key"]}"><div class="head">{img(desktop(c), 176, "hero", c["name"])}'
          f'{img(desktop(c, "dev"), 112, "hero", c["name"] + " Dev")}'
          f'<div style="flex:1;min-width:280px"><div class="num">Proposition {i}</div><h2>{html.escape(c["name"])}</h2>'
          f'<p>{html.escape(c["pitch"])}</p><p class="note"><b>Inspiration :</b> {html.escape(c["inspi"])}</p>'
          f'<p class="note"><b>Ce qui est propre à FluxerHooks :</b> {html.escape(c["diff"])}</p></div></div>')
        a('<div class="grid">')
        # Android : masques
        a('<div class="box"><h3 style="margin-top:0">Android — formes des lanceurs</h3><div class="row">')
        for m, label in (("cercle", "Rond"), ("squircle", "Squircle"), ("arrondi", "Carré arrondi"), ("goutte", "Goutte")):
            a(f'<figure>{img(adaptive(c, "pal", m), 56)}<figcaption>{label}</figcaption></figure>')
        a('</div><div class="row" style="margin-top:12px">')
        for m, label in (("cercle", "Dev rond"), ("squircle", "Dev squircle")):
            a(f'<figure>{img(adaptive(c, "dev", m), 56)}<figcaption>{label}</figcaption></figure>')
        a(f'<figure>{img(themed(c, "#DCE1FF", "#2A3478"), 56)}<figcaption>Thème clair</figcaption></figure>')
        a(f'<figure>{img(themed(c, "#2A2F45", "#C4CBFF"), 56)}<figcaption>Thème sombre</figcaption></figure>')
        a('</div></div>')
        # Linux : tailles
        a('<div class="box"><h3 style="margin-top:0">Linux — tailles réelles (menu, barre des tâches)</h3>')
        for cls in ("dark", "light"):
            a(f'<div class="panel {cls}" style="margin-bottom:8px">')
            for s in (64, 48, 32, 24, 16):
                a(img(desktop(c), s, "pix"))
            a(img(desktop(c, "dev"), 32, "pix"))
            a('</div>')
        a('<p class="note">Dernière icône de chaque bande : FluxerHooks Dev en 32 px.</p></div>')
        # couleurs + contrastes
        a('<div class="box"><h3 style="margin-top:0">Couleurs et contrastes</h3><div class="swatches">')
        seen = []
        for k, v in c["pal"].items():
            if v.startswith("#") and v not in seen and k not in ("shadow", "ring"):
                seen.append(v)
                a(f'<span class="sw"><i style="background:{v}"></i>{v}</span>')
        a('</div><table style="margin-top:10px">')
        for (label, r), (_, rd) in zip(contrast_rows(c, "pal"), contrast_rows(c, "dev")):
            edge = label.startswith("Silhouette")
            k, t = grade(r, edge)
            kd, td = grade(rd, edge)
            a(f'<tr><td>{html.escape(label)}</td><td class="r">{r:.1f}:1<span class="tag {k}">{t}</span></td>'
              f'<td class="r" title="Dev">Dev {rd:.1f}:1<span class="tag {kd}">{td}</span></td></tr>')
        a('</table></div>')
        # effets
        a('<div class="box"><h3 style="margin-top:0">Teintes et effets</h3><ul>')
        for e in c["effects"]:
            a(f'<li>{html.escape(e)}</li>')
        a('</ul></div>')
        # calques
        a('<div class="box" style="grid-column:1/-1"><h3 style="margin-top:0">Calques Android (grille 108 dp ; pointillés : zone sûre de 66 dp)</h3><div class="layers">')
        for w, label in (("bg", "Arrière-plan"), ("fg", "Premier plan"), ("mono", "Monochrome")):
            a(f'<figure>{img(layer(c, w), 120)}<figcaption class="note">{label}</figcaption></figure>')
        a('</div></div>')
        a('</div></section>')

    a('</main><footer>Généré par <code>design/icones/generate.py</code> — les SVG de chaque calque sont dans '
      '<code>design/icones/svg/</code>. Une fois une proposition choisie : icône adaptative Android (vecteurs + PNG pour '
      'Android 7), icône de la fenêtre et des paquets Linux, versions FluxerHooks et Dev.</footer></body></html>')
    return "".join(out)


def main():
    SVG_DIR.mkdir(parents=True, exist_ok=True)
    for c in CONCEPTS:
        for variant, suffix in (("pal", ""), ("dev", "-dev")):
            for w in ("bg", "fg"):
                p = uid()
                body = c["bg"](p, c[variant]) if w == "bg" else c["fg"](p, c[variant])
                (SVG_DIR / f'{c["key"]}{suffix}-{w}.svg').write_text(svg("0 0 108 108", body, 432))
            (SVG_DIR / f'{c["key"]}{suffix}-desktop.svg').write_text(desktop(c, variant).replace("<svg ", '<svg width="512" height="512" ', 1))
        (SVG_DIR / f'{c["key"]}-mono.svg').write_text(svg("0 0 108 108", f'<g style="color:#000">{c["mono"](uid())}</g>', 432))
    (OUT / "index.html").write_text(page())
    print(f"{len(CONCEPTS)} propositions → {OUT / 'index.html'}")


if __name__ == "__main__":
    main()
