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
ui/androidApp/   app Android : Keystore, service du bot, WorkManager, reprise de l'ancienne app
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

## Remplacement de l'ancienne app Android

La nouvelle app garde l'identifiant `app.fluxerhooks` et doit être signée avec **la même clé** que
l'ancienne : Android l'installe alors comme une mise à jour, et au premier lancement elle reprend
toutes les données de l'ancienne (sauvegardes, modèles, dossiers, automatisations, systèmes du bot,
brouillon, appareils liés), avec leurs dates. Seuls les tokens ne sont pas repris (chiffrés par
Expo) : il faut se reconnecter une fois. La clé se donne à Gradle par les propriétés
`FLUXERHOOKS_STORE_FILE`, `FLUXERHOOKS_STORE_PASSWORD`, `FLUXERHOOKS_KEY_ALIAS`, `FLUXERHOOKS_KEY_PASSWORD`
(mêmes noms que les secrets de la CI de l'ancienne app), par exemple dans `~/.gradle/gradle.properties`.
Sans elles, l'APK release est signé avec la clé de debug.

## Commandes

```bash
cargo test                              # cœur Rust (unitaires, compatibilité, API, liaison)
./gradlew :ui:shared:jvmTest            # Kotlin → JNA → Rust
./gradlew :ui:desktopApp:run            # lance l'app Linux
./gradlew :ui:desktopApp:packageAppImage
./gradlew :ui:androidApp:assembleDebug  # APK (compile aussi le Rust pour arm64, armv7, x86_64)
```

Gradle compile lui-même le pont Rust et régénère les bindings Kotlin (`ui/shared/build/generated`).

## Prérequis

Rust 1.89+ (édition 2024), JDK 21 (Gradle 9.9 via `./gradlew`). Pour Android : `cargo-ndk` et le NDK
(`ANDROID_NDK_HOME`), par exemple `cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 build --release`.
Android : SDK plateforme 37 (exigée par Compose 1.12), `local.properties` avec `sdk.dir`.
Le TLS utilise `ring` (pas `aws-lc-rs`) : aucune dépendance à CMake pour la compilation croisée.
