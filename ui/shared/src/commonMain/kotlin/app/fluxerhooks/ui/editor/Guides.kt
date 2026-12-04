package app.fluxerhooks.ui.editor

// Guides de l'ancienne app (src/content/guides.ts), générés : textes français = clés de traduction.

sealed interface GuideBlock {
    data class P(val text: String) : GuideBlock
    data class Items(val items: List<String>) : GuideBlock
    data class Example(val code: String, val label: String?) : GuideBlock
    data class Templates(val ids: List<String>) : GuideBlock
}

/** Un guide : icône (nom Material Community de l'ancienne app), titre, résumé, contenu. */
data class Guide(val id: String, val icon: String, val title: String, val summary: String, val blocks: List<GuideBlock>)

val GUIDES: List<Guide> = listOf(
    Guide(
        "start", "rocket-launch-outline", "Bien démarrer", "Destinations, envoi et aperçu.",
        listOf(
            GuideBlock.P("FluxerHooks prépare des messages riches et les envoie dans tes salons Fluxer grâce aux webhooks."),
            GuideBlock.Items(listOf("Crée un webhook dans les paramètres du salon Fluxer, puis colle son URL dans « Webhooks » : il est vérifié tout de suite.", "Ajoute plusieurs webhooks pour envoyer le même message dans plusieurs salons ; désactive-en un sans le supprimer.", "Le bouton d’envoi, en haut à droite, envoie tous les messages du brouillon, dans l’ordre, vers toutes les destinations actives.", "L’aperçu montre le rendu approximatif ; sur tablette ou en paysage, il s’affiche à côté de l’éditeur.")),
        ),
    ),
    Guide(
        "markdown", "format-text", "Mettre en forme le texte", "Gras, titres, listes, citations, spoilers…",
        listOf(
            GuideBlock.P("Le contenu d’un message accepte jusqu’à 4 000 caractères et la syntaxe markdown de Fluxer."),
            GuideBlock.Example("**gras**  *italique*  __souligné__  ~~barré~~\n||spoiler||  `code`", "Styles"),
            GuideBlock.Example("# Grand titre\n## Titre moyen\n### Petit titre\n-# Petit texte discret", "Titres et sous-texte"),
            GuideBlock.Example("- Premier point\n- Deuxième point\n> Une citation\n> sur deux lignes", "Listes et citations"),
            GuideBlock.Example("Lis le [règlement](https://fluxer.app) avant de poster.", "Liens"),
            GuideBlock.Example("```\nnpm run build\n```", "Bloc de code"),
        ),
    ),
    Guide(
        "mentions", "at", "Mentions et dates dynamiques", "Membres, rôles, salons et horodatages.",
        listOf(
            GuideBlock.Items(listOf("Tape @ dans le contenu pour choisir un membre, un rôle ou un salon de ton serveur.", "Syntaxe : <@ID> pour un membre, <@&ID> pour un rôle, <#ID> pour un salon.", "Dans Options, « Mentions autorisées » décide qui reçoit vraiment une notification : aucune, membres, membres et rôles, ou toutes (@everyone compris).", "« Message silencieux » envoie sans notifier personne.")),
            GuideBlock.P("Un horodatage s’affiche dans le fuseau et la langue de chaque lecteur. Le nombre est un temps Unix en secondes ; la lettre choisit le format."),
            GuideBlock.Example("Début <t:1767225600:R>\nLe <t:1767225600:F>\nDate courte : <t:1767225600:d> · Heure : <t:1767225600:t>", "Horodatages"),
        ),
    ),
    Guide(
        "embeds", "card-text-outline", "Créer des embeds", "Cartes avec titre, couleur, champs et images.",
        listOf(
            GuideBlock.P("Un embed est une carte colorée sous le message. Chaque message peut en contenir jusqu’à 10."),
            GuideBlock.Items(listOf("Auteur : nom, lien et icône en haut de la carte.", "Corps : titre (256 caractères, cliquable avec un lien), description (4 096), couleur de la barre.", "Champs : jusqu’à 25, nom (256) et valeur (1 024) ; « en ligne » les place côte à côte.", "Images : une grande image et une miniature, par URL ou depuis tes fichiers (attachment://).", "Pied de page : texte (2 048), icône et horodatage.", "Garde le total d’un embed sous 6 000 caractères : le compteur l’indique.")),
        ),
    ),
    Guide(
        "profile", "account-edit-outline", "Nom, avatar et fichiers", "Personnaliser l’expéditeur et joindre des fichiers.",
        listOf(
            GuideBlock.Items(listOf("Dans « Profil », change le nom affiché (80 caractères) et l’avatar pour ce message seulement.", "Joins jusqu’à 10 fichiers par message ; marque-les comme spoiler si besoin.", "Un fichier joint peut servir d’image d’embed : copie sa référence attachment:// et colle-la dans l’embed.")),
        ),
    ),
    Guide(
        "threads", "forum-outline", "Threads et forums", "Poster dans un fil ou créer un post de forum.",
        listOf(
            GuideBlock.Items(listOf("Destination « Thread » : colle l’ID d’un fil ou d’un post existant pour y répondre.", "Pour un salon forum, crée un nouveau post : titre de 100 caractères maximum et jusqu’à 5 tags.", "« Répondre au message » (Options) cite un message du même salon grâce à son ID.")),
        ),
    ),
    Guide(
        "edit", "pencil-box-outline", "Modifier un message déjà envoyé", "Corriger ou mettre à jour sans renvoyer.",
        listOf(
            GuideBlock.Items(listOf("Ouvre « Modifier un message envoyé » et colle le lien ou l’ID du message (envoyé par ce webhook).", "« Charger le contenu » récupère le message tel qu’il est sur Fluxer pour le retoucher.", "Le bouton d’envoi devient « Envoyer et mettre à jour » : le message est modifié à sa place.", "« Supprimer sur Fluxer » le retire du salon ; « Quitter l’édition » revient à un nouvel envoi.")),
        ),
    ),
    Guide(
        "writing", "lead-pencil", "Bien rédiger", "Conseils pour des messages clairs et lisibles.",
        listOf(
            GuideBlock.Items(listOf("Une idée par message : découpe un long texte en plusieurs messages ou en champs d’embed.", "Mets l’essentiel en premier (titre ou première ligne), les détails ensuite.", "Utilise les champs pour les informations courtes : date, lieu, lien, prix.", "Garde une couleur d’embed par type de message (annonce, alerte, événement) : on les reconnaît d’un coup d’œil.", "Préfère les horodatages <t:…:R> aux heures écrites à la main : chacun voit son fuseau.", "Mentionne seulement si c’est utile, et règle « Mentions autorisées » en conséquence.", "Vérifie l’aperçu, puis enregistre le résultat comme modèle pour le réutiliser.")),
            GuideBlock.Example("## 🚀 Mise à jour disponible\nLa version **2.0** arrive <t:1767225600:R>.\n- Nouveau tableau de bord\n- Corrections de bugs\n-# Plus de détails dans #annonces", "Annonce courte"),
            GuideBlock.P("Pars d’un modèle prêt à l’emploi :"),
            GuideBlock.Templates(listOf("tpl-announce", "tpl-rules", "tpl-welcome", "tpl-event", "tpl-changelog", "tpl-roles", "tpl-poll", "tpl-maintenance")),
        ),
    ),
    Guide(
        "library", "archive-outline", "Sauvegardes, modèles et dossiers", "Ranger et retrouver tes messages.",
        listOf(
            GuideBlock.Items(listOf("Ouvre « Données » en touchant « Éditeur » en haut de l’éditeur.", "Une sauvegarde garde tout le brouillon (messages et webhooks) ; un modèle garde les messages seulement.", "Range-les dans des dossiers colorés, ajoute des étiquettes et épingle les plus utilisés.", "Recherche dans les noms, les étiquettes et même le texte des messages ; trie par date, nom ou taille.", "Clic droit ou appui long sur un élément : aperçu et toutes ses actions ; « Sélectionner » pour en déplacer, étiqueter, exporter ou supprimer plusieurs d’un coup.", "Exporte ta bibliothèque dans un fichier, ou importe un JSON de message (FluxerHooks ou Discohook).")),
        ),
    ),
    Guide(
        "automations", "timer-outline", "Automatisations", "Programmer des envois.",
        listOf(
            GuideBlock.Items(listOf("Programme une sauvegarde ou un modèle : une fois, chaque jour, chaque semaine ou à intervalle (15 minutes minimum).", "Depuis Données, « Programmer un envoi » prépare l’automatisation avec l’élément choisi.", "Les envois partent de cet appareil ; sur téléphone, Android vérifie environ toutes les 15 minutes.", "Systèmes du bot (onglet du même nom) : rôles par réaction, message de bienvenue ou de départ, exécutés par ton bot Fluxer. Sur Android il agit même app fermée ; sur Desktop, tant que l’app est ouverte.")),
            GuideBlock.P("Variables remplacées à chaque envoi :"),
            GuideBlock.Example("Rapport n°{compteur} du {jour} {date} à {heure}\nPublié {timestamp}", "Variables"),
        ),
    ),
    Guide(
        "history", "history", "Historique et appareils", "Annuler, revenir en arrière, synchroniser.",
        listOf(
            GuideBlock.Items(listOf("Les boutons en bas à gauche de l’éditeur annulent ou rétablissent une modification.", "La chronologie garde chaque étape, même après une annulation : touche une étape pour y revenir.", "Le JSON (bouton </>) importe ou exporte le brouillon, compatible Discohook.", "Paramètres → Appareils relie tes appareils du même compte : sauvegardes, modèles, dossiers et historique se synchronisent en direct sur le même Wi-Fi.")),
        ),
    ),
)
