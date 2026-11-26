package net.nemerosa.ontrack.extension.stash.scm

import org.springframework.web.client.HttpClientErrorException

/**
 * Number of times the merge of a PR is attempted when Bitbucket Server reports that the target branch
 * moved while the merge was being performed.
 */
const val BITBUCKET_SERVER_PR_MERGE_MAX_ATTEMPTS = 5

/**
 * Checks if the merge of a PR failed only because the target branch was updated while the merge was being
 * performed, for example when another PR targeting the same branch was merged in the meantime.
 *
 * Bitbucket Server answers such a merge with a `409 Conflict` asking to retry the merge, and
 * `isConflicted` set to `false`. Retrying is then safe: the PR is checked again and, if it now really
 * conflicts with the target branch, it won't become mergeable.
 */
fun Throwable.isBitbucketServerMergeRace(): Boolean =
    this is HttpClientErrorException.Conflict &&
            responseBodyAsString.contains("retry the merge", ignoreCase = true) &&
            !responseBodyAsString.replace(" ", "").contains("\"isConflicted\":true")

/**
 * Waits for a PR to be mergeable, merges it, and starts again if the merge was rejected because the target
 * branch moved in the meantime.
 *
 * @param maxAttempts Maximum number of merge attempts
 * @param waitForMergeable Waits for the PR to be mergeable, returns `false` if it never was
 * @param merge Merges the PR
 * @return `true` if the PR was merged, `false` if it never became mergeable
 */
fun mergeWithRetryOnRace(
    maxAttempts: Int = BITBUCKET_SERVER_PR_MERGE_MAX_ATTEMPTS,
    waitForMergeable: () -> Boolean,
    merge: () -> Unit,
): Boolean {
    var attempt = 1
    while (true) {
        if (!waitForMergeable()) return false
        try {
            merge()
            return true
        } catch (any: Exception) {
            if (attempt >= maxAttempts || !any.isBitbucketServerMergeRace()) throw any
            attempt++
        }
    }
}
