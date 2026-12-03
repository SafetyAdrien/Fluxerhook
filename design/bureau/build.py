#!/usr/bin/env python3
"""
Maquette de la nouvelle interface bureau : prototype.html + ressources → index.html (un seul fichier).

    python3 design/bureau/build.py <dossier des icônes Phosphor> <dossier des images>

Icônes : SVG officiels de Phosphor (github.com/phosphor-icons/core, licence MIT), dossiers
regular/ et fill/ ; seuls les tracés (<path d="…"/>) sont repris.
"""
import base64
import json
import pathlib
import re
import sys

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[1]
PATH_ONLY = re.compile(r'^(?:<path d="[0-9A-Za-z.,\- ]+"/>)+$')


def data_uri(path, mime):
    return f"data:{mime};base64," + base64.b64encode(path.read_bytes()).decode()


def icons(folder, used):
    out, bad = {}, []
    for name in sorted(used):
        weight, _, base = name.rpartition(":")
        f = folder / ("fill" if weight == "fill" else "regular") / f"{base}.svg"
        if not f.is_file():
            bad.append(name)
            continue
        svg = f.read_text()
        inner = re.sub(r"^.*?<svg[^>]*>|</svg>\s*$", "", svg.strip(), flags=re.S).strip()
        if not PATH_ONLY.match(inner):
            bad.append(name + " (contenu inattendu)")
            continue
        out[name] = inner
    return out, bad


def main():
    phosphor, assets = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
    html = (HERE / "prototype.html").read_text()
    used = set(re.findall(r'data-i="([a-z0-9:-]+)"', html)) | set(re.findall(r"data-i=\"\$\{[^}]*\}\"", html))
    # icônes nommées dans les données JavaScript des paramètres
    used |= set(re.findall(r"\['[a-z]+','([a-z-]+)','", html))
    used = {u for u in used if not u.startswith("data-i")}
    ico, bad = icons(phosphor, used)
    if bad:
        raise SystemExit("icônes introuvables : " + ", ".join(bad))
    before = {f.stem.removeprefix("before-"): data_uri(f, "image/jpeg") for f in assets.glob("before-*.jpg")}
    appicons = {f.stem.removeprefix("icon-"): data_uri(f, "image/png") for f in assets.glob("icon-*.png")}
    font = base64.b64encode((ROOT / "ui/shared/src/commonMain/composeResources/font/radio_canada_big.ttf").read_bytes()).decode()
    rep = {
        "__FONT__": font,
        "__ICONS__": json.dumps(ico, ensure_ascii=False),
        "__BEFORE__": json.dumps(before),
        "__APPICONS__": json.dumps(appicons),
        "__APPICON__": appicons["default"],
    }
    for i in range(6):
        rep[f"__AV{i}__"] = data_uri(assets / f"avatar-{i}.png", "image/png")
    for k, v in rep.items():
        html = html.replace(k, v)
    left = sorted(set(re.findall(r"__[A-Z0-9]+__", html)))
    if left:
        raise SystemExit("à remplacer : " + ", ".join(left))
    out = HERE / "index.html"
    out.write_text(html)
    print(f"{out} — {len(ico)} icônes, {out.stat().st_size // 1024} Ko")


if __name__ == "__main__":
    main()
