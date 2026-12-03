#!/usr/bin/env bash
# Publie une nouvelle version de FluxerHooks sur GitHub Releases, là où l'app cherche ses mises à
# jour (gradle.properties → fluxerhooks.updateSource). Repris de DiscoAppHooks (scripts/release.sh),
# pour Android et Linux dans la même release :
#   FluxerHooks-<version>.apk                Android (signé avec la clé de la version Rust)
#   FluxerHooks-<version>-x86_64.AppImage    Linux, se remplace et se relance tout seul
#   fluxerhooks_<version deb>_amd64.deb      Linux, installé par apt (si dpkg-deb est présent)
#   SHA256SUMS.txt                           empreintes, vérifiées par l'app avant d'installer
#
#   1. Ajoute la nouvelle version en tête de core/data/changelog.json (seule source du numéro)
#   2. Commite et pousse
#   3. scripts/release.sh            (ou --dry-run pour seulement construire les fichiers et les notes)
#
# L'APK doit être signé avec la même clé que l'app installée, sinon Android refuse la mise à jour :
# propriétés FLUXERHOOKS_STORE_FILE, …_STORE_PASSWORD, …_KEY_ALIAS, …_KEY_PASSWORD (README).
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
has_key() {
  [ -n "${ORG_GRADLE_PROJECT_FLUXERHOOKS_STORE_FILE:-}" ] && return 0
  grep -qs '^FLUXERHOOKS_STORE_FILE=' "$ROOT/gradle.properties" "${GRADLE_USER_HOME:-$HOME/.gradle}/gradle.properties"
}

if [ $DRY -eq 0 ]; then
  has_key || { echo "Clé de signature absente (FLUXERHOOKS_STORE_FILE…) : l'APK serait signé avec la clé de debug et ne pourrait pas mettre à jour l'app." >&2; exit 1; }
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

# 1. Android : APK release signé (recompile aussi le cœur Rust pour arm64, armv7 et x86_64)
(cd "$ROOT" && ./gradlew :ui:androidApp:assembleRelease --console=plain -q)
cp "$ROOT/ui/androidApp/build/outputs/apk/release/androidApp-release.apk" "$DIST/FluxerHooks-$VERSION.apk"

# 2. Linux : image de l'app (jpackage), puis un vrai AppImage autour d'elle
(cd "$ROOT" && ./gradlew :ui:desktopApp:packageAppImage --console=plain -q)
APPDIR="$ROOT/build/release/AppDir"
rm -rf "$APPDIR"
mkdir -p "$APPDIR"
cp -a "$ROOT/ui/desktopApp/build/compose/binaries/main/app/fluxerhooks" "$APPDIR/fluxerhooks"
cp "$ROOT/ui/desktopApp/icons/fluxerhooks.png" "$APPDIR/fluxerhooks.png"
cat > "$APPDIR/fluxerhooks.desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=FluxerHooks
Comment=Éditeur de messages webhook pour Fluxer
Exec=fluxerhooks
Icon=fluxerhooks
Categories=Network;
Keywords=fluxer;webhook;discohook;
EOF
cat > "$APPDIR/AppRun" <<'EOF'
#!/bin/sh
HERE="$(dirname "$(readlink -f "$0")")"
exec "$HERE/fluxerhooks/bin/fluxerhooks" "$@"
EOF
chmod +x "$APPDIR/AppRun"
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
ARCH=x86_64 "$APPIMAGETOOL" --no-appstream "$APPDIR" "$DIST/FluxerHooks-$VERSION-x86_64.AppImage" >/dev/null

# 3. Linux : paquet .deb (jpackage a besoin de dpkg-deb et fakeroot)
if command -v dpkg-deb >/dev/null && command -v fakeroot >/dev/null; then
  (cd "$ROOT" && ./gradlew :ui:desktopApp:packageDeb --console=plain -q)
  cp "$ROOT"/ui/desktopApp/build/compose/binaries/main/deb/*.deb "$DIST/"
else
  echo "(dpkg-deb absent : pas de paquet .deb pour cette version)"
fi

# 4. Empreintes vérifiées par l'app après le téléchargement
(cd "$DIST" && sha256sum -- *.apk *.AppImage $(ls *.deb 2>/dev/null) > SHA256SUMS.txt)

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
          "- **Android** : `FluxerHooks-*.apk` (ou directement depuis l'app : Paramètres › À propos).",
          "- **Linux** : `FluxerHooks-*-x86_64.AppImage` (`chmod +x`, nécessite FUSE 2) ou le paquet `.deb` ; l'app se met ensuite à jour toute seule."]
open(sys.argv[2], "w").write("\n".join(lines) + "\n")
EOF2

echo "Fichiers : $DIST"
ls -lh "$DIST"
[ $DRY -eq 1 ] && { echo "(dry run : rien n'a été publié)"; exit 0; }

# 6. Étiquette + release GitHub : brouillon, envoi des fichiers, puis publication
git -C "$ROOT" tag -a "$VERSION" -m "FluxerHooks $VERSION"
git -C "$ROOT" push origin "$VERSION"
# Titre « FluxerHooks Beta 0.1 » pour « beta-0.1 » ; alpha / beta / rc sont des préversions
# (l'app lit la liste des releases, les préversions sont donc proposées aussi).
PRETTY=$(python3 -c "import re,sys;v=sys.argv[1];m=re.match(r'(?i)^(alpha|beta|rc)[-_.]?(.*)$',v);print(f'{m.group(1).capitalize()} {m.group(2)}' if m else v)" "$VERSION")
FLAG=--latest
echo "$VERSION" | grep -qiE 'alpha|beta|rc|pre' && FLAG=--prerelease
FILES=("$DIST"/*.apk "$DIST"/*.AppImage "$DIST"/SHA256SUMS.txt)
compgen -G "$DIST/*.deb" >/dev/null && FILES+=("$DIST"/*.deb)
gh release create "$VERSION" "${FILES[@]}" --repo "$REPO" --verify-tag --draft \
  --title "FluxerHooks $PRETTY${TITLE:+ — $TITLE}" --notes-file "$NOTES" $FLAG
gh release edit "$VERSION" --repo "$REPO" --draft=false
echo "Publié : les apps ouvertes proposeront la mise à jour dans les 30 secondes."
