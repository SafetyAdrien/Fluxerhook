package app.fluxerhooks.ui

import app.fluxerhooks.ui.editor.PollVisibility
import app.fluxerhooks.ui.editor.parseLive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Lecture d'un sondage envoyé, au JSON de l'API Fluxer (exemple de docs.fluxer.com/http-api/polls). */
class PollsTest {
    @Test
    fun readsResultsAndHiddenCounts() {
        val visible = parseLive(
            """{"question":{"text":"Repas ?"},"answers":[{"answer_id":1,"poll_media":{"text":"Pizza","emoji":{"id":null,"name":"🍕"}}},{"answer_id":2,"poll_media":{"text":"Sushis"}}],
            "expiry":"2999-01-01T00:00:00.000Z","allow_multiselect":false,"anonymous_voting":false,"results_visibility":0,"layout_type":1,
            "results":{"is_finalized":false,"total_votes":3,"answer_counts":[{"id":1,"count":3,"me_voted":true}]}}""",
        )
        assertEquals(3, visible.total)
        assertEquals(listOf(3L, 0L), visible.answers.map { it.count })
        assertFalse(visible.finalized)
        assertFalse(visible.hidden)
        // résultats cachés jusqu'à la fin : seul le total est donné
        val hidden = parseLive(
            """{"question":{"text":"Q"},"answers":[{"answer_id":1,"poll_media":{"text":"A"}}],"expiry":"2000-01-01T00:00:00Z",
            "anonymous_voting":true,"results_visibility":2,"results":{"is_finalized":false,"total_votes":5,"me_answer_ids":[1]}}""",
        )
        assertTrue(hidden.hidden)
        assertTrue(hidden.anonymous)
        assertEquals(PollVisibility.AFTER_END, hidden.visibility)
        // date de fin passée : terminé même avant la finalisation par Fluxer
        assertTrue(hidden.finalized)
    }
}
