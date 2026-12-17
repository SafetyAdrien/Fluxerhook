#!/usr/bin/env bash
# Publie une nouvelle version de FluxerHooks sur GitHub Releases, là où l'app cherche ses mises à
# jour (gradle.properties → fluxerhooks.updateSource). Repris de DiscoAppHooks (scripts/release.sh),
# pour Android et Linux dans la même release :
#   FluxerHooks-<version>.apk                Android, app FluxerHooks (app.fluxerhook, clé de la version Rust)
#   FluxerHooks-Dev-<version>.apk            Android, app FluxerHooks Dev (app.fluxerhooks.dev, clé Dev)
#   FluxerHooks-<version>-x86_64.AppImage    Linux, se remplace et se relance tout seul
#   FluxerHooks-Dev-<version>-x86_64.AppImage  Linux, FluxerHooks Dev (même app, canal Dev, données à part)
#   fluxerhooks_<version deb>_amd64.deb      Linux, installé par apt (si dpkg-deb est présent)
#   SHA256SUMS.txt                           empreintes, vérifiées par l'app avant d'installer
#   SHA256SUMS.txt.sig                       leur signature Ed25519 (clé ~/.config/fluxerhooks/release-signing.key)
#
#   1. Ajoute la nouvelle version en tête de core/data/changelog.json (seule source du numéro)
#   2. Commite et pousse
#   3. scripts/release.sh            (ou --dry-run pour seulement construire les fichiers et les notes)
#
# Chaque APK doit être signé avec la même clé que l'app installée, sinon Android refuse la mise à jour :
# propriétés FLUXERHOOKS_STORE_FILE, …_STORE_PASSWORD, …_KEY_ALIAS, …_KEY_PASSWORD (FluxerHooks) et
# FLUXERHOOKS_DEV_STORE_FILE, … (FluxerHooks Dev), voir le README.
# La release est créée en brouillon, ses fichiers envoyés, puis elle est publiée d'un coup : l'app ne
# voit jamais une version à moitié envoyée.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DRY=0
[ "${1:-}" = "--dry-run" ] && DRY=1

CHANGELOG="$ROOT/core/data/changelog.json"
VERSION=$(python3 -c "import json,sys;print(json.load(open(sys.argv[1]))['versions'][0]['version'])" "$CHANGELOG")
TITLE=$(python3 -c "import json,sys;print(json.load(open(sys.argv[1]))['versions'][0].get('title',''))" "$CHANGELOG")
REPO=$(sed -n 's/^fluxerhooks.updateSource=//p' "$ROOT/gradle.properties" | tr -d '[:space:]')
DIST="$ROOT/build/release/$VERSION"
NOTES="$DIST/notes.md"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk}"

echo "== FluxerHooks $VERSION ($REPO) =="
[ -n "$REPO" ] || { echo "fluxerhooks.updateSource est vide dans gradle.properties." >&2; exit 1; }

# Clé de signature de la version Rust : toujours la même, sinon Android refuse d'installer par-dessus.
has_key() { # $1 : FLUXERHOOKS_STORE_FILE ou FLUXERHOOKS_DEV_STORE_FILE
  local env="ORG_GRADLE_PROJECT_$1"
  [ -n "${!env:-}" ] && return 0
  grep -qs "^$1=" "$ROOT/gradle.properties" "${GRADLE_USER_HOME:-$HOME/.gradle}/gradle.properties"
}

if [ $DRY -eq 0 ]; then
  has_key FLUXERHOOKS_STORE_FILE || { echo "Clé de signature absente (FLUXERHOOKS_STORE_FILE…) : l'APK serait signé avec la clé de debug et ne pourrait pas mettre à jour l'app." >&2; exit 1; }
  has_key FLUXERHOOKS_DEV_STORE_FILE || { echo "Clé de l'app Dev absente (FLUXERHOOKS_DEV_STORE_FILE…) : l'APK Dev ne pourrait pas mettre à jour FluxerHooks Dev." >&2; exit 1; }
  if gh release view "$VERSION" --repo "$REPO" >/dev/null 2>&1; then
    echo "La release $VERSION existe déjà : ajoute une nouvelle version en tête de core/data/changelog.json." >&2
    exit 1
  fi
  if [ -n "$(git -C "$ROOT" status --porcelain)" ]; then
    echo "Des modifications ne sont pas commitées : commite et pousse d'abord." >&2
    exit 1
  fi
  git -C "$ROOT" remote get-url origin >/dev/null 2>&1 || {
    echo "Aucun dépôt distant « origin » : ajoute https://github.com/$REPO et pousse ta branche d'abord." >&2
    exit 1
  }
  git -C "$ROOT" fetch -q origin
  [ -n "$(git -C "$ROOT" branch -r --contains HEAD)" ] || { echo "Le commit courant n'est pas poussé : pousse-le d'abord." >&2; exit 1; }
fi

rm -rf "$DIST"
mkdir -p "$DIST"

# 1. Android : APK de FluxerHooks (release) et de FluxerHooks Dev (staging : mêmes réglages, identifiant
#    et clé de l'app Dev) ; recompile aussi le cœur Rust pour arm64, armv7 et x86_64
(cd "$ROOT" && ./gradlew :ui:androidApp:assembleRelease :ui:androidApp:assembleStaging --console=plain -q)
cp "$ROOT/ui/androidApp/build/outputs/apk/release/androidApp-release.apk" "$DIST/FluxerHooks-$VERSION.apk"
cp "$ROOT/ui/androidApp/build/outputs/apk/staging/androidApp-staging.apk" "$DIST/FluxerHooks-Dev-$VERSION.apk"
# Identifiants vérifiés : un APK sous le mauvais identifiant deviendrait une autre app sur le téléphone.
AAPT2=$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/aapt2 2>/dev/null | sort -V | tail -1 || true)
if [ -n "$AAPT2" ]; then
  for pair in "FluxerHooks-$VERSION.apk:app.fluxerhook" "FluxerHooks-Dev-$VERSION.apk:app.fluxerhooks.dev"; do
    id=$("$AAPT2" dump packagename "$DIST/${pair%%:*}" 2>/dev/null || true)
    [ "$id" = "${pair##*:}" ] || { echo "${pair%%:*} : identifiant « $id » au lieu de ${pair##*:}." >&2; exit 1; }
  done
fi

# 2. Linux : image de l'app (jpackage), puis deux AppImage autour d'elle : FluxerHooks et
#    FluxerHooks Dev (même app ; son lanceur pose FLUXERHOOKS_CHANNEL=dev : données, fenêtre et
#    mises à jour à part)
(cd "$ROOT" && ./gradlew :ui:desktopApp:packageAppImage --console=plain -q)
APPIMAGETOOL="$(command -v appimagetool || true)"
if [ -z "$APPIMAGETOOL" ]; then
  APPIMAGETOOL="${XDG_CACHE_HOME:-$HOME/.cache}/fluxerhooks-release/appimagetool-x86_64.AppImage"
  if [ ! -x "$APPIMAGETOOL" ]; then
    echo "Téléchargement d'appimagetool…"
    mkdir -p "$(dirname "$APPIMAGETOOL")"
    curl -fsSL -o "$APPIMAGETOOL" https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-x86_64.AppImage
    chmod +x "$APPIMAGETOOL"
  fi
fi
make_appimage() { # $1 : identifiant (fluxerhooks / fluxerhooks-dev), $2 : nom affiché, $3 : canal, $4 : fichier
  local appdir="$ROOT/build/release/AppDir-$1"
  rm -rf "$appdir"
  mkdir -p "$appdir"
  cp -a "$ROOT/ui/desktopApp/build/compose/binaries/main/app/fluxerhooks" "$appdir/fluxerhooks"
  cp "$ROOT/ui/desktopApp/icons/$1.png" "$appdir/$1.png"  # fluxerhooks.png / fluxerhooks-dev.png
  printf '%s\n' "[Desktop Entry]" "Type=Application" "Name=$2" "Comment=Éditeur de messages webhook pour Fluxer" \
    "Exec=fluxerhooks" "Icon=$1" "Categories=Network;" "Keywords=fluxer;webhook;discohook;" > "$appdir/$1.desktop"
  {
    echo '#!/bin/sh'
    echo 'HERE="$(dirname "$(readlink -f "$0")")"'
    [ -n "$3" ] && echo "export FLUXERHOOKS_CHANNEL=$3"
    echo 'exec "$HERE/fluxerhooks/bin/fluxerhooks" "$@"'
  } > "$appdir/AppRun"
  chmod +x "$appdir/AppRun"
  ARCH=x86_64 "$APPIMAGETOOL" --no-appstream "$appdir" "$DIST/$4" >/dev/null
}
make_appimage fluxerhooks "FluxerHooks" "" "FluxerHooks-$VERSION-x86_64.AppImage"
make_appimage fluxerhooks-dev "FluxerHooks Dev" dev "FluxerHooks-Dev-$VERSION-x86_64.AppImage"

# 3. Linux : paquet .deb (jpackage a besoin de dpkg-deb et fakeroot)
if command -v dpkg-deb >/dev/null && command -v fakeroot >/dev/null; then
  (cd "$ROOT" && ./gradlew :ui:desktopApp:packageDeb --console=plain -q)
  cp "$ROOT"/ui/desktopApp/build/compose/binaries/main/deb/*.deb "$DIST/"
else
  echo "(dpkg-deb absent : pas de paquet .deb pour cette version)"
fi

# 4. Empreintes vérifiées par l'app après le téléchargement
(cd "$DIST" && sha256sum -- *.apk *.AppImage $(ls *.deb 2>/dev/null) > SHA256SUMS.txt)
# …signées (Ed25519) : sans signature valide, l'app refuse la mise à jour.
SIGNING_KEY="${FLUXERHOOKS_SIGNING_KEY:-$HOME/.config/fluxerhooks/release-signing.key}"
if [ ! -f "$SIGNING_KEY" ]; then
  echo "Clé de signature introuvable ($SIGNING_KEY) : publication annulée." >&2
  exit 1
fi
(cd "$ROOT" && cargo run -q -p fluxerhooks-core --example release_sign -- sign "$SIGNING_KEY" "$DIST/SHA256SUMS.txt")

# 5. Notes de version façon release GitHub, tirées du journal :
#    Quoi de neuf / Changements détaillés (Ajouts, Modifications, Corrections) / Contributeurs —
#    la même mise en page que la feuille « Nouveautés » de l'app.
SHA=$(git -C "$ROOT" rev-parse HEAD 2>/dev/null || echo "")
python3 - "$CHANGELOG" "$NOTES" "$REPO" "$SHA" <<'EOF2'
import json, sys
entry = json.load(open(sys.argv[1]))["versions"][0]
repo, sha = sys.argv[3], sys.argv[4]
authors = entry.get("authors") or [repo.split("/")[0] if "/" in repo else "FluxerHooks"]
by = authors[0]
user = lambda u: f"[@{u}](https://github.com/{u})"
def subject(t):
    cut = min([i for i in (t.find(c) for c in ":;.(") if i >= 0], default=-1)
    s = (t[:cut] if 12 <= cut <= 90 else t).strip().rstrip(", ")
    return s[0].lower() + s[1:] if len(s) > 1 and s[1].islower() else s
commit = f" ([{sha[:7]}](https://github.com/{repo}/commit/{sha}))" if sha and repo else ""
lines = ["## Quoi de neuf"]
lines += [f"- {c['text'].rstrip('.')}, par {user(by)}" for c in entry["changes"]]
lines += ["", "## Changements détaillés"]
for name, kinds in [("Ajouts", {"feature"}), ("Modifications", {"change", "visual", "technical"}), ("Corrections", {"fix"})]:
    items = [c for c in entry["changes"] if c["kind"] in kinds]
    if items:
        lines += [f"### {name}", *[f"- {subject(c['text'])} ({user(by)}){commit}" for c in items], ""]
lines += ["### Contributeurs"]
lines += [f'- <a href="https://github.com/{a}"><img src="https://github.com/{a}.png?size=40" width="20" height="20"></a> {a}' for a in authors]
lines += ["", "### Installation",
          "- **Android** : `FluxerHooks-<version>.apk` pour FluxerHooks, `FluxerHooks-Dev-<version>.apk` pour FluxerHooks Dev (ou directement depuis l'app : Paramètres › À propos).",
          "- **Linux** : `FluxerHooks-<version>-x86_64.AppImage`, ou `FluxerHooks-Dev-<version>-x86_64.AppImage` pour FluxerHooks Dev (`chmod +x`, nécessite FUSE), ou le paquet `.deb` ; l'app se met ensuite à jour toute seule."]
open(sys.argv[2], "w").write("\n".join(lines) + "\n")
EOF2

echo "Fichiers : $DIST"
ls -lh "$DIST"
[ $DRY -eq 1 ] && { echo "(dry run : rien n'a été publié)"; exit 0; }

# 6. Étiquette + release GitHub : publiée dès le premier fichier, les autres suivent
git -C "$ROOT" tag -a "$VERSION" -m "FluxerHooks $VERSION"
git -C "$ROOT" push origin "$VERSION"
# Titre « FluxerHooks Beta 0.1 » pour « beta-0.1 » ; alpha / beta / rc sont des préversions
# (l'app lit la liste des releases, les préversions sont donc proposées aussi).
PRETTY=$(python3 -c "import re,sys;v=sys.argv[1];m=re.match(r'(?i)^(alpha|beta|rc)[-_.]?(.*)$',v);print(f'{m.group(1).capitalize()} {m.group(2)}' if m else v)" "$VERSION")
FLAG=--latest
echo "$VERSION" | grep -qiE 'alpha|beta|rc|pre' && FLAG=--prerelease
# Publication tout de suite, avec le premier fichier : une release FluxerHooks pèse ~300 Mo, et
# l'attendre en brouillon retardait la mise à jour de toutes les apps. Les empreintes et leur
# signature d'abord (elles couvrent tous les fichiers, calculées avant), puis le premier fichier ;
# une app dont le fichier n'est pas encore là réessaie au sondage suivant (UpdateModel.fetchUpdate).
gh release create "$VERSION" "$DIST"/SHA256SUMS.txt "$DIST"/SHA256SUMS.txt.sig "$DIST/FluxerHooks-$VERSION.apk" \
  --repo "$REPO" --verify-tag --title "FluxerHooks $PRETTY${TITLE:+ — $TITLE}" --notes-file "$NOTES" $FLAG
echo "Publié : les apps ouvertes voient la version dans les 10 secondes ; envoi des autres fichiers…"
# Puis du plus léger au plus lourd ; l'APK FluxerHooks reste avant l'APK Dev (ordre lu par les
# toutes premières versions).
gh release upload "$VERSION" "$DIST/FluxerHooks-Dev-$VERSION.apk" --repo "$REPO"
gh release upload "$VERSION" "$DIST/FluxerHooks-Dev-$VERSION-x86_64.AppImage" --repo "$REPO"
gh release upload "$VERSION" "$DIST/FluxerHooks-$VERSION-x86_64.AppImage" --repo "$REPO"
if compgen -G "$DIST/*.deb" >/dev/null; then gh release upload "$VERSION" "$DIST"/*.deb --repo "$REPO"; fi
echo "Tous les fichiers sont en ligne."
