# FluxerHooks

Éditeur de messages webhook pour **Fluxer** (embeds, threads, posts de forum, automatisations,
systèmes du bot, appareils liés), réuni en **un seul projet** pour Android et Linux.

Il remplace les deux anciennes apps, qui avaient les mêmes fonctionnalités et le même code JavaScript :
FluxerHooks Mobile (Expo / React Native) et FluxerHooks Desktop (Electron).

## Architecture

```
core/            Rust : toute la logique, commune aux deux plateformes
bridge/          Rust : pont UniFFI (libfluxerhooks.so) exposé à Kotlin
ui/shared/       Compose Multiplatform : écrans communs + accès au cœur (bindings générés)
ui/desktopApp/   app Linux (fenêtre, paquets .deb / AppImage)
ui/androidApp/   app Android (app.fluxerhook) : Keystore, service du bot, WorkManager, mises à jour
tools/           génération des bindings, vecteurs de compatibilité
```

Le cœur est exposé à Kotlin par **UniFFI** (JNI sur Android, JNA sur la JVM du bureau).
Pourquoi ce découpage : plus de Chromium (Electron) ni de pont JavaScript (React Native), une
seule implémentation de chaque fonction au lieu de deux (le solveur ALTCHA et le moteur du bot
existaient en JavaScript **et** en Kotlin), et une mémoire maîtrisée par Rust.

## Le cœur (`core/`)

| Module | Rôle |
|---|---|
| `model` | Données (messages, embeds, sauvegardes, modèles, automatisations, systèmes du bot, paramètres), JSON identique à l'ancienne app |
| `parse`, `limits`, `factory` | URL de webhook, liens de messages, couleurs, limites Fluxer, création / copie |
| `payload` | Corps envoyés à Fluxer, import / export (format FluxerHooks et Discohook) |
| `crypto` | AES-256-GCM des appareils liés, transfert des comptes protégé par mot de passe |
| `backup` | Backup complet (« Transfert vers une autre plateforme »), qui sert aussi de migration |
| `altcha` | CAPTCHA de connexion, sur tous les cœurs |
| `automation` | Programmation, variables, choix de l'appareil qui envoie |
| `bot_engine` | Rôles par réaction, bienvenue, départ |
| `api` | Client Fluxer : webhooks, envoi direct par le bot, compte, connexion (CAPTCHA, double authentification), sessions |
| `net` | TLS commun (rustls + ring), clients HTTP, filtre des adresses locales |
| `linked_images` | Images d'embed par lien téléchargées et jointes au message |
| `gateway`, `bot_runtime` | Bot en ligne (WebSocket), et exécution de ses systèmes |
| `storage`, `secrets` | Base SQLite (révisions, heures de modification, notifications), secrets fournis par la plateforme |
| `sync` | Protocole de liaison v1 : entrées et empreintes, liaison par code, synchro, serveur et client du réseau local |
| `update` | Journal des modifications embarqué, versions, flux des releases, téléchargement vérifié, remplacement de l'AppImage |
| `season` | Thèmes saisonniers (hiver : 1er décembre – 15 janvier) |

### Compatibilité avec l'ancienne app

Les formats restent ceux de l'ancienne app, pour que les deux cohabitent pendant la transition
(appareils liés entre ancienne et nouvelle version) et pour migrer sans perte via le backup.
`core/tests/compat.rs` le vérifie avec des vecteurs **produits par le code JavaScript d'origine** :

```bash
node tools/compat/gen-vectors.mjs   # régénère core/tests/fixtures/compat.json (Node 22.18+)
cargo test                          # tests unitaires + compatibilité
```

### Défauts de l'ancienne app corrigés dès la conception

- Automatisations envoyées en double par deux appareils liés, et modifications perdues pendant
  un envoi (`automation::should_run`, `automation::apply_run`).
- Pseudo contenant `{server}` remplacé dans le message de bienvenue (remplacement en une passe).
- Transfert des comptes : 600 000 itérations PBKDF2 (au lieu de 120 000), fichiers hostiles refusés.
- Un réglage illisible ne fait plus perdre tous les paramètres ; les champs inconnus sont conservés.
- Erreurs renvoyées comme codes, traduites par l'interface (elles n'étaient qu'en français).
- Synchro : une entrée reçue n'est appliquée que si elle est plus récente que la donnée locale
  (deux modifications simultanées ne s'écrasent plus à l'envers) ; un message rejoué est refusé.
- Une écriture faite à partir de données périmées est refusée (`Store::set_if_rev`) au lieu
  d'écraser ce qu'un appareil lié vient d'envoyer.
- Instance auto-hébergée injoignable : erreur explicite, plus de repli silencieux sur fluxer.app
  (qui recevait alors les identifiants de l'instance privée).
- Images d'embed : adresses publiques seulement (redirections et DNS compris), taille vérifiée
  pendant le téléchargement.
- Gateway du bot : reprise de session, connexions mortes détectées, op 7 / 9, arrêt sur les codes
  définitifs, attente croissante ; serveurs comptés sans doublon.
- Réseau local : seules des adresses IP privées sont jointes (`10.example.com` était accepté),
  connexions simultanées limitées sur le serveur local.
- Bureau sans trousseau : les tokens restent en mémoire au lieu d'être écrits en base64.

## Feuille de route

1. **Fondations du cœur** : modèles, messages, crypto, backup, ALTCHA, automatisations, bot, modèle de synchro. ✅
2. **Réseau et stockage** : client API, gateway du bot, stockage SQLite, liaison, synchro et
   connexion en direct entre appareils liés, exécution des automatisations. ✅
3. **Pont et coques** : pont UniFFI et projet Gradle ✅ (testés de Kotlin à Rust) ; app Linux ✅
   (tokens dans le trousseau du bureau) ; app Android ✅ (Keystore, vérifiée sur émulateur API 35).
   Service du bot au premier plan et automatisations (WorkManager) sur Android ✅.
   Écrans : éditeur (destinations, messages, embeds, champs, envoi, modification) et bot ✅ ;
   reste l'aperçu, les mentions, fichiers, threads/forums, Données, compte, paramètres, appareils, langues.
4. **Migration et CI** : import des données de l'ancienne app, APK et paquet Linux.
5. **Interfaces** : disposition de DiscoAppHooks, apparence de la vraie interface de Fluxer (voir ci-dessous).

## Interface

Les écrans reprennent **strictement la disposition de DiscoAppHooks** (en-tête à grand titre et
actions rondes, barre d'onglets flottante, bulle d'aperçu, boîtes repliables imbriquées, menus en
feuille) avec **l'apparence de Fluxer**, relevée dans son code source (`fluxer_app`) :
couleurs de `ThemeVariableManifest.ts` (thèmes sombre et clair), coins arrondis 4 à 16 dp,
police Radio Canada Big (OFL, `ui/shared/FONT-OFL.txt`), icônes Phosphor, boutons et embeds
d'après `Button.module.css` et `ChannelEmbed.module.css`.

Fait :
- thème, widgets (`Widgets.kt`), coque de l'app ;
- éditeur sur le **moteur de document** repris de DiscoAppHooks dans le cœur Rust (`core/src/document.rs` :
  chemins JSON Pointer, annuler / rétablir avec frappe regroupée, glisser-déposer, validation aux limites
  de Fluxer), champs avec **markdown en direct** ;
- **aperçu** (`PreviewPane.kt`) : embeds (coins 8 dp, barre, champs en grille, images en mosaïque) ;
- **markdown de Fluxer à l'identique** : l'analyseur Rust de Fluxer lui-même
  (`vendor/fluxer_markdown_parser`, copie non modifiée), entouré du même traitement que l'app web
  (`core/src/fluxer_md.rs` : contexte d'émojis depuis `vendor/fluxer_emoji_data/emojis.json`, nettoyage
  des liens anti-hameçonnage, fusion des textes, `flattenAST`, émojis en grand), avec les mêmes options
  selon l'emplacement (contenu ; titre et nom de champ en ligne ; description et valeur sans tableaux).
  Le rendu (`Markdown.kt`) reprend les moteurs de rendu de Fluxer et `Markup.module.css` : titres h1 à h6,
  sous-texte, citations, listes (puces et numéros imbriqués), blocs de code, alertes `> [!NOTE]`,
  tableaux, divulgâchages, mentions, commandes, horodatages, émojis Twemoji (`fluxerstatic.com`) et
  du serveur ;
- dans l'éditeur, les champs mettent le markdown en forme en gardant les marqueurs visibles, atténués
  (`core/src/markdown.rs`, `highlight`) ;
- **sélecteur de couleur** (`ColorPicker.kt`, conversions dans `core/src/color.rs`) : carré, teinte,
  opacité, HEX / RGB / HSL / HSB / CSS, favoris et récentes (gardés dans les paramètres), couleurs de Fluxer ;
- **date et heure** des horodatages d'embed (`DateTimePicker.kt`) ;
- **dialogues** (`editor/Dialogs.kt`) : importer (remplacer ou ajouter à la suite), exporter, JSON de
  chaque message / embed / champ, renommer un message, charger un message envoyé (ou le supprimer
  sur Fluxer) ; **feuille d'envoi** avec résultat par destination et liaison pour modifier ensuite ;
- **outils d'écriture** (`editor/RichSheets.kt`) : fichiers joints (copiés par le cœur dans les données
  de l'app, spoiler), mentions (rôles et salons du serveur lus avec le bot ou le compte, saisie par ID),
  émojis (catalogue et recherche de Fluxer en Twemoji, émojis du serveur et ceux des messages) ;
- `./gradlew :ui:shared:jvmTest` dessine l'aperçu et les écrans hors écran dans `ui/shared/build/previews/`.

- **onglet « Vous »** (`profile/`) : profil du compte Fluxer (connexion par mot de passe et code de
  double authentification, plusieurs comptes avec changement rapide, déconnexion), sauvegardes de
  l'éditeur (`core/src/library.rs`, format de l'ancienne app), serveurs ; vue du bot (token vérifié,
  en ligne / hors ligne, statut et statut personnalisé, serveurs) — session dans `core/src/session.rs` ;
- **paramètres** (`settings/`) : thèmes Sombre, Clair, Noir AMOLED (« Coal » de Fluxer), Fluxer Indigo,
  Minuit, Système — calculés avec le système de couleurs de Fluxer —, couleur d'accent, zoom et taille
  du texte, aperçu, éditeur, appareils liés (code d'appairage), instance, sauvegarde complète.

- **automatisations** (« Vous » › Planifiés, `core/src/templates.rs`) : une fois, intervalle, jour,
  semaine ; activation, lancement immédiat, historique des envois ;
- **modèles** (menu de l'éditeur) : les 8 modèles intégrés de l'ancienne app et ceux de l'utilisateur ;
- **systèmes du bot** (vue du bot › Systèmes, `core/src/bot_systems.rs`) : rôles par réaction (publication
  du message ou reprise d'un message existant, réactions ajoutées), bienvenue, départ ;
- **historique d'édition** (menu de l'éditeur) : chaque étape horodatée, restaurable d'un toucher ;
- **fond d'écran** (flou, assombrissement, voile, conteneurs translucides) et **couleurs de l'interface**
  (variables « essentielles » de l'ancienne app, mêmes noms).

- **10 langues** (français, anglais, espagnol, allemand, italien, portugais du Brésil, néerlandais,
  polonais, russe, japonais) : les dictionnaires de l'ancienne app (`core/i18n/*.json`, textes français
  comme clés, repli en français) complétés pour les nouveaux écrans ; les widgets de base traduisent
  leurs libellés, les autres textes passent par `tr()` (`I18n.kt`). Dates, heures relatives et
  variables des automatisations suivent la langue choisie (Paramètres › Langue).

Non repris : les sélecteurs CSS par composant de l'ancienne app (sans
équivalent en Compose ; les feuilles enregistrées sont conservées) et les branches de l'historique.

## Mises à jour

Système repris de DiscoAppHooks (cœur `core/src/update.rs`, interface `ui/shared/…/updates/`), pour
Android et Linux :

- **Une seule source du numéro de version** : la première entrée de `core/data/changelog.json`, embarqué
  dans l'app. Gradle la lit pour l'APK (`versionName`, `versionCode` = `(maj*10000 + min*100 + corr)*10 + étape`,
  `beta-0.1` → 1001, au-dessus des 18 de l'ancienne app), pour le paquet Linux (`0.1.0`, `.deb` `0.1.0~beta`)
  et pour `BuildInfo.kt` (généré : version, source, dépôt, commit).
- **Source** : `fluxerhooks.updateSource` dans `gradle.properties` (`owner/repo` des releases GitHub, ou URL
  d'un manifeste) : `SafetyAdrien/Fluxerhook`. Les étiquettes de l'ancienne app (`mobile-b0.0.N`,
  `desktop-b0.0.N`) ne sont jamais proposées.
- **Vérification en direct** : au démarrage puis toutes les 30 secondes tant que l'app est à l'écran
  (Android : entre `onStart` et `onStop` ; bureau : fenêtre non réduite), par le flux Atom de GitHub
  (sans cache ni limite d'appels) ; la release complète n'est demandée qu'à l'apparition d'une nouvelle
  étiquette (repli : vérification complète toutes les 10 minutes). Réglage « Vérifier automatiquement ».
- **Popup** « Mise à jour disponible » en haut de l'écran, une fois par version (glisser vers le haut ou ✕ :
  plus annoncée), qui mène à Paramètres › À propos : carte de la version (notes, taille), téléchargement
  avec progression, installation. Une release dont le fichier de la plateforme est encore en cours d'envoi
  est redemandée au sondage suivant.
- **Téléchargement vérifié** : taille annoncée et empreinte SHA-256 de `SHA256SUMS.txt` contrôlées par le
  cœur avant l'installation (fichier partiel supprimé sinon).
- **Installation** : Android → installateur du système (`REQUEST_INSTALL_PACKAGES`, `FileProvider`) ;
  AppImage (`$APPIMAGE`) → fichier remplacé sur place (renommage atomique, même chemin) puis relance ;
  `.deb` (lanceur dans `/opt`) → `pkexec apt-get install` puis relance, ou l'installateur du bureau ;
  lancée depuis les sources → page de la version.
- **Deux canaux** dans chaque release : FluxerHooks (`FluxerHooks-<version>.apk`,
  `FluxerHooks-<version>-x86_64.AppImage`) et FluxerHooks Dev, future Canary (`FluxerHooks-Dev-<version>.apk`,
  `FluxerHooks-Dev-<version>-x86_64.AppImage`). Chaque app ne prend que le sien (`UpdateAsset.APK` /
  `APK_DEV`, `APP_IMAGE` / `APP_IMAGE_DEV`) ; les fichiers Dev sont envoyés en dernier.
- **FluxerHooks Dev sur Linux** : même app, lancée avec `FLUXERHOOKS_CHANNEL=dev` par le lanceur de son
  AppImage : données dans `~/.local/share/fluxerhooks-dev`, cache dans `~/.cache/fluxerhooks-dev`, fenêtre
  « FluxerHooks Dev ». Installée dans `~/.local/bin/FluxerHooks-Dev-x86_64.AppImage` (nom fixe : la mise à
  jour remplace le fichier sur place), entrée de menu `~/.local/share/applications/fluxerhooks-dev.desktop`.
- **Nouveautés** : après une mise à jour, les notes des versions installées s'affichent une fois, comme une
  release GitHub (Quoi de neuf, Changements détaillés, Contributeurs) ; journal complet dans À propos,
  lien « Nouveautés » dans le pied de page de l'éditeur et des paramètres.
- État propre à l'appareil (dernière version vue, popup fermée) hors des paramètres synchronisés.

### Publier une version

1. Ajouter la version en tête de `core/data/changelog.json` (`feature`, `visual`, `change`, `fix`, `technical`).
2. Commiter et pousser.
3. `scripts/release.sh` (ou `--dry-run` pour seulement construire dans `build/release/<version>/`) : APK
   signé, AppImage (outil `appimagetool`, téléchargé au premier usage s'il manque), `.deb` si `dpkg-deb`
   est installé, `SHA256SUMS.txt`, notes de version tirées du journal ; release créée en brouillon,
   fichiers envoyés, puis publiée d'un coup (préversion pour alpha / beta / rc).

## Interface de bureau (Linux)

Validée sur la maquette `design/bureau/index.html` (regénérée par `design/bureau/build.py`). Android garde
l'interface du téléphone : tout ce qui est propre au bureau est dans `ui/shared/…/ui/desktop/`, et les
widgets communs ne changent que sous `LocalDesktop` (vrai seulement quand `AppHost.desktopLayout`, donc
sous Linux).

- **Fenêtre** (`DesktopShell.kt`) : barre du haut (brouillon, recherche / palette, annuler, rétablir,
  historique, compte, Envoyer et son menu), barre de navigation à gauche (Éditeur, Bibliothèque,
  Automatisations, Bot et serveurs, Comptes, nouveau message, Nouveautés, Paramètres), barre d'état,
  notification de mise à jour en bas à droite. Échelle de bureau `DESKTOP_SCALE` (0,9) sous le zoom choisi.
- **Éditeur** (`DesktopEditor.kt`) : plan du document (destinations, messages et leurs parties, erreurs à
  corriger, clic droit pour les actions), message ouvert au centre (`MessageForm`, le même formulaire que
  sur téléphone), aperçu en direct à droite (bureau / téléphone, confort / compact).
- **Écrans** (`DesktopScreens.kt`) : Bibliothèque (sauvegardes, épinglées, modèles, en vignettes avec
  aperçu et actions), Automatisations, Bot et serveurs, Comptes.
- **Paramètres** (`DesktopSettings.kt`) : plein écran par catégories ; les parties sont celles du téléphone
  (`SettingsSection`), plus « Icône de l'app » et « Raccourcis clavier ».
- **Fenêtres et menus** : `DSheet` devient une fenêtre centrée (`DesktopDialog`), `DMenu` un menu ancré à
  son bouton ; palette de commandes `Ctrl K`.
- **Raccourcis** (`DesktopKeys`, branchés dans `Main.kt`) : `Ctrl K` palette, `Ctrl ↵` envoyer, `Ctrl Z` /
  `Ctrl Maj Z` annuler / rétablir, `Ctrl N` nouveau message, `Ctrl E` embed, `Ctrl D` dupliquer, `Alt ↑ ↓`
  déplacer, `Ctrl S` sauvegarder, `Ctrl P` aperçu, `Ctrl ,` paramètres, `Échap`.
- **Largeur** : éditeur et aperçu redimensionnables par la poignée qui les sépare (minimums 460 et 360 dp,
  double-clic : 520 dp) ; aperçu à la demande quand ils ne tiennent plus côte à côte ; plan réduit en icônes
  sous 1250 dp ; fenêtre de 1440 × 900 au départ, jamais moins de 960 × 640.
- **Panneaux de gauche** (Document, filtres de la Bibliothèque, serveurs du bot) : épinglés, ou masqués
  (bande avec le bouton d'épinglage, panneau au survol). Disposition gardée sur l'appareil
  (`fluxerhooks:desktop:v1`, jamais synchronisée).
- **Glisser-déposer** (`ReorderBoxes`, bureau) : messages dans le plan, embeds, rangées de boutons et
  Components V2 dans l'éditeur ; cliquer-glisser, l'élément suit la souris dans tous les sens (l'ordre ne
  dépend que de la hauteur). Sur téléphone : appui long et déplacement vertical, inchangés.
- **Aperçu** : mode Bureau (largeur choisie) ou Téléphone (largeur d'un smartphone, 400 dp).
- **Erreurs** : comme sur téléphone, chacune mène à son champ (`IssueNav`) ; sinon `Modifier.issueAnchor`
  (bureau seulement) fait défiler jusqu'au message ou à ses composants et les entoure de rouge.
- `./gradlew :ui:shared:jvmTest` dessine chaque écran dans `ui/shared/build/previews/desktop-*.png`
  (`RenderDesktopTest`, raccourcis compris).

## Icône de l'app

Icône par défaut : la forme « cookie » de Material 3 Expressive (violette ; orange pour FluxerHooks Dev).
Les dessins et leurs variantes viennent de `design/icones/` : `generate.py` (propositions, page
`index.html` avec contrastes WCAG) et `export.py`, qui produit les ressources :

- **Android** : une icône adaptative par choix (`mipmap-anydpi-v26/ic_app_<clé>.xml`, calques WebP
  arrière-plan / premier plan / monochrome des icônes à thème, icône classique pour Android 7) et une
  `activity-alias` par icône dans le manifeste ; « Défaut » orange dans `src/debug` et `src/staging`.
- **Linux** : `ui/desktopApp/src/main/resources/appicons/<clé>.png` (fenêtre, barre des tâches, menu) et
  `ui/desktopApp/icons/fluxerhooks(-dev).png` (paquets, AppImage).

Paramètres › Thème et couleur › **Icône de l'app** (`settings/AppIcons.kt`, repris de DiscoAppHooks) :
11 icônes par familles. Android : seule l'entrée choisie du lanceur est active ; l'app redémarre 3 s après
le choix (nouvelle tâche, même processus : le bot continue). Le compte à rebours vit dans un modèle du
processus et s'affiche au-dessus de toute l'app : **quitter la page ou les paramètres n'annule pas le
changement** (seul « Annuler » l'arrête). Linux : changement immédiat, choix gardé dans le dossier de
données, `Icon=` des entrées du menu qui lancent cet AppImage mis à jour.

## Thème d'hiver

Du **1er décembre au 15 janvier** (`core/src/season.rs`, date locale, revue toutes les 10 minutes), le thème
d'hiver passe avant le thème choisi : couleurs d'une nuit d'hiver (`fluxerWinter`), **couche de neige** de
15 dp (`ui/shared/…/theme/Snow.kt`, `Modifier.snowCap`) sur les conteneurs principaux seulement (messages,
intégrations : boîtes de premier niveau) et sur les fenêtres (feuilles du bas — la neige suit la feuille
quand on la tire —, dialogues, popup de mise à jour), et **glaçons** (`Modifier.icicles`) sous la liste des
erreurs à corriger. Neige en relief : dégradé doux du blanc au bleu glacier, dessous ombré, ombre portée,
bouts arrondis qui retombent, coulures arrondies ; glaçons translucides avec reflet et pellicule de givre.

Légèreté : la décoration est dessinée une seule fois dans une image (nœud de modificateur, sans
`composed`), puis recopiée ; sa forme ne dépend que de la largeur, d'une clé stable et de l'épaisseur au dp
près, si bien qu'un toucher ou une boîte qui s'ouvre ne la recalcule pas.

Paramètres › Thème et couleur › **Thèmes saisonniers** : aperçu et désactivation (`seasonalThemes`).
`./gradlew :ui:shared:jvmTest` dessine les écrans d'hiver dans `ui/shared/build/previews/winter-*.png`.

## Les apps Android

Trois apps s'installent côte à côte, chacune avec son identifiant et sa clé de signature :

| App | Identifiant | Clé | Mises à jour |
| --- | --- | --- | --- |
| Ancienne FluxerHooks (JavaScript) | `app.fluxerhooks` | celle de l'ancien dépôt | aucune d'ici : à conserver telle quelle |
| **FluxerHooks Dev** (future Canary) | `app.fluxerhooks.dev` | clé Dev (`FLUXERHOOKS_DEV_*`) | `FluxerHooks-Dev-<version>.apk` de chaque release |
| FluxerHooks | `app.fluxerhook` | clé de la version Rust (`FLUXERHOOKS_*`) | `FluxerHooks-<version>.apk` de chaque release |

- **FluxerHooks Dev** = variantes `debug` et `staging`. Son identifiant reprend l'ancien préfixe (avec un
  « s ») parce que c'est celui de l'app Dev déjà installée : il ne doit plus changer, sinon Android en
  ferait une autre app. Pour la renommer « Canary », ne changer que son nom (`appLabel`) ; les fichiers
  `-Canary-` sont déjà reconnus par le cœur. Sa clé est la clé de debug qui l'a signée, copiée dans
  `~/.config/fluxerhooks/fluxerhook-dev.jks`.
- **FluxerHooks** = variante `release`, clé dédiée (`~/.config/fluxerhooks/fluxerhook-release.jks`).
- Les données de l'ancienne app passent par Paramètres › **Restaurer une sauvegarde complète** (sauvegarde
  exportée depuis l'ancienne app) ou par les appareils liés (même protocole) ; les tokens ne sont jamais
  repris.

Les clés se donnent à Gradle dans `~/.gradle/gradle.properties` (jamais dans le dépôt) :
`FLUXERHOOKS_STORE_FILE`, `FLUXERHOOKS_STORE_PASSWORD`, `FLUXERHOOKS_KEY_ALIAS`, `FLUXERHOOKS_KEY_PASSWORD`,
et les mêmes avec `FLUXERHOOKS_DEV_`. Sans elles, les APK sont signés avec la clé de debug et
`scripts/release.sh` refuse de publier. **Toutes les versions d'une app doivent être signées avec la même
clé** : sans elle, Android refuse la mise à jour et il faudrait désinstaller l'app. Garder une copie des
deux fichiers `.jks` et des mots de passe hors de l'ordinateur.

## Commandes

```bash
cargo test                              # cœur Rust (unitaires, compatibilité, API, liaison)
./gradlew :ui:shared:jvmTest            # Kotlin → JNA → Rust
./gradlew :ui:desktopApp:run            # lance l'app Linux
./gradlew :ui:desktopApp:packageAppImage
./gradlew :ui:androidApp:assembleDebug  # APK (compile aussi le Rust pour arm64, armv7, x86_64)
./gradlew :ui:androidApp:assembleStaging  # FluxerHooks Dev optimisée (R8, non débogable), comme celle des releases
scripts/release.sh --dry-run            # fichiers d'une version (APK, AppImage, .deb, empreintes, notes)
scripts/release.sh                      # les publie sur GitHub Releases (mises à jour de l'app)
```

Gradle compile lui-même le pont Rust et régénère les bindings Kotlin (`ui/shared/build/generated`).

## Performances et stabilité

- **R8** en release (et en `staging`) : code compacté et optimisé, règles dans `ui/androidApp/proguard-rules.pro`
  (JNA, bindings UniFFI, rappels Kotlin appelés par Rust). La variante `staging` reprend la release avec
  l'identifiant et la clé de « FluxerHooks Dev » : c'est elle qu'il faut juger, une version debug est
  plusieurs fois plus lente. Sur un NX669J, pendant la frappe : 2 à 3 % d'images en retard (contre 30 à 42 %
  en debug), 8 à 9 ms par image en médiane.
- **Éditeur** : chaque frappe renvoie tout le document ; il est analysé une seule fois, et ce qui n'a pas
  changé (messages, embeds, destinations, noms, problèmes) garde le même objet, si bien que Compose ne
  redessine que la partie modifiée (`share` dans `EditorModel.kt`, test `EditorPerfTest`). Les problèmes
  passent par un `compositionLocalOf` (seuls les champs qui les lisent se redessinent), la poignée de
  glisser-déposer et les valeurs des CompositionLocal de la racine sont gardées d'un affichage à l'autre.
- **Paniques du cœur** : une panique Rust arrive en Kotlin comme une `CoreException` (affichée comme une
  erreur) au lieu de fermer l'app ; les lectures sans erreur prévue rendent une valeur vide.
- `./gradlew :ui:shared:jvmTest -Pjfr=/tmp/x.jfr` enregistre un profil Java Flight Recorder des tests.

## Prérequis

Rust 1.89+ (édition 2024), JDK 21 (Gradle 9.9 via `./gradlew`). Pour Android : `cargo-ndk` et le NDK
(`ANDROID_NDK_HOME`), par exemple `cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 build --release`.
Android : SDK plateforme 37 (exigée par Compose 1.12), `local.properties` avec `sdk.dir`.
Le TLS utilise `ring` (pas `aws-lc-rs`) : aucune dépendance à CMake pour la compilation croisée.
