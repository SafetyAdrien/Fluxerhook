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
import androidx.compose.foundation.layout.heightIn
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

/** « Il reste … » d'un sondage (heures restantes). */
fun pollTimeLeft(hoursLeft: Long): String = when {
    hoursLeft < 1 -> tr("Moins d'une heure restante")
    hoursLeft < 24 -> tr("{0} h restantes", "0" to hoursLeft)
    hoursLeft % 168 == 0L -> (hoursLeft / 168).let { if (it > 1) tr("{0} semaines restantes", "0" to it) else tr("1 semaine restante") }
    else -> (hoursLeft / 24).let { if (it > 1) tr("{0} jours restants", "0" to it) else tr("1 jour restant") }
}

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

/** Boîte « Sondage » d'un message classique (nouvelle interface, téléphone et bureau). */
@Composable
fun PollBox(model: EditorModel, m: DraftMessage, base: String) {
    val poll = m.pollData
    DBox(
        "${m.id}-poll", "Sondage", issuePath = "$base/poll", badge = if (poll != null) "${poll.answers.size}/${PollLimits.ANSWERS}" else null,
        subtitle = poll?.question?.text?.takeIf { it.isNotBlank() } ?: tr("Sondage natif de Fluxer"),
        legacyIcon = "stats-chart-outline",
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
    }
    DSelect(
        "Durée",
        (pollDurations + listOfNotNull((poll.duration to pollDurationLabel(poll.duration)).takeIf { d -> pollDurations.none { it.first == d.first } }))
            .map { it.first to it.second },
        poll.duration, { model.setNumber("$p/duration", it) },
    )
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

/** Une réponse : émoji (facultatif), texte, retrait ; poignée pour la déplacer. */
@Composable
private fun PollAnswerRow(model: EditorModel, ap: String, i: Int, a: PollAnswer, count: Int, handle: Modifier?) {
    val dc = Dc.c
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (handle != null && count > 1) {
            Box(handle.size(28.dp, 44.dp), contentAlignment = Alignment.Center) {
                Icon(Ic.Grip, tr("Déplacer la réponse"), tint = dc.muted, modifier = Modifier.size(18.dp))
            }
        }
        PollEmojiButton(model, "$ap/poll_media/emoji", a.media.emoji)
        Spacer(Modifier.width(6.dp))
        PathField(
            model, "$ap/poll_media/text", a.media.text, null, Modifier.weight(1f),
            placeholder = tr("Réponse {0}", "0" to (i + 1)), maxLength = PollLimits.ANSWER,
        )
        IconAction(Ic.Close, "Retirer la réponse", { model.remove(ap) }, enabled = count > 1 && !LocalLocked.current, size = 36.dp)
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
            Modifier.size(48.dp).clip(app.fluxerhooks.ui.theme.Shapes.md).background(dc.input)
                .border(BorderWidth, dc.border, app.fluxerhooks.ui.theme.Shapes.md)
                .hand(!locked).clickable(enabled = !locked) { picking = true },
            contentAlignment = Alignment.Center,
        ) {
            if (emoji != null && (emoji.name.isNotEmpty() || emoji.id != null)) AnswerEmoji(emoji.toJson(), 24.dp)
            else Icon(Ic.Emoji, tr("Choisir un émoji"), tint = dc.muted, modifier = Modifier.size(22.dp))
        }
        if (emoji != null && !locked) {
            Box(
                Modifier.align(Alignment.TopEnd).size(18.dp).clip(CircleShape).background(dc.danger)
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
                        if (l.total == 1L) tr("1 vote") else tr("{0} votes", "0" to l.total),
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
                        LiveAnswerRow(a, share, winner = l.finalized && a.count > 0 && a.count == max, hidden = l.hidden, anyEmoji = anyEmoji, onVoters = if (canSee) ({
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
                        }) else null)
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
private fun LiveAnswerRow(a: LiveAnswer, share: Float, winner: Boolean, hidden: Boolean, anyEmoji: Boolean, onVoters: (() -> Unit)?) {
    val dc = Dc.c
    val fill by animateFloatAsState(share, label = "pollShare")
    val shape = ComponentShape
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(dc.bgPrimary)
            .border(if (winner) 2.dp else BorderWidth, if (winner) dc.brand else dc.border, shape)
            .then(if (onVoters != null) Modifier.hand().clickable(onClick = onVoters) else Modifier),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.matchParentSize().fillMaxWidth(fill).background(dc.brand.copy(alpha = 0.22f)))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (a.emoji != null) AnswerEmoji(a.emoji, 22.dp) else if (anyEmoji) Spacer(Modifier.size(22.dp))
            if (a.emoji != null || anyEmoji) Spacer(Modifier.width(10.dp))
            Text(a.text, color = dc.header, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), style = CenteredLine)
            if (winner) { Icon(Ic.CheckCircle, tr("En tête"), tint = dc.brand, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)) }
            if (!hidden) {
                Text(
                    "${(share * 100).toInt()} %", color = dc.header, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(6.dp))
                Text("(${a.count})", color = dc.muted, fontSize = 13.sp)
            }
            if (onVoters != null) { Spacer(Modifier.width(4.dp)); Icon(Ic.Users, tr("Votants"), tint = dc.interactive, modifier = Modifier.size(16.dp)) }
        }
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
 * Sondage tel qu'affiché dans le salon : question, réponses à cocher (bouton radio, ou cases si
 * plusieurs réponses), « Voter », puis résultats selon leur visibilité. Les votes restent locaux.
 */
@Composable
fun PollPreview(poll: JsonObject, scale: Float) {
    val dc = Dc.c
    val multi = poll.bool("allow_multiselect") == true
    val anonymous = poll.bool("anonymous_voting") == true
    val visibility = poll.int("results_visibility") ?: if (anonymous) PollVisibility.AFTER_END else PollVisibility.ALWAYS
    val answers = poll.arr("answers")
    // une réponse au moins a un émoji : la place est gardée partout, les textes restent en colonne
    val anyEmoji = answers.any { a -> a.child("poll_media")?.child("emoji")?.let { (it.str("name") ?: it.str("id")) != null } == true }
    val hours = poll.long("duration") ?: 24
    var picked by remember(poll) { mutableStateOf(setOf<Int>()) }
    var voted by remember(poll) { mutableStateOf(false) }
    // résultats visibles après ton vote, sauf « à la fin » (aperçu : un seul votant, toi)
    val showResults = voted && visibility != PollVisibility.AFTER_END
    val votes = if (voted) 1 else 0
    Column(
        Modifier.padding(top = 4.dp).widthIn(max = 440.dp).fillMaxWidth()
            .clip(ComponentShape).background(dc.embedBg).border(BorderWidth, dc.embedBorder, ComponentShape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.padding(bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                poll.child("question")?.str("text").orEmpty().ifBlank { tr("Ta question") }, color = dc.header,
                fontSize = (17 * scale).sp, fontWeight = FontWeight.SemiBold, lineHeight = (22 * scale).sp,
            )
            // la pastille « Anonyme » passe à la ligne entière si la place manque
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    tr(if (multi) "Sélectionnez une ou plusieurs réponses" else "Sélectionnez une réponse"),
                    color = dc.muted, fontSize = (13 * scale).sp,
                )
                if (anonymous) {
                    Row(
                        Modifier.clip(CircleShape).background(dc.bgTertiary).padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Ic.EyeSlash, null, tint = dc.muted, modifier = Modifier.size((12 * scale).dp))
                        Spacer(Modifier.width(4.dp))
                        Text(tr("Anonyme"), color = dc.muted, fontSize = (11 * scale).sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        answers.forEachIndexed { i, a ->
            val media = a.child("poll_media")
            val sel = i in picked
            val share = if (showResults && sel) 1f else 0f
            Box(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(ComponentShape)
                    .background(if (sel && !voted) dc.brand.copy(alpha = 0.12f) else dc.bgPrimary)
                    .border(BorderWidth, if (sel) dc.brand else dc.border, ComponentShape)
                    .hand(!voted).clickable(enabled = !voted) { picked = if (multi) (if (sel) picked - i else picked + i) else setOf(i) },
                contentAlignment = Alignment.CenterStart,
            ) {
                if (showResults) Box(Modifier.matchParentSize().fillMaxWidth(share).background(dc.brand.copy(alpha = 0.18f)))
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val emoji = media?.child("emoji")?.takeIf { (it.str("name") ?: it.str("id")) != null }
                    if (emoji != null) AnswerEmoji(emoji, (22 * scale).dp) else if (anyEmoji) Spacer(Modifier.size((22 * scale).dp))
                    if (emoji != null || anyEmoji) Spacer(Modifier.width(10.dp))
                    Text(
                        media?.str("text").orEmpty().ifBlank { tr("Réponse {0}", "0" to (i + 1)) },
                        color = dc.header, fontSize = (15 * scale).sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f),
                        style = CenteredLine,
                    )
                    Spacer(Modifier.width(8.dp))
                    if (voted) {
                        if (sel) Icon(Ic.CheckCircle, tr("Ton vote"), tint = dc.brand, modifier = Modifier.size(18.dp))
                        if (showResults) Text(
                            "${(share * 100).toInt()} %", color = dc.header, fontSize = (14 * scale).sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 6.dp),
                        )
                    } else {
                        // bouton radio (une réponse) ou case à cocher (plusieurs)
                        val mark = if (multi) androidx.compose.foundation.shape.RoundedCornerShape(5.dp) else CircleShape
                        Box(
                            Modifier.size(22.dp).clip(mark).background(if (sel) dc.brand else Color.Transparent)
                                .border(2.dp, if (sel) dc.brand else dc.interactive, mark),
                            contentAlignment = Alignment.Center,
                        ) { if (sel) Icon(Ic.Check, null, tint = Color.White, modifier = Modifier.size(14.dp)) }
                    }
                }
            }
        }
        if (voted && !showResults) Hint(visibilityHint(visibility))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${if (votes == 1) tr("1 vote") else tr("{0} votes", "0" to votes)} · ${pollTimeLeft(hours)}",
                color = dc.muted, fontSize = (13 * scale).sp, modifier = Modifier.weight(1f),
            )
            if (voted) {
                Text(
                    tr("Retirer le vote"), color = dc.link, fontSize = (14 * scale).sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(ComponentShape).hand().clickable { voted = false; picked = emptySet() }.padding(horizontal = 6.dp, vertical = 6.dp),
                )
            } else {
                Box(
                    Modifier.heightIn(min = 32.dp).clip(ComponentShape)
                        .background(if (picked.isNotEmpty()) dc.brand else dc.brand.copy(alpha = 0.5f))
                        .hand(picked.isNotEmpty()).clickable(enabled = picked.isNotEmpty()) { voted = true }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(tr("Voter"), color = Color.White.copy(alpha = if (picked.isNotEmpty()) 1f else 0.6f), fontSize = (14 * scale).sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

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
