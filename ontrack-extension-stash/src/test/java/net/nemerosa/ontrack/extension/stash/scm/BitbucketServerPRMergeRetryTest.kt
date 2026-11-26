package net.nemerosa.ontrack.extension.stash.scm

import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.web.client.HttpClientErrorException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BitbucketServerPRMergeRetryTest {

    private fun conflict(body: String) = HttpClientErrorException.create(
        HttpStatus.CONFLICT,
        "Conflict",
        HttpHeaders.EMPTY,
        body.toByteArray(),
        Charsets.UTF_8,
    )

    private val raceBody = """{"errors":[{"message":"New changes were pushed to master in P/R while the merge was being performed. Please retry the merge.","exceptionName":"com.atlassian.bitbucket.scm.MergeException","isConflicted":false}]}"""

    private val conflictedBody = """{"errors":[{"message":"Please retry the merge.","exceptionName":"com.atlassian.bitbucket.scm.MergeException","isConflicted":true}]}"""

    @Test
    fun `A merge race is recognised`() {
        assertTrue(conflict(raceBody).isBitbucketServerMergeRace())
    }

    @Test
    fun `A real conflict is not a merge race`() {
        assertFalse(conflict(conflictedBody).isBitbucketServerMergeRace())
    }

    @Test
    fun `Other errors are not merge races`() {
        assertFalse(IllegalStateException("Nope").isBitbucketServerMergeRace())
        assertFalse(conflict("""{"errors":[{"message":"Vetoed"}]}""").isBitbucketServerMergeRace())
    }

    @Test
    fun `Merge done at the first attempt`() {
        var merges = 0
        val merged = mergeWithRetryOnRace(waitForMergeable = { true }, merge = { merges++ })
        assertTrue(merged)
        assertEquals(1, merges)
    }

    @Test
    fun `Merge retried after a race, checking the PR again`() {
        var checks = 0
        var merges = 0
        val merged = mergeWithRetryOnRace(
            waitForMergeable = { checks++; true },
            merge = {
                merges++
                if (merges == 1) throw conflict(raceBody)
            },
        )
        assertTrue(merged)
        assertEquals(2, merges)
        assertEquals(2, checks)
    }

    @Test
    fun `Merge fails after the maximum number of attempts`() {
        var merges = 0
        assertFailsWith<HttpClientErrorException.Conflict> {
            mergeWithRetryOnRace(maxAttempts = 3, waitForMergeable = { true }, merge = {
                merges++
                throw conflict(raceBody)
            })
        }
        assertEquals(3, merges)
    }

    @Test
    fun `Real conflicts are not retried`() {
        var merges = 0
        assertFailsWith<HttpClientErrorException.Conflict> {
            mergeWithRetryOnRace(waitForMergeable = { true }, merge = {
                merges++
                throw conflict(conflictedBody)
            })
        }
        assertEquals(1, merges)
    }

    @Test
    fun `No merge if the PR never becomes mergeable`() {
        var merges = 0
        val merged = mergeWithRetryOnRace(waitForMergeable = { false }, merge = { merges++ })
        assertFalse(merged)
        assertEquals(0, merges)
    }
}
