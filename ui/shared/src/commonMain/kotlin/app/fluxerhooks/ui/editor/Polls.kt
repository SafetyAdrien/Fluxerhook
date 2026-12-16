@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.fluxerhooks.ui.editor

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.fluxerhooks.ui.Avatar
import app.fluxerhooks.ui.BtnKind
import app.fluxerhooks.ui.ConfirmDialog
import app.fluxerhooks.ui.CoreApi
import app.fluxerhooks.ui.CoreException
import app.fluxerhooks.ui.DBox
import app.fluxerhooks.ui.DButton
import app.fluxerhooks.ui.DSelect
import app.fluxerhooks.ui.DSheet
import app.fluxerhooks.ui.DSwitch
import app.fluxerhooks.ui.FieldLabel
import app.fluxerhooks.ui.Hint
import app.fluxerhooks.ui.Ic
import app.fluxerhooks.ui.IconAction
import app.fluxerhooks.ui.Lenient
import app.fluxerhooks.ui.LocalLocked
import app.fluxerhooks.ui.PathField
import app.fluxerhooks.ui.ReorderBoxes
import app.fluxerhooks.ui.SectionTitle
import app.fluxerhooks.ui.Segmented
import app.fluxerhooks.ui.arr
import app.fluxerhooks.ui.bool
import app.fluxerhooks.ui.child
import app.fluxerhooks.ui.hand
import app.fluxerhooks.ui.int
import app.fluxerhooks.ui.long
import app.fluxerhooks.ui.preview.ComponentEmoji
import app.fluxerhooks.ui.rememberSafeScope
import app.fluxerhooks.ui.str
import app.fluxerhooks.ui.theme.BorderWidth
import app.fluxerhooks.ui.theme.Dc
import app.fluxerhooks.ui.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Sondages natifs de Fluxer (docs.fluxer.com/http-api/polls), repris de DiscoAppHooks
 * (ui/Interactive.kt › PollBox / PollPreview) avec ce que Fluxer ajoute : vote anonyme et
 * visibilité des résultats. Même JSON que l'API (« poll create object ») ; chaque réponse garde en
 * plus un `id` d'édition, jamais envoyé.
 */

/** Limites par défaut d'une instance Fluxer (`max_poll_*`), comme le cœur. */
object PollLimits {
    const val QUESTION = 300
    const val ANSWERS = 10
    const val ANSWER = 55
    const val MAX_HOURS = 768L
}

/** `results_visibility` de Fluxer. */
object PollVisibility {
    const val ALWAYS = 0
    const val AFTER_VOTING = 1
    const val AFTER_END = 2
}

@Serializable
data class PollEmoji(val id: String? = null, val name: String = "", val animated: Boolean = false)

@Serializable
data class PollMedia(val text: String = "", val emoji: PollEmoji? = null)

@Serializable
data class PollAnswer(val id: String = newId(), @SerialName("poll_media") val media: PollMedia = PollMedia())

@Serializable
data class PollQuestion(val text: String = "")

@Serializable
data class Poll(
    val question: PollQuestion = PollQuestion(),
    val answers: List<PollAnswer> = emptyList(),
    /** Heures (1 à 768). */
    val duration: Long = 24,
    @SerialName("allow_multiselect") val allowMultiselect: Boolean = false,
    @SerialName("anonymous_voting") val anonymousVoting: Boolean = false,
    /** Absente : règle de Fluxer (fin du sondage s'il est anonyme, sinon toujours). */
    @SerialName("results_visibility") val resultsVisibility: Int? = null,
) {
    val visibility: Int get() = resultsVisibility ?: if (anonymousVoting) PollVisibility.AFTER_END else PollVisibility.ALWAYS
}

/** Sondage du message ; un JSON abîmé (édité à la main) ne fait jamais planter l'éditeur. */
val DraftMessage.pollData: Poll?
    get() = (poll as? JsonObject)?.let { runCatching { EditorJson.decodeFromJsonElement(Poll.serializer(), it) }.getOrNull() ?: Poll() }

/** Sondage neuf : une question, deux réponses, 24 h. */
internal fun newPollJson(): String = EditorJson.encodeToString(Poll.serializer(), Poll(answers = listOf(PollAnswer(), PollAnswer())))

/** Durées proposées (heures) ; une autre durée (JSON, import) reste choisie et affichée. */
private val pollDurations = listOf(
    1L to "1 heure", 4L to "4 heures", 8L to "8 heures", 24L to "24 heures", 72L to "3 jours",
    168L to "1 semaine", 336L to "2 semaines", 768L to "32 jours",
)

fun pollDurationLabel(hours: Long): String = pollDurations.firstOrNull { it.first == hours }?.second?.let { tr(it) } ?: when {
    hours % 24 == 0L -> tr("{0} jours", "0" to hours / 24)
    else -> tr("{0} heures", "0" to hours)
}

/** Temps restant d'un sondage (heures), comme Fluxer : « 23 heures restantes ». */
fun pollTimeLeft(hoursLeft: Long): String = when {
    hoursLeft < 1 -> tr("Moins d'une heure restante")
    hoursLeft == 1L -> tr("1 heure restante")
    hoursLeft < 48 -> tr("{0} heures restantes", "0" to hoursLeft)
    hoursLeft % 168 == 0L -> (hoursLeft / 168).let { if (it > 1) tr("{0} semaines restantes", "0" to it) else tr("1 semaine restante") }
    else -> tr("{0} jours restants", "0" to hoursLeft / 24)
}

/** « 0 vote », « 1 vote », « 3 votes ». */
fun pollVotes(n: Long): String = if (n <= 1) tr("{0} vote", "0" to n) else tr("{0} votes", "0" to n)

private val visibilityOptions = listOf(
    PollVisibility.ALWAYS to "Toujours",
    PollVisibility.AFTER_VOTING to "Après le vote",
    PollVisibility.AFTER_END to "À la fin",
)

fun visibilityHint(v: Int): String = when (v) {
    PollVisibility.AFTER_VOTING -> "Chacun voit les résultats après avoir voté, et tout le monde à la fin du sondage."
    PollVisibility.AFTER_END -> "Personne ne voit les résultats avant la fin du sondage, toi compris : seul le nombre de votes s'affiche."
    else -> "Tout le monde voit les résultats à tout moment."
}

/* ── éditeur ───────────────────────────────────────────────────────────── */

/**
 * Section « Sondage » d'un message classique (nouvelle interface, téléphone et bureau), au même
 * format que « Embeds » et « Composants » : titre, puis le sondage dans sa boîte, ou le bouton
 * pleine largeur pour en ajouter un.
 */
@Composable
fun PollSection(model: EditorModel, m: DraftMessage, base: String) {
    SectionTitle("Sondage")
    if (m.pollData != null) {
        PollBox(model, m, base)
        return
    }
    DButton(
        "Ajouter un sondage", { model.setJson("$base/poll", newPollJson()) }, Modifier.fillMaxWidth(),
        kind = BtnKind.SECONDARY, icon = Ic.Poll, enabled = !LocalLocked.current && m.reference.isBlank() && !m.componentsV2,
    )
    if (m.reference.isNotBlank()) Hint("Ce message modifie un message déjà envoyé : Fluxer ne permet pas d'y ajouter un sondage.")
    SentPollsSection(model, m)
}

/** Boîte du sondage (ouverte d'emblée : on vient de l'ajouter ou il est à remplir). */
@Composable
fun PollBox(model: EditorModel, m: DraftMessage, base: String) {
    val poll = m.pollData
    // la section s'appelle déjà « Sondage » : la boîte porte la question, et le résumé à côté
    DBox(
        "${m.id}-poll", poll?.question?.text?.trim()?.takeIf { it.isNotEmpty() } ?: tr("Sans question"), issuePath = "$base/poll",
        subtitle = poll?.let { listOf(tr("{0}/{1} réponses", "0" to it.answers.size, "1" to PollLimits.ANSWERS), pollDurationLabel(it.duration)).joinToString(" · ") },
        legacyIcon = "stats-chart-outline", initiallyOpen = true,
    ) {
        PollEditorContent(model, m, base)
    }
}

/** [PollEditorContent] dans sa propre colonne (tests, aperçus). */
@Composable
fun PollEditorContentFor(model: EditorModel, m: DraftMessage, base: String) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { PollEditorContent(model, m, base) }
}

/** Contenu de l'éditeur du sondage (aussi dans l'ancienne interface, dont les widgets prennent le style). */
@Composable
fun ColumnScope.PollEditorContent(model: EditorModel, m: DraftMessage, base: String) {
    val p = "$base/poll"
    val poll = m.pollData
    val locked = LocalLocked.current
    if (poll == null) {
        Hint(
            if (m.reference.isNotBlank()) "Ce message modifie un message déjà envoyé : Fluxer ne permet pas d'y ajouter un sondage."
            else "Les membres votent directement dans le salon. Une fois envoyé, le sondage ne peut plus être modifié : tu pourras suivre ses résultats et le terminer plus tôt depuis ici.",
        )
        DButton(
            "Ajouter un sondage", { model.setJson(p, newPollJson()) }, Modifier.fillMaxWidth(),
            kind = BtnKind.SECONDARY, icon = Ic.Poll, enabled = !locked && m.reference.isBlank() && !m.componentsV2,
        )
        SentPollsSection(model, m)
        return
    }
    PathField(
        model, "$p/question/text", poll.question.text, "Question", singleLine = false, maxLength = PollLimits.QUESTION,
        placeholder = "Pose ta question…", required = true,
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(tr("Réponses · {0}/{1}", "0" to poll.answers.size, "1" to PollLimits.ANSWERS), required = true)
        ReorderBoxes(poll.answers, { it.id }, onMove = { a, b -> model.move("$p/answers", a, b) }, spacing = 6.dp) { i, a, handle, _ ->
            PollAnswerRow(model, "$p/answers/$i", i, a, poll.answers.size, handle)
        }
        if (poll.answers.size < PollLimits.ANSWERS) {
            DButton("Ajouter une réponse", { model.insert("$p/answers", "poll_answer") }, kind = BtnKind.SECONDARY, icon = Ic.Add, small = true, enabled = !locked)
        }
        // problèmes de la liste elle-même (aucune réponse, plus de 10)
        app.fluxerhooks.ui.issueAt("$p/answers")?.let { app.fluxerhooks.ui.OwnIssueNote(it) }
    }
    DSelect(
        "Durée",
        (pollDurations + listOfNotNull((poll.duration to pollDurationLabel(poll.duration)).takeIf { d -> pollDurations.none { it.first == d.first } }))
            .map { it.first to it.second },
        poll.duration, { model.setNumber("$p/duration", it) },
    )
    app.fluxerhooks.ui.issueAt("$p/duration")?.let { app.fluxerhooks.ui.OwnIssueNote(it) }
    DSwitch(
        "Plusieurs réponses", poll.allowMultiselect, { model.setBool("$p/allow_multiselect", it) },
        subtitle = "Chacun peut choisir plusieurs réponses",
    )
    DSwitch(
        // anonyme : Fluxer cache les résultats jusqu'à la fin, sauf visibilité choisie ci-dessous
        "Vote anonyme", poll.anonymousVoting, { on -> model.setBool("$p/anonymous_voting", on) },
        subtitle = "Personne ne voit qui a voté quoi, même pas toi. Propre à Fluxer.",
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldLabel(tr("Résultats visibles"))
        Segmented(visibilityOptions, poll.visibility, { v ->
            // la valeur par défaut de Fluxer n'est pas écrite : elle suit le vote anonyme
            val auto = if (poll.anonymousVoting) PollVisibility.AFTER_END else PollVisibility.ALWAYS
            if (v == auto) model.remove("$p/results_visibility") else model.setNumber("$p/results_visibility", v.toLong())
        })
        Hint(visibilityHint(poll.visibility))
    }
    if (m.reference.isNotBlank()) Hint("Ce message modifie un message déjà envoyé : le sondage ne partira pas (Fluxer ne permet pas de modifier un sondage).", color = Dc.c.warning)
    DButton("Retirer le sondage", { model.remove(p) }, kind = BtnKind.GHOST, icon = Ic.Delete, small = true, enabled = !locked)
    SentPollsSection(model, m)
}

/** Hauteur d'un champ d'une ligne : poignée, émoji et croix s'alignent sur lui, même avec une erreur dessous. */
private val AnswerRowHeight = 44.dp

/** Une réponse : poignée, émoji (facultatif), texte, retrait ; alignés sur le champ. */
@Composable
private fun PollAnswerRow(model: EditorModel, ap: String, i: Int, a: PollAnswer, count: Int, handle: Modifier?) {
    val dc = Dc.c
    Row(verticalAlignment = Alignment.Top) {
        if (handle != null && count > 1) {
            Box(handle.size(24.dp, AnswerRowHeight), contentAlignment = Alignment.Center) {
                Icon(Ic.Grip, tr("Déplacer la réponse"), tint = dc.muted, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(4.dp))
        }
        PollEmojiButton(model, "$ap/poll_media/emoji", a.media.emoji)
        Spacer(Modifier.width(8.dp))
        PathField(
            model, "$ap/poll_media/text", a.media.text, null, Modifier.weight(1f),
            placeholder = tr("Réponse {0}", "0" to (i + 1)), maxLength = PollLimits.ANSWER,
        )
        Spacer(Modifier.width(4.dp))
        Box(Modifier.height(AnswerRowHeight), contentAlignment = Alignment.Center) {
            IconAction(Ic.Close, "Retirer la réponse", { model.remove(ap) }, enabled = count > 1 && !LocalLocked.current, size = 36.dp)
        }
    }
}

/** Émoji d'une réponse : touche pour choisir (émojis du serveur, récents, tous), × pour le retirer. */
@Composable
private fun PollEmojiButton(model: EditorModel, path: String, emoji: PollEmoji?) {
    val dc = Dc.c
    var picking by remember { mutableStateOf(false) }
    val locked = LocalLocked.current
    Box {
        Box(
            Modifier.size(AnswerRowHeight).clip(app.fluxerhooks.ui.theme.Shapes.md).background(dc.input)
                .border(BorderWidth, dc.border, app.fluxerhooks.ui.theme.Shapes.md)
                .hand(!locked).clickable(enabled = !locked) { picking = true },
            contentAlignment = Alignment.Center,
        ) {
            if (emoji != null && (emoji.name.isNotEmpty() || emoji.id != null)) AnswerEmoji(emoji.toJson(), 24.dp)
            else Icon(Ic.Emoji, tr("Choisir un émoji"), tint = dc.muted, modifier = Modifier.size(22.dp))
        }
        if (emoji != null && !locked) {
            Box(
                Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-5).dp).size(18.dp).clip(CircleShape).background(dc.danger)
                    .border(2.dp, dc.solid(dc.bgSecondary), CircleShape)
                    .hand().clickable { model.remove(path) },
                contentAlignment = Alignment.Center,
            ) { Icon(Ic.Close, tr("Retirer l'émoji"), tint = Color.White, modifier = Modifier.size(11.dp)) }
        }
    }
    if (picking && !locked) {
        EmojiPickerSheet(model, { picking = false }) { e ->
            model.setObject(path, PollEmoji(e.id, e.name, e.animated).toJson())
            picking = false
        }
    }
}

fun PollEmoji.toJson() = JsonObject(
    buildMap {
        put("name", JsonPrimitive(name))
        id?.let { put("id", JsonPrimitive(it)) }
        if (animated) put("animated", JsonPrimitive(true))
    },
)

/* ── sondages envoyés ──────────────────────────────────────────────────── */

/** Sondage envoyé par l'app (mémorisé par le cœur). */
data class SentPollRow(val id: String, val draftId: String, val question: String, val anonymous: Boolean, val at: Long, val target: String)

fun readSentPolls(core: CoreApi): List<SentPollRow> = runCatching {
    (Lenient.parseToJsonElement(core.sentPollsJson()) as JsonArray).mapNotNull { it as? JsonObject }.map {
        SentPollRow(it.str("id").orEmpty(), it.str("draftId").orEmpty(), it.str("question").orEmpty(), it.bool("anonymous") == true, it.long("at") ?: 0, it.str("targetUrl").orEmpty())
    }
}.getOrDefault(emptyList())

/** Sondages déjà envoyés depuis ce message : résultats en direct, votants, fin anticipée. */
@Composable
private fun SentPollsSection(model: EditorModel, m: DraftMessage) {
    // relu après chaque envoi de ce message
    val sentKey = model.sent[m.id]
    var refresh by remember { mutableStateOf(0) }
    val polls = remember(sentKey, refresh) { readSentPolls(model.core).filter { it.draftId == m.id } }
    var open by remember { mutableStateOf<SentPollRow?>(null) }
    if (polls.isEmpty()) return
    SectionTitle(tr("Sondages envoyés · {0}", "0" to polls.size))
    for (p in polls.take(5)) {
        key(p.id) { SentPollRowView(p) { open = p } }
    }
    open?.let { row -> PollResultsSheet(model.core, row, onForget = { refresh++ }) { open = null } }
}

@Composable
private fun SentPollRowView(p: SentPollRow, onOpen: () -> Unit) {
    val dc = Dc.c
    Row(
        Modifier.fillMaxWidth().clip(app.fluxerhooks.ui.theme.Shapes.md).background(dc.bgSecondaryAlt)
            .border(BorderWidth, dc.border, app.fluxerhooks.ui.theme.Shapes.md).hand().clickable(onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ic.Poll, null, tint = dc.brand, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(p.question.ifBlank { tr("Sondage") }, color = dc.header, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(app.fluxerhooks.ui.previewTimeLabel(p.at), tr("anonyme").takeIf { p.anonymous }).joinToString(" · "),
                color = dc.muted, fontSize = 12.sp, maxLines = 1,
            )
        }
        Text(tr("Résultats"), color = dc.link, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Icon(Ic.ChevronRight, null, tint = dc.link, modifier = Modifier.size(16.dp))
    }
}

/** État d'un sondage envoyé, tel que Fluxer le donne. */
internal data class LivePoll(
    val question: String,
    val answers: List<LiveAnswer>,
    val total: Long,
    val finalized: Boolean,
    val expiresAt: Long?,
    val anonymous: Boolean,
    val multi: Boolean,
    val visibility: Int,
    /** Résultats cachés à ce lecteur (visibilité). */
    val hidden: Boolean,
)

internal data class LiveAnswer(val id: Int, val text: String, val emoji: JsonObject?, val count: Long)

internal fun parseLive(json: String): LivePoll {
    val o = Lenient.parseToJsonElement(json) as JsonObject
    val results = o.child("results")
    val counts = results?.arr("answer_counts").orEmpty().associate { (it.int("id") ?: -1) to (it.long("count") ?: 0) }
    val expiry = o.str("expiry")?.let { runCatching { kotlin.time.Instant.parse(it).toEpochMilliseconds() }.getOrNull() }
    return LivePoll(
        question = o.child("question")?.str("text").orEmpty(),
        answers = o.arr("answers").map { a ->
            val id = a.int("answer_id") ?: 0
            LiveAnswer(id, a.child("poll_media")?.str("text").orEmpty(), a.child("poll_media")?.child("emoji"), counts[id] ?: 0)
        },
        total = results?.long("total_votes") ?: counts.values.sum(),
        finalized = results?.bool("is_finalized") == true || (expiry != null && expiry <= app.fluxerhooks.ui.nowMs()),
        expiresAt = expiry,
        anonymous = o.bool("anonymous_voting") == true,
        multi = o.bool("allow_multiselect") == true,
        visibility = o.int("results_visibility") ?: 0,
        hidden = results?.get("answer_counts") == null && (results?.long("total_votes") ?: 0) > 0,
    )
}

/** Résultats en direct d'un sondage envoyé : barres, votants, « Terminer maintenant ». */
@Composable
fun PollResultsSheet(core: CoreApi, row: SentPollRow, onForget: () -> Unit, onDismiss: () -> Unit) {
    val dc = Dc.c
    val scope = rememberSafeScope()
    var live by remember { mutableStateOf<LivePoll?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var ending by remember { mutableStateOf(false) }
    var confirmEnd by remember { mutableStateOf(false) }
    val voters = remember { mutableStateMapOf<Int, List<JsonObject>?>() }
    var votersError by remember { mutableStateOf<String?>(null) }
    var openAnswer by remember { mutableStateOf<Int?>(null) }

    suspend fun load() {
        loading = true
        try {
            live = parseLive(core.pollLive(row.id)); error = null
        } catch (e: CoreException) {
            error = describe(e)
        } catch (e: Exception) {
            error = tr("Réponse inattendue du serveur.")
        } finally {
            loading = false
        }
    }
    // actualisé toutes les 15 s tant que la feuille est ouverte et le sondage en cours
    LaunchedEffect(row.id) {
        while (true) {
            load()
            if (live?.finalized == true) break
            delay(15_000)
        }
    }
    DSheet(onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ic.Poll, null, tint = dc.brand, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(tr("Résultats du sondage"), color = dc.header, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                IconAction(Ic.Refresh, "Actualiser", { scope.launch { load() } }, enabled = !loading, size = 36.dp)
            }
            error?.let { Hint(it, color = dc.danger) }
            val l = live
            if (l == null) {
                if (error == null) Hint("Chargement du sondage…")
            } else {
                Text(l.question.ifBlank { row.question }, color = dc.header, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(
                        pollVotes(l.total),
                        when {
                            l.finalized -> tr("Sondage terminé")
                            l.expiresAt != null -> pollTimeLeft((l.expiresAt - app.fluxerhooks.ui.nowMs()) / 3_600_000)
                            else -> null
                        },
                        tr("Plusieurs réponses").takeIf { l.multi },
                        tr("Vote anonyme").takeIf { l.anonymous },
                    ).joinToString(" · "),
                    color = dc.muted, fontSize = 13.sp,
                )
                if (l.hidden) Hint(visibilityHint(l.visibility))
                val max = l.answers.maxOfOrNull { it.count } ?: 0
                val anyEmoji = l.answers.any { it.emoji != null }
                for (a in l.answers) {
                    key(a.id) {
                        val share = if (l.total > 0 && !l.hidden) a.count.toFloat() / l.total else 0f
                        val canSee = !l.anonymous && !l.hidden && a.count > 0
                        PollAnswerView(
                            a.text, a.emoji, anyEmoji, selected = false, multi = l.multi, results = !l.hidden, votes = a.count, share = share,
                            mine = false, winner = l.finalized && a.count > 0 && a.count == max, scale = 1f, trailingUsers = canSee,
                            onClick = if (canSee) ({
                            openAnswer = if (openAnswer == a.id) null else a.id
                            if (a.id !in voters) {
                                voters[a.id] = null
                                scope.launch {
                                    try {
                                        voters[a.id] = (Lenient.parseToJsonElement(core.pollVoters(row.id, a.id)) as JsonArray).mapNotNull { it as? JsonObject }
                                        votersError = null
                                    } catch (e: CoreException) {
                                        voters.remove(a.id); votersError = describe(e)
                                    }
                                }
                            }
                        }) else null,
                        )
                        if (openAnswer == a.id) VotersList(voters[a.id])
                    }
                }
                votersError?.let { Hint(it, color = dc.danger) }
                if (l.anonymous) Hint("Sondage anonyme : la liste des votants n'est visible par personne.")
                if (!l.finalized) {
                    DButton(
                        "Terminer maintenant", { confirmEnd = true }, Modifier.fillMaxWidth(), kind = BtnKind.DANGER, icon = Ic.StopCircle, loading = ending,
                    )
                    Hint("Les votes s'arrêtent tout de suite et Fluxer publie les résultats dans le salon. Seul l'auteur du sondage peut le faire : le bot pour ses messages, ton compte pour un webhook que tu as créé.")
                }
            }
            DButton("Ne plus suivre ce sondage", { core.forgetSentPoll(row.id); onForget(); onDismiss() }, kind = BtnKind.GHOST, icon = Ic.Delete, small = true)
        }
    }
    if (confirmEnd) {
        ConfirmDialog(
            "Terminer le sondage ?", "Plus personne ne pourra voter et les résultats seront publiés dans le salon. Irréversible.",
            confirm = "Terminer",
            onConfirm = {
                ending = true
                scope.launch {
                    try {
                        live = parseLive(core.pollEnd(row.id)).let { it.copy(finalized = true) }; error = null
                        delay(4_000)
                        load()
                    } catch (e: CoreException) {
                        error = describe(e)
                    } finally {
                        ending = false
                    }
                }
            },
            onDismiss = { confirmEnd = false },
        )
    }
}

@Composable
private fun VotersList(list: List<JsonObject>?) {
    val dc = Dc.c
    Column(
        Modifier.fillMaxWidth().clip(app.fluxerhooks.ui.theme.Shapes.md).background(dc.bgSecondaryAlt).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when {
            list == null -> Hint("Chargement des votants…")
            list.isEmpty() -> Hint("Aucun votant visible.")
            else -> for (u in list) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(u.str("avatarUrl"), 24.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(u.str("name").orEmpty(), color = dc.header, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    Spacer(Modifier.width(6.dp))
                    Text(u.str("username").orEmpty(), color = dc.muted, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

/* ── aperçu ────────────────────────────────────────────────────────────── */

/**
 * Sondage tel que Fluxer l'affiche dans le salon (même mise en page que l'app officielle) :
 * mention publique / anonyme, question, « Sélectionnez une réponse », réponses en lignes pleines
 * avec un cercle (une coche pleine une fois choisie), puis « Voir les résultats » et « Voter ».
 * Après le vote : barres, nombre de votes et pourcentage par réponse, « Retirer le vote ».
 * Les votes de l'aperçu restent locaux.
 */
@Composable
fun PollPreview(
    poll: JsonObject,
    scale: Float,
    /** Rendus de vérification : réponses choisies, vote fait, sondage terminé. */
    initialPicked: Set<Int> = emptySet(),
    initialVoted: Boolean = false,
    closed: Boolean = false,
) {
    val dc = Dc.c
    val multi = poll.bool("allow_multiselect") == true
    val anonymous = poll.bool("anonymous_voting") == true
    val visibility = poll.int("results_visibility") ?: if (anonymous) PollVisibility.AFTER_END else PollVisibility.ALWAYS
    val answers = poll.arr("answers")
    // une réponse au moins a un émoji : la place est gardée partout, les textes restent en colonne
    val anyEmoji = answers.any { a -> a.child("poll_media")?.child("emoji")?.let { (it.str("name") ?: it.str("id")) != null } == true }
    val hours = poll.long("duration") ?: 24
    var picked by remember(poll) { mutableStateOf(initialPicked) }
    var voted by remember(poll) { mutableStateOf(initialVoted || closed) }
    var peek by remember(poll) { mutableStateOf(false) }
    // résultats : après ton vote (sauf « à la fin »), ou « Voir les résultats » quand ils sont publics
    val canPeek = visibility == PollVisibility.ALWAYS
    val results = closed || (voted && visibility != PollVisibility.AFTER_END) || (peek && canPeek)
    val total = if (voted) 1L else 0L
    Column(
        Modifier.padding(top = 4.dp).widthIn(max = 560.dp).fillMaxWidth()
            .clip(PollShape).background(dc.bgSecondaryAlt)
            .padding(start = (18 * scale).dp, end = (18 * scale).dp, top = (16 * scale).dp, bottom = (16 * scale).dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(if (anonymous) Ic.EyeSlashFill else Ic.EyeFill, null, tint = dc.muted, modifier = Modifier.size((15 * scale).dp))
            Spacer(Modifier.width((6 * scale).dp))
            Text(
                tr(if (anonymous) "Sondage anonyme. Personne ne peut voir ce que tu votes." else "Sondage public. Tout le monde dans ce salon peut voir ce que tu votes."),
                color = dc.muted, fontSize = (12.5f * scale).sp, lineHeight = (16 * scale).sp,
            )
        }
        Spacer(Modifier.height((6 * scale).dp))
        Text(
            poll.child("question")?.str("text").orEmpty().ifBlank { tr("Ta question") }, color = dc.header,
            fontSize = (17 * scale).sp, fontWeight = FontWeight.Bold, lineHeight = (22 * scale).sp,
        )
        // sondage terminé : plus de consigne
        if (!closed) {
            Spacer(Modifier.height((4 * scale).dp))
            Text(
                tr(if (multi) "Sélectionnez une ou plusieurs réponses" else "Sélectionnez une réponse"),
                color = dc.muted, fontSize = (15 * scale).sp,
            )
        }
        Spacer(Modifier.height((12 * scale).dp))
        Column(verticalArrangement = Arrangement.spacedBy((10 * scale).dp)) {
            answers.forEachIndexed { i, a ->
                val media = a.child("poll_media")
                val sel = i in picked
                PollAnswerView(
                    media?.str("text").orEmpty().ifBlank { tr("Réponse {0}", "0" to (i + 1)) },
                    media?.child("emoji")?.takeIf { (it.str("name") ?: it.str("id")) != null }, anyEmoji,
                    selected = sel, multi = multi, results = results, votes = if (voted && sel) 1 else 0,
                    share = if (voted && sel) 1f else 0f, mine = voted && sel, winner = closed && sel, scale = scale,
                    onClick = if (!voted && !results) ({ picked = if (multi) (if (sel) picked - i else picked + i) else setOf(i) }) else null,
                )
            }
        }
        if (voted && !results) {
            Spacer(Modifier.height((10 * scale).dp))
            Hint(visibilityHint(visibility))
        }
        Spacer(Modifier.height((14 * scale).dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${pollVotes(total)} • ${if (closed) tr("Sondage terminé") else pollTimeLeft(hours - 1)}",
                color = dc.muted, fontSize = (15 * scale).sp, modifier = Modifier.weight(1f),
            )
            when {
                closed -> Unit
                voted -> PollButton(tr("Retirer le vote"), scale, secondary = true) { voted = false; picked = emptySet() }
                peek -> PollButton(tr("Revenir au vote"), scale, secondary = true) { peek = false }
                else -> {
                    if (canPeek) {
                        PollButton(tr("Voir les résultats"), scale, secondary = true) { peek = true }
                        Spacer(Modifier.width((8 * scale).dp))
                    }
                    PollButton(tr("Voter"), scale, secondary = false, enabled = picked.isNotEmpty()) { voted = true }
                }
            }
        }
    }
}

/** Coins des sondages de Fluxer : carte 10 px, réponses et boutons 8 px. */
private val PollShape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
private val AnswerShape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)

/**
 * Une réponse, comme dans Fluxer : ligne pleine ; choisie, teinte de la marque avec bordure et
 * coche pleine ; résultats : barre remplie selon la part des votes, « n votes » et pourcentage
 * (trophée devant les votes de la réponse gagnante d'un sondage terminé).
 */
@Composable
fun PollAnswerView(
    text: String,
    emoji: JsonObject?,
    anyEmoji: Boolean,
    selected: Boolean,
    multi: Boolean,
    results: Boolean,
    votes: Long,
    share: Float,
    mine: Boolean,
    winner: Boolean,
    scale: Float,
    trailingUsers: Boolean = false,
    onClick: (() -> Unit)?,
) {
    val dc = Dc.c
    val fill by animateFloatAsState(if (results) share else 0f, label = "pollShare")
    val tinted = selected || mine
    Box(
        Modifier.fillMaxWidth().heightIn(min = (56 * scale).dp).clip(AnswerShape)
            .background(if (tinted && !results) tint(dc.bgTertiary, dc.brandBorder, 0.12f) else dc.bgTertiary)
            .then(if (tinted && !results) Modifier.border(BorderWidth, tint(dc.bgTertiary, dc.brandBorder, 0.5f), AnswerShape) else Modifier)
            .then(if (onClick != null) Modifier.hand().clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.CenterStart,
    ) {
        // barre des résultats : la part des votes (ta réponse en teinte plus marquée)
        if (results && fill > 0f) {
            Box(
                Modifier.matchParentSize().fillMaxWidth(fill)
                    .background(if (mine) tint(dc.bgTertiary, dc.brandBorder, 0.38f) else tint(dc.bgTertiary, dc.brandBorder, 0.16f)),
            )
            if (mine) Box(Modifier.matchParentSize().border(BorderWidth, tint(dc.bgTertiary, dc.brandBorder, 0.55f), AnswerShape))
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = (18 * scale).dp, vertical = (10 * scale).dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // comme Fluxer : une réponse sans émoji commence au bord
            if (emoji != null) { AnswerEmoji(emoji, (22 * scale).dp); Spacer(Modifier.width((16 * scale).dp)) }
            Text(
                text, color = dc.header, fontSize = (16 * scale).sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f), style = CenteredLine,
            )
            Spacer(Modifier.width((10 * scale).dp))
            if (results) {
                if (winner) {
                    Icon(Ic.Trophy, tr("Réponse gagnante"), tint = dc.muted, modifier = Modifier.size((14 * scale).dp))
                    Spacer(Modifier.width((4 * scale).dp))
                }
                Text(pollVotes(votes), color = dc.muted, fontSize = (14 * scale).sp, style = CenteredLine)
                Spacer(Modifier.width((16 * scale).dp))
                Text(
                    "${(share * 100).toInt()}%", color = dc.header, fontSize = (16 * scale).sp, fontWeight = FontWeight.Bold,
                    style = CenteredLine, modifier = Modifier.widthIn(min = (42 * scale).dp),
                )
                if (mine) {
                    Spacer(Modifier.width((8 * scale).dp))
                    CheckMark(multi, scale)
                } else if (trailingUsers) {
                    Spacer(Modifier.width((8 * scale).dp))
                    Icon(Ic.Users, tr("Votants"), tint = dc.interactive, modifier = Modifier.size((18 * scale).dp))
                } else Spacer(Modifier.width((28 * scale).dp))
            } else if (selected) {
                CheckMark(multi, scale)
            } else {
                // cercle vide (une réponse) ou carré (plusieurs)
                val mark = if (multi) androidx.compose.foundation.shape.RoundedCornerShape(5.dp) else CircleShape
                Box(Modifier.size((20 * scale).dp).clip(mark).border(1.5.dp, dc.muted, mark))
            }
        }
    }
}

/** Coche pleine d'une réponse choisie (lavande de Fluxer, coche sombre). */
@Composable
private fun CheckMark(multi: Boolean, scale: Float) {
    val dc = Dc.c
    val mark = if (multi) androidx.compose.foundation.shape.RoundedCornerShape(5.dp) else CircleShape
    Box(Modifier.size((20 * scale).dp).clip(mark).background(dc.brandBorder.copy(alpha = 1f).let { lavender(it) }), contentAlignment = Alignment.Center) {
        Icon(Ic.Check, null, tint = dc.bgSecondary, modifier = Modifier.size((12 * scale).dp))
    }
}

/** Bouton du pied du sondage : secondaire (cadre) ou « Voter » (marque claire), 8 px. */
@Composable
private fun PollButton(label: String, scale: Float, secondary: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val dc = Dc.c
    val bg = when {
        secondary -> dc.bgTertiary
        enabled -> lavender(dc.brandBorder)
        else -> dc.bgTertiary
    }
    Box(
        Modifier.heightIn(min = (40 * scale).dp).clip(AnswerShape).background(bg)
            .then(if (secondary) Modifier.border(BorderWidth, dc.border, AnswerShape) else Modifier)
            .hand(enabled).clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = (14 * scale).dp, vertical = (8 * scale).dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, fontSize = (14.5f * scale).sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            color = when {
                secondary -> dc.header
                enabled -> Color(0xFF1B1730)
                else -> dc.muted
            },
        )
    }
}

/** Couleur de [base] teintée de [accent] (opaque), pour les réponses choisies et les barres. */
private fun tint(base: Color, accent: Color, amount: Float): Color = androidx.compose.ui.graphics.lerp(base, accent, amount)

/** Lavande des sondages de Fluxer (coche, « Voter ») : la couleur de la marque, éclaircie. */
private fun lavender(brand: Color): Color = androidx.compose.ui.graphics.lerp(brand, Color.White, 0.42f)

/** Texte centré sur sa ligne (sans l'espace de la police au-dessus et en dessous) : aligné avec l'émoji et la case. */
private val CenteredLine: androidx.compose.ui.text.TextStyle
    @Composable get() = androidx.compose.material3.LocalTextStyle.current.merge(CenteredLineStyle)

private val CenteredLineStyle = androidx.compose.ui.text.TextStyle(
    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
        alignment = androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
        trim = androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
    ),
)

/** Émoji d'une réponse, centré dans un carré de [size] (image du serveur ou émoji standard). */
@Composable
private fun AnswerEmoji(e: JsonObject, size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (e.str("id") != null) ComponentEmoji(e, size)
        else Text(
            e.str("name").orEmpty(), fontSize = (size.value * 0.82f).sp, lineHeight = (size.value * 0.82f).sp,
            style = CenteredLine, maxLines = 1, softWrap = false,
        )
    }
}
