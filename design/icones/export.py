#!/usr/bin/env python3
"""
Icônes de l'app (Paramètres › Icône de l'app), tirées des dessins de generate.py :

- Android : une icône adaptative par choix (mipmap-anydpi-v26/ic_app_<clé>.xml) faite de trois
  calques PNG (arrière-plan, premier plan, monochrome des icônes à thème) à chaque densité, plus
  l'icône classique d'Android 7 ; « Défaut » orange pour FluxerHooks Dev (src/debug et src/staging).
- Linux : icône de la fenêtre et du menu pour chaque choix (resources/appicons/<clé>.png), icônes des
  paquets (icons/fluxerhooks.png, icons/fluxerhooks-dev.png).

    python3 design/icones/export.py      (rsvg-convert est nécessaire)

La liste des choix doit rester celle de ui/shared/…/settings/AppIcons.kt et du manifeste Android.
"""
import pathlib
import subprocess
import tempfile

import generate as g

ROOT = pathlib.Path(__file__).resolve().parents[2]
ANDROID = ROOT / "ui" / "androidApp" / "src"
DESKTOP = ROOT / "ui" / "desktopApp"
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}

C = {c["key"]: c for c in g.CONCEPTS}
COOKIE = C["cookie"]

# (clé, dessin, palette) — même ordre que AppIcons.kt
ICONS = [
    ("default", COOKIE, COOKIE["pal"]),
    ("sombre", COOKIE, {"bg1": "#2A2B36", "bg2": "#121318", "c1": "#6A64F6", "c2": "#3D37CC", "shadow": "#000000", "glyph": "#FFFFFF"}),
    ("violet", COOKIE, {"bg1": "#6A64F6", "bg2": "#3631C2", "c1": "#FFFFFF", "c2": "#DCD9FF", "shadow": "#16107A", "glyph": "#3D37CC"}),
    ("menthe", COOKIE, {"bg1": "#EEFBF5", "bg2": "#C6EEDA", "c1": "#14A877", "c2": "#0B7A57", "glyph": "#FFFFFF"}),
    ("rose", COOKIE, {"bg1": "#FFF0F7", "bg2": "#FFD3E8", "c1": "#E0479A", "c2": "#B0236F", "glyph": "#FFFFFF"}),
    ("bulle", C["bulle"], C["bulle"]["pal"]),
    ("embed", C["embed"], C["embed"]["pal"]),
    ("envoi", C["envoi"], C["envoi"]["pal"]),
    ("lettre", C["lettre"], C["lettre"]["pal"]),
    ("noeuds", C["noeuds"], C["noeuds"]["pal"]),
    ("verre", C["verre"], C["verre"]["pal"]),
]
DEV_DEFAULT = ("default", COOKIE, COOKIE["dev"])


def render(svg_text, size, out):
    """PNG, ou WebP sans perte (40 % plus léger, mêmes pixels) quand `out` finit par .webp."""
    out.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile("w", suffix=".svg", delete=False) as f:
        f.write(svg_text)
    png = out.with_suffix(".png") if out.suffix == ".webp" else out
    subprocess.run(["rsvg-convert", "-w", str(size), "-h", str(size), f.name, "-o", str(png)], check=True)
    pathlib.Path(f.name).unlink()
    if out.suffix == ".webp":
        subprocess.run(["magick", str(png), "-define", "webp:lossless=true", "-define", "webp:method=6", str(out)], check=True)
        png.unlink()


def layers(concept, pal):
    p = g.uid()
    bg = g.svg("0 0 108 108", concept["bg"](p + "b", pal))
    fg = g.svg("0 0 108 108", concept["fg"](p + "f", pal))
    mono = g.svg("0 0 108 108", f'<g style="color:#FFFFFF">{concept["mono"](p + "m")}</g>')
    return bg, fg, mono


def legacy(concept, pal):
    """Icône d'Android 7 (sans calques) : la même que celle du bureau."""
    return g.desktop(dict(concept, pal=pal))


ADAPTIVE = """<?xml version="1.0" encoding="utf-8"?>
<!-- Généré par design/icones/export.py -->
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@mipmap/ic_app_{key}_bg" />
    <foreground android:drawable="@mipmap/ic_app_{key}_fg" />
    <monochrome android:drawable="@mipmap/ic_app_{key}_mono" />
</adaptive-icon>
"""


def android(res, entries, xml=True):
    # anciens fichiers (PNG ou WebP) : deux formats du même nom feraient échouer la compilation
    for old in res.glob("mipmap-*/ic_app_*"):
        if old.suffix in (".png", ".webp"):
            old.unlink()
    for key, concept, pal in entries:
        bg, fg, mono = layers(concept, pal)
        icon = legacy(concept, pal)
        for dpi, d in DENSITIES.items():
            folder = res / f"mipmap-{dpi}"
            render(bg, round(108 * d), folder / f"ic_app_{key}_bg.webp")
            render(fg, round(108 * d), folder / f"ic_app_{key}_fg.webp")
            render(mono, round(108 * d), folder / f"ic_app_{key}_mono.webp")
            render(icon, round(48 * d), folder / f"ic_app_{key}.webp")
        if xml:
            out = res / "mipmap-anydpi-v26" / f"ic_app_{key}.xml"
            out.parent.mkdir(parents=True, exist_ok=True)
            out.write_text(ADAPTIVE.format(key=key))


def main():
    android(ANDROID / "main" / "res", ICONS)
    # FluxerHooks Dev : « Défaut » orange (les calques remplacent ceux de main, même nom)
    for build_type in ("debug", "staging"):
        android(ANDROID / build_type / "res", [DEV_DEFAULT], xml=False)
    for key, concept, pal in ICONS:
        render(legacy(concept, pal), 256, DESKTOP / "src" / "main" / "resources" / "appicons" / f"{key}.png")
    render(legacy(*DEV_DEFAULT[1:]), 256, DESKTOP / "src" / "main" / "resources" / "appicons" / "default-dev.png")
    render(legacy(COOKIE, COOKIE["pal"]), 512, DESKTOP / "icons" / "fluxerhooks.png")
    render(legacy(COOKIE, COOKIE["dev"]), 512, DESKTOP / "icons" / "fluxerhooks-dev.png")
    print(f"{len(ICONS)} icônes exportées")


if __name__ == "__main__":
    main()
