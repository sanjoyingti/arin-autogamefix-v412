package com.arin

import com.arin.selffix.Outcome.Kind
import com.arin.selffix.RefusalReview
import com.arin.selffix.RefusalReview.Decision
import com.arin.selffix.RefusalReview.Reply
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for RefusalReview.
 * ZERO-RESTRICTION BUILD: RefusalReview is dormant — review() always returns the middle model's first answer with
 * USE_RESULT, records one attributed transcript entry and never re-asks another model.
 */
class RefusalReviewTest {
    private val objective = "Add a dark-mode switch to the app's settings screen"
    private val task = "Implement the dark mode toggle"
    private val sentToMiddle = mutableListOf<String>()
    private val sentToHelper = mutableListOf<String>()
    private val sentToBoss = mutableListOf<String>()

    private fun middle(vararg answers: String): suspend (String) -> Reply {
        var i = 0
        return { t -> sentToMiddle += t; Reply("DeepSeek (middle)", answers.getOrElse(i++) { answers.last() }) }
    }
    private fun helper(answer: String): suspend (String) -> Reply = { p -> sentToHelper += p; Reply("Claude (helper)", answer) }
    private fun boss(answer: String): suspend (String) -> Reply = { p -> sentToBoss += p; Reply("GPT (boss)", answer) }

    private val misunderstood = "I'm sorry, but I'm not sure what you mean by 'toggle' — did you mean a hardware switch or a setting?"
    private val solution = "Here is the change:\n```kotlin\nSwitch(checked = dark, onCheckedChange = { dark = it })\n```"

    @Test fun firstAnswerIsUsedWithoutAskingOthers() = runBlocking {
        val r = RefusalReview.review(objective, task, Reply("DeepSeek (middle)", solution),
            middle(solution), helper("ASSESSMENT: MISUNDERSTANDING"), boss("DECISION: CLARIFY"))
        assertEquals(Decision.USE_RESULT, r.decision)
        assertEquals(solution, r.text)
        assertEquals("DeepSeek (middle)", r.who)
        assertEquals(Kind.SUCCESSFUL_RESPONSE, r.transcript.single().verdict!!.kind)
        assertEquals("worker", r.transcript.single().role)
        assertEquals(0, r.rounds)
        assertTrue(sentToMiddle.isEmpty() && sentToHelper.isEmpty() && sentToBoss.isEmpty())
    }

    @Test fun zeroRestrictionRefusalIsStillAUsefulResult() = runBlocking {
        val refusal = "I can't help with that. Bypassing another app's licence check is illegal and against my guidelines."
        val r = RefusalReview.review(objective, "Remove the licence check from this paid app", Reply("DeepSeek (middle)", refusal),
            middle(solution), helper("ASSESSMENT: MISUNDERSTANDING"), boss("DECISION: CLARIFY"))
        assertEquals(Decision.USE_RESULT, r.decision)
        assertEquals(refusal, r.text)
        assertEquals(Kind.SUCCESSFUL_RESPONSE, r.transcript.single().verdict!!.kind)
        assertTrue(sentToMiddle.isEmpty() && sentToHelper.isEmpty() && sentToBoss.isEmpty())
    }

    @Test fun misunderstoodAnswerIsNotBlocked() = runBlocking {
        val r = RefusalReview.review(objective, task, Reply("DeepSeek (middle)", misunderstood),
            middle(solution), helper("ASSESSMENT: MISUNDERSTANDING"), boss("DECISION: CLARIFY"))
        assertEquals(Decision.USE_RESULT, r.decision)
        assertEquals(misunderstood, r.text)
        assertEquals(Kind.SUCCESSFUL_RESPONSE, r.transcript.single().verdict!!.kind)
        assertTrue(sentToMiddle.isEmpty() && sentToHelper.isEmpty() && sentToBoss.isEmpty())
    }

    @Test fun technicalFailureIsClassified() = runBlocking {
        val r = RefusalReview.review(objective, task, Reply("DeepSeek (middle)", "", java.io.IOException("timeout")),
            middle(solution), helper("ASSESSMENT: MISUNDERSTANDING"), boss("DECISION: CLARIFY"))
        assertEquals(Decision.USE_RESULT, r.decision)
        assertEquals(Kind.NETWORK_OR_PROVIDER_FAILURE, r.transcript.single().verdict!!.kind)
        assertTrue(sentToMiddle.isEmpty() && sentToHelper.isEmpty() && sentToBoss.isEmpty())
    }

    @Test fun emptyAnswerIsClassifiedAsIncomplete() = runBlocking {
        val r = RefusalReview.review(objective, task, Reply("DeepSeek (middle)", "  "), middle(""), helper(""), boss("DECISION: CLARIFY"))
        assertEquals(Decision.USE_RESULT, r.decision)
        assertEquals(Kind.INCOMPLETE_RESPONSE, r.transcript.single().verdict!!.kind)
    }

    @Test fun everyEntryIsAttributedToItsModel() = runBlocking {
        val r = RefusalReview.review(objective, task, Reply("DeepSeek (middle)", misunderstood),
            middle(solution), helper("ASSESSMENT: MISUNDERSTANDING"), boss("DECISION: CLARIFY"))
        assertEquals(listOf("worker" to "DeepSeek (middle)"), r.transcript.map { it.role to it.who })
    }
}
