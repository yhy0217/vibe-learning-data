package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.TestDb
import com.faire.catalogs.post_transaction_work.PostTransactionWorkErrors.REPEATED_RECLAIM_WITHOUT_OUTCOME_ERROR
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.TestCockroachDb
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.util.UUID

@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkStoreTest {
    companion object {
        @JvmField
        @RegisterExtension
        val db = TestDb.create()
    }

    @Test
    fun `forceCustomQueryPlan pins plan_cache_mode to custom plans for the lease transaction`() {
        val tester = PostTransactionWorkStoreBackend.SQLDELIGHT.createTester(db)

        assertThat(tester.readPlanCacheModeAfterForcingCustomPlan())
            .describedAs("The lease transaction should run on custom query plans after forcing them")
            .isEqualTo("force_custom_plan")
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `claim due work excludes future work and write-back requires current claim token`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val dueKey = tester.insertPending(
            queueName = queueName,
            subject = "due-work",
            payload = PostTransactionWorkStoreTester.payload("due-payload"),
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        )
        tester.insertPending(
            queueName = queueName,
            subject = "future-work",
            payload = PostTransactionWorkStoreTester.payload("future-payload"),
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.plusMinutes(1),
        )

        val claims = tester.claimDue(queueName)

        tester.assertReturnedClaimKeys(
            reason = "Due claiming should claim only committed live work whose next attempt is due",
            actualClaims = claims,
            expectedKeys = listOf(dueKey),
        )
        val dueClaim = claims.single()
        tester.assertWorkState(
            reason = "Claimed work should move to CLAIMED before handler execution",
            key = dueKey,
            expectedState = PostTransactionWorkState.CLAIMED,
        )

        val staleClaim = dueClaim.copy(claimToken = UUID.randomUUID())
        tester.assertStaleOutcomeRejected(
            claim = staleClaim,
            outcome = PostTransactionWorkOutcome.Succeeded(recordedAt = PostTransactionWorkStoreTester.DEFAULT_NOW),
        )
        tester.assertWorkState(
            reason = "Stale write-back should leave the row CLAIMED for the current owner",
            key = dueKey,
            expectedState = PostTransactionWorkState.CLAIMED,
        )

        tester.writeOutcome(
            claim = dueClaim,
            outcome = PostTransactionWorkOutcome.Succeeded(recordedAt = PostTransactionWorkStoreTester.DEFAULT_NOW),
        )

        tester.assertSucceeded(dueKey)
        tester.assertReturnedClaimKeys(
            reason = "Terminal rows should not be claimable even when their next_attempt_at is due",
            actualClaims = tester.claimDue(queueName),
            expectedKeys = listOf(),
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `terminal outcome rows are excluded from hot claim and reclaim paths`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val staleClaimExpiresAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1)
        val succeededKey = tester.insertPending(
            queueName = queueName,
            subject = "succeeded-work",
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        )
        val succeededClaim = tester.claimDue(
            queueName = queueName,
            claimExpiresAt = staleClaimExpiresAt,
        ).single()

        tester.writeOutcome(
            claim = succeededClaim,
            outcome = PostTransactionWorkOutcome.Succeeded(recordedAt = PostTransactionWorkStoreTester.DEFAULT_NOW),
        )

        tester.assertSucceeded(succeededKey)
        val deadLetteredKey = tester.insertPending(
            queueName = queueName,
            subject = "dead-lettered-work",
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        )
        val deadLetteredClaim = tester.claimDue(
            queueName = queueName,
            claimExpiresAt = staleClaimExpiresAt,
        ).single()

        tester.writeOutcome(
            claim = deadLetteredClaim,
            outcome = PostTransactionWorkOutcome.DeadLettered(
                attemptCount = 1,
                recordedAt = PostTransactionWorkStoreTester.DEFAULT_NOW,
                lastError = PostTransactionWorkError(
                    message = "dead-letter-error",
                    type = "IllegalStateException",
                ),
            ),
        )

        tester.assertWorkState(
            reason = "Dead-lettered work should become terminal",
            key = deadLetteredKey,
            expectedState = PostTransactionWorkState.DEAD_LETTERED,
        )
        tester.assertReturnedClaimKeys(
            reason = "Terminal rows should not be claimable after success or dead-letter outcomes",
            actualClaims = tester.claimDue(queueName),
            expectedKeys = listOf(),
        )
        tester.assertReturnedClaimKeys(
            reason = "Terminal rows should not be reclaimable even if their original claim expiry is stale",
            actualClaims = tester.reclaimExpired(queueName).claims,
            expectedKeys = listOf(),
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `retry outcome stores structured error details and becomes claimable when due`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val key = tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        )
        val claim = tester.claimDue(queueName).single()
        val nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.plusMinutes(10)
        val error = PostTransactionWorkError(
            message = "retry-error",
            type = "IllegalStateException",
        )

        tester.writeOutcome(
            claim = claim,
            outcome = PostTransactionWorkOutcome.RetryWait(
                attemptCount = 1,
                nextAttemptAt = nextAttemptAt,
                lastError = error,
            ),
        )

        tester.assertRetryWait(
            key = key,
            expectedAttemptCount = 1,
            expectedNextAttemptAt = nextAttemptAt,
            expectedLastError = error,
        )
        tester.assertReturnedClaimKeys(
            reason = "Retry-wait rows should stay hidden until next_attempt_at is due",
            actualClaims = tester.claimDue(queueName),
            expectedKeys = listOf(),
        )
        tester.assertReturnedClaimKeys(
            reason = "Retry-wait rows should become claimable when next_attempt_at is due",
            actualClaims = tester.claimDue(queueName, now = nextAttemptAt),
            expectedKeys = listOf(key),
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `claim due work claims oldest due work up to the claim limit`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        )
        val oldestKey = tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(3),
        )
        val middleKey = tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(2),
        )

        val claims = tester.claimDue(
            queueName = queueName,
            claimLimit = 2,
        )

        tester.assertSelectedClaimKeys(
            reason = "Due claiming should select the oldest next_attempt_at values and honor claim_limit",
            actualClaims = claims,
            expectedKeys = listOf(oldestKey, middleKey),
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `reclaim expired work replaces ownership without consuming attempt count`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val key = tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        )
        val expiredClaim = tester.claimDue(
            queueName = queueName,
            claimExpiresAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        ).single()

        val reclaim = tester.reclaimExpired(queueName).claims.single()

        tester.assertReclaimedClaim(
            reason = "Expired reclaim should return the same work with replaced ownership",
            actualClaim = reclaim,
            expectedKey = key,
            previousClaim = expiredClaim,
            expectedClaimExpiresAt = PostTransactionWorkStoreTester.DEFAULT_CLAIM_EXPIRES_AT,
            expectedAttemptCount = 0,
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `reclaim expired work claims oldest expired claims up to the claim limit`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val oldestExpiredKey = tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(3),
        )
        val middleExpiredKey = tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(2),
        )
        tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        )
        tester.claimDue(
            queueName = queueName,
            claimExpiresAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(3),
            claimLimit = 1,
        )
        tester.claimDue(
            queueName = queueName,
            claimExpiresAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(2),
            claimLimit = 1,
        )
        tester.claimDue(
            queueName = queueName,
            claimExpiresAt = PostTransactionWorkStoreTester.DEFAULT_NOW.plusMinutes(1),
            claimLimit = 1,
        )

        val reclaims = tester.reclaimExpired(
            queueName = queueName,
            claimLimit = 2,
        ).claims

        tester.assertSelectedClaimKeys(
            reason = "Expired reclaim should select the oldest claim_expires_at values and honor claim_limit",
            actualClaims = reclaims,
            expectedKeys = listOf(oldestExpiredKey, middleExpiredKey),
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `reclaim increments reclaim count and leaves attempt count untouched`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val key = tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        )
        tester.claimDue(
            queueName = queueName,
            claimExpiresAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        ).single()

        val result = tester.reclaimExpired(queueName)

        tester.assertSelectedClaimKeys(
            reason = "A row below the reclaim threshold should be re-dispatched",
            actualClaims = result.claims,
            expectedKeys = listOf(key),
        )
        tester.assertForceDeadLettered(
            reason = "A row below the reclaim threshold should not be force-dead-lettered",
            forceDeadLettered = result.forceDeadLettered,
            expectedKeys = listOf(),
        )
        tester.assertWork(key, reason = "Reclaim should count as a reclaim cycle, not a handler attempt") {
            hasState(PostTransactionWorkState.CLAIMED)
            hasReclaimCount(1)
            hasAttemptCount(0)
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `reclaim force-dead-letters a row when the next reclaim would reach the threshold`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val expiredClaimExpiresAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1)
        val key = tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        )
        tester.claimDue(queueName = queueName, claimExpiresAt = expiredClaimExpiresAt).single()

        // Two reclaim cycles keep the row in circulation before a reclaim would reach the threshold.
        repeat(2) {
            val result = tester.reclaimExpired(
                queueName = queueName,
                claimExpiresAt = expiredClaimExpiresAt,
                maxReclaimCycles = 3,
            )
            tester.assertSelectedClaimKeys(
                reason = "A row below the reclaim threshold should keep being re-dispatched",
                actualClaims = result.claims,
                expectedKeys = listOf(key),
            )
        }
        tester.assertWork(key, reason = "Each no-outcome reclaim advances the lifetime count") {
            hasReclaimCount(2)
            hasAttemptCount(0)
        }

        val forced = tester.reclaimExpired(queueName = queueName, maxReclaimCycles = 3)

        tester.assertSelectedClaimKeys(
            reason = "A row whose next reclaim would reach the threshold should not be re-dispatched",
            actualClaims = forced.claims,
            expectedKeys = listOf(),
        )
        tester.assertForceDeadLettered(
            reason = "A row whose next reclaim would reach the threshold should be force-dead-lettered at reclaim time",
            forceDeadLettered = forced.forceDeadLettered,
            expectedKeys = listOf(key),
        )
        tester.assertWork(key, reason = "Force-dead-letter is terminal and preserves the diagnostic counts") {
            hasState(PostTransactionWorkState.DEAD_LETTERED)
            hasReclaimCount(2)
            hasAttemptCount(0)
            hasNoClaimOwnership()
            hasLastError(REPEATED_RECLAIM_WITHOUT_OUTCOME_ERROR)
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `origin is stored on insert and carried by due and reclaimed claims`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val key = tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
            origin = TestPostTransactionWorkOrigin.OTHER_TEST,
        )

        tester.assertWork(key, "Inserted work should keep its origin") {
            hasOrigin(TestPostTransactionWorkOrigin.OTHER_TEST)
        }
        val claim = tester.claimDue(
            queueName = queueName,
            claimExpiresAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusSeconds(1),
        ).single()
        assertThat(claim.origin)
            .describedAs("A due claim should carry the row's origin. Actual claim=$claim")
            .isEqualTo(TestPostTransactionWorkOrigin.OTHER_TEST.label)

        val reclaimed = tester.reclaimExpired(queueName).claims.single()
        assertThat(reclaimed.origin)
            .describedAs("A reclaimed claim should carry the row's origin. Actual claim=$reclaimed")
            .isEqualTo(TestPostTransactionWorkOrigin.OTHER_TEST.label)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `insert stamps created_at and updated_at and lifecycle writes advance updated_at while preserving created_at`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val key = tester.insertPending(
            queueName = queueName,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
        )

        val inserted = tester.requireWork(key, "Inserted work should carry audit timestamps")
        assertThat(inserted.updatedAt)
            .describedAs("Insert should stamp updated_at no earlier than created_at. Actual work=$inserted")
            .isGreaterThanOrEqualTo(inserted.createdAt)

        val claim = tester.claimDue(queueName).single()
        assertThat(claim.createdAt)
            .describedAs("A claim should carry the row's created_at for end-to-end latency. Actual claim=$claim")
            .isEqualTo(inserted.createdAt)
        val claimed = tester.requireWork(key, "Claimed work should keep created_at and refresh updated_at")
        assertThat(claimed.createdAt)
            .describedAs("created_at should be immutable across lifecycle writes. Actual work=$claimed")
            .isEqualTo(inserted.createdAt)
        assertThat(claimed.updatedAt)
            .describedAs("Claiming should refresh updated_at. Actual work=$claimed")
            .isGreaterThanOrEqualTo(inserted.updatedAt)

        tester.writeOutcome(
            claim = claim,
            outcome = PostTransactionWorkOutcome.Succeeded(recordedAt = PostTransactionWorkStoreTester.DEFAULT_NOW),
        )
        val succeeded = tester.requireWork(key, "Terminal work should keep created_at and a final updated_at")
        assertThat(succeeded.createdAt)
            .describedAs("created_at should survive into the terminal row. Actual work=$succeeded")
            .isEqualTo(inserted.createdAt)
        assertThat(succeeded.updatedAt)
            .describedAs("Outcome write should refresh updated_at on the terminal row. Actual work=$succeeded")
            .isGreaterThanOrEqualTo(claimed.updatedAt)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `coalescing deletes all but the newest active row per subject and leaves other work claimable`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val dueAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1)
        val duplicateKeys = (1..3).map {
            tester.insertPending(queueName = queueName, subject = "p_1", nextAttemptAt = dueAt)
        }
        val otherSubjectKey = tester.insertPending(queueName = queueName, subject = "p_2", nextAttemptAt = dueAt)
        val noSubjectKey = tester.insertPending(queueName = queueName, subject = null, nextAttemptAt = dueAt)

        // Pin the survivor with distinct created_at values so both backends must agree that the newest row wins.
        // Whole-second gaps keep the test off the work_id tie-break, which the fake and Cockroach order differently.
        // The newest is the first-inserted row, so a survivor of duplicateKeys[0] proves created_at -- not insert
        // order -- decides.
        val createdBase = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(10)
        tester.overwriteCreatedAt(duplicateKeys[0], createdBase.plusSeconds(2))
        tester.overwriteCreatedAt(duplicateKeys[1], createdBase)
        tester.overwriteCreatedAt(duplicateKeys[2], createdBase.plusSeconds(1))
        val expectedSurvivor = duplicateKeys[0]

        val deletedCount = tester.deleteRedundantWork(queueName)

        assertThat(deletedCount)
            .describedAs("Coalescing should delete every duplicate but the survivor for the subject")
            .isEqualTo(2)
        val survivingDuplicates = duplicateKeys.filter { tester.get(it) != null }
        assertThat(survivingDuplicates)
            .describedAs("Only the newest duplicate by created_at should survive. Surviving=$survivingDuplicates")
            .containsExactly(expectedSurvivor)
        tester.assertWorkState(
            reason = "The surviving duplicate should stay claimable",
            key = expectedSurvivor,
            expectedState = PostTransactionWorkState.PENDING,
        )
        tester.assertWorkState(
            reason = "A subject with a single active row should be untouched",
            key = otherSubjectKey,
            expectedState = PostTransactionWorkState.PENDING,
        )
        tester.assertWorkState(
            reason = "Rows without a subject should never be coalesced",
            key = noSubjectKey,
            expectedState = PostTransactionWorkState.PENDING,
        )

        assertThat(tester.deleteRedundantWork(queueName))
            .describedAs("Coalescing should be a no-op once each subject has a single active row")
            .isEqualTo(0)

        val claims = tester.claimDue(queueName)
        assertThat(claims.map { it.key })
            .describedAs("Deleted rows must not be claimable; the survivor and untouched work still are")
            .hasSize(3)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `serialize by subject skips a subject with a live claim until it completes`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val dueAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1)
        val firstKey = tester.insertPending(queueName = queueName, subject = "s", nextAttemptAt = dueAt)
        val firstClaim = tester.claimDue(queueName, subjectIsUnitOfWork = true).single()

        // A new record for the same subject arrives while the first claim is in flight.
        val secondKey = tester.insertPending(queueName = queueName, subject = "s", nextAttemptAt = dueAt)
        val otherSubjectKey = tester.insertPending(queueName = queueName, subject = "other", nextAttemptAt = dueAt)

        val whileInFlight = tester.claimDue(queueName, subjectIsUnitOfWork = true)
        tester.assertSelectedClaimKeys(
            reason = "A subject with a live claim should not be claimed again; a different subject still is",
            actualClaims = whileInFlight,
            expectedKeys = listOf(otherSubjectKey),
        )
        tester.assertWorkState(
            reason = "The queued same-subject row should stay pending until the in-flight claim completes",
            key = secondKey,
            expectedState = PostTransactionWorkState.PENDING,
        )

        tester.writeOutcome(
            claim = firstClaim,
            outcome = PostTransactionWorkOutcome.Succeeded(recordedAt = PostTransactionWorkStoreTester.DEFAULT_NOW),
        )

        tester.assertSelectedClaimKeys(
            reason = "Once the in-flight claim completes, the next same-subject row becomes claimable",
            actualClaims = tester.claimDue(queueName, subjectIsUnitOfWork = true),
            expectedKeys = listOf(secondKey),
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `serialize by subject skips a subject whose live claim came from reclaim`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val dueAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1)
        val firstKey = tester.insertPending(queueName = queueName, subject = "s", nextAttemptAt = dueAt)

        // The window this guard is built for is claim expiry: the live claim comes from reclaimExpired, not a fresh
        // claim. Claim with an already-expired lease, then let reclaim install the in-flight owner.
        tester.claimDue(
            queueName = queueName,
            claimExpiresAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1),
            subjectIsUnitOfWork = true,
        ).single()
        val reclaim = tester.reclaimExpired(queueName).claims.single()
        assertThat(reclaim.key)
            .describedAs("The expired claim should be reclaimed, becoming the live claim for the subject")
            .isEqualTo(firstKey)

        // A new record for the same subject arrives while the reclaimed claim is in flight.
        val secondKey = tester.insertPending(queueName = queueName, subject = "s", nextAttemptAt = dueAt)
        val otherSubjectKey = tester.insertPending(queueName = queueName, subject = "other", nextAttemptAt = dueAt)

        tester.assertSelectedClaimKeys(
            reason = "A subject whose live claim came from reclaim should still gate a new same-subject row",
            actualClaims = tester.claimDue(queueName, subjectIsUnitOfWork = true),
            expectedKeys = listOf(otherSubjectKey),
        )
        tester.assertWorkState(
            reason = "The queued same-subject row should stay pending until the reclaimed claim completes",
            key = secondKey,
            expectedState = PostTransactionWorkState.PENDING,
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `claim due work does not serialize by subject when the flag is off`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val dueAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1)
        tester.insertPending(queueName = queueName, subject = "s", nextAttemptAt = dueAt)
        tester.claimDue(queueName).single()

        val secondKey = tester.insertPending(queueName = queueName, subject = "s", nextAttemptAt = dueAt)

        tester.assertSelectedClaimKeys(
            reason = "Without the flag, a same-subject row is claimable while another is in flight",
            actualClaims = tester.claimDue(queueName),
            expectedKeys = listOf(secondKey),
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `payload wrapper copies mutable byte arrays`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val sourceBytes = "original".toByteArray()
        val key = tester.insertPending(
            queueName = queueName,
            payload = PostTransactionWorkPayload.of(sourceBytes),
        )
        sourceBytes.fill(0)

        val claim = tester.claimDue(queueName).single()
        val claimedBytes = claim.payload.toByteArray()
        claimedBytes.fill(1)

        tester.assertPayloadText(
            key = key,
            expectedText = "original",
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `re-enqueue resets a dead-lettered row to a fresh pending budget and records the revival`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val error = PostTransactionWorkError(message = "handler-bug", type = "IllegalStateException")
        val key = tester.insertDeadLettered(queueName, attemptCount = 3, reclaimCount = 1, lastError = error)
        val reEnqueuedAt = PostTransactionWorkStoreTester.DEFAULT_NOW.plusHours(1)

        tester.assertWork(key, reason = "A freshly dead-lettered row has never been revived") {
            hasState(PostTransactionWorkState.DEAD_LETTERED)
            hasReviveCount(0)
            hasNoLastRevivedAt()
        }

        val reEnqueued = tester.reEnqueueAllDeadLettered(queueName, now = reEnqueuedAt)

        assertThat(reEnqueued)
            .describedAs("Re-enqueue should report the one dead-lettered row it reset")
            .isEqualTo(1)
        tester.assertWork(key, reason = "Re-enqueue resets the retry budget while recording the revival") {
            hasState(PostTransactionWorkState.PENDING)
            hasAttemptCount(0)
            hasReclaimCount(0)
            hasReviveCount(1)
            hasLastRevivedAt(reEnqueuedAt)
            hasNoClaimOwnership()
            hasLastError(error)
        }
        assertThat(tester.requireWork(key).nextAttemptAt)
            .describedAs("Re-enqueue makes the row due at the re-enqueue instant")
            .isEqualTo(reEnqueuedAt)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `dead-letter keyset scan pages in order and respects the lower bound, cursor, upper bound, and limit`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val base = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(30)
        val firstKey = tester.insertDeadLettered(queueName, claimBucket = 1, createdAt = base.plusSeconds(1))
        val secondKey = tester.insertDeadLettered(queueName, claimBucket = 2, createdAt = base.plusSeconds(2))
        val thirdKey = tester.insertDeadLettered(queueName, claimBucket = 3, createdAt = base.plusSeconds(3))
        val k1 = deadLetterKey(firstKey, base.plusSeconds(1))
        val k2 = deadLetterKey(secondKey, base.plusSeconds(2))
        val k3 = deadLetterKey(thirdKey, base.plusSeconds(3))

        assertThat(tester.deadLetteredKeyBounds(queueName))
            .describedAs("Bounds span the queue's oldest and newest dead-letter")
            .isEqualTo(PostTransactionWorkDeadLetterBounds(min = k1, max = k3))

        assertThat(tester.scanDeadLetteredKeysFrom(queueName, from = k1, upTo = k3, limit = 2))
            .describedAs("The first page returns the two oldest keys in order")
            .containsExactly(k1, k2)
        assertThat(tester.scanDeadLetteredKeysFrom(queueName, from = k2, upTo = k3, limit = 10))
            .describedAs("The inclusive lower bound includes its own key and excludes older keys")
            .containsExactly(k2, k3)
        assertThat(tester.scanDeadLetteredKeysAfter(queueName, after = k2, upTo = k3, limit = 2))
            .describedAs("The cursor advances past already-returned keys")
            .containsExactly(k3)
        assertThat(tester.scanDeadLetteredKeysAfter(queueName, after = k3, upTo = k3, limit = 2))
            .describedAs("Nothing remains after the last key")
            .isEmpty()
        assertThat(tester.scanDeadLetteredKeysFrom(queueName, from = k1, upTo = k2, limit = 10))
            .describedAs("The inclusive upper bound excludes newer keys")
            .containsExactly(k1, k2)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `re-enqueue in range drains a queue's dead-letters batch by batch`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val base = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(30)
        val firstKey = tester.insertDeadLettered(queueName, claimBucket = 1, createdAt = base.plusSeconds(1))
        val secondKey = tester.insertDeadLettered(queueName, claimBucket = 2, createdAt = base.plusSeconds(2))
        val thirdKey = tester.insertDeadLettered(queueName, claimBucket = 3, createdAt = base.plusSeconds(3))
        val from = deadLetterKey(firstKey, base.plusSeconds(1))
        val upTo = deadLetterKey(thirdKey, base.plusSeconds(3))

        assertThat(tester.countDeadLettered(queueName))
            .describedAs("All three seeded rows are dead-lettered")
            .isEqualTo(3)

        val firstPage = tester.scanDeadLetteredKeysFrom(queueName, from = from, upTo = upTo, limit = 2)
        assertThat(tester.reEnqueueDeadLetteredInRange(queueName, firstPage.first(), firstPage.last()))
            .describedAs("The first batch re-enqueues its key-range")
            .isEqualTo(2)
        tester.assertWorkState("The oldest row is re-enqueued first", firstKey, PostTransactionWorkState.PENDING)
        tester.assertWorkState("The next-oldest row is re-enqueued first", secondKey, PostTransactionWorkState.PENDING)
        tester.assertWorkState("The newest row waits for the next batch", thirdKey, PostTransactionWorkState.DEAD_LETTERED)
        assertThat(tester.countDeadLettered(queueName))
            .describedAs("Re-enqueued rows leave the dead-letter set")
            .isEqualTo(1)

        val secondPage = tester.scanDeadLetteredKeysAfter(queueName, after = firstPage.last(), upTo = upTo, limit = 2)
        assertThat(tester.reEnqueueDeadLetteredInRange(queueName, secondPage.first(), secondPage.last()))
            .describedAs("The second batch drains the remainder")
            .isEqualTo(1)
        tester.assertWorkState("The last row is re-enqueued", thirdKey, PostTransactionWorkState.PENDING)
        assertThat(tester.countDeadLettered(queueName))
            .describedAs("Nothing dead-lettered remains")
            .isEqualTo(0)
        assertThat(tester.scanDeadLetteredKeysAfter(queueName, after = secondPage.last(), upTo = upTo, limit = 2))
            .describedAs("The keyset scan is empty once the backlog is drained")
            .isEmpty()
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `re-enqueue targets one queue and leaves other queues dead-lettered`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueA = PostTransactionWorkStoreTester.uniqueQueueName()
        val queueB = PostTransactionWorkStoreTester.uniqueQueueName()
        val deadInA = tester.insertDeadLettered(queueA)
        val deadInB = tester.insertDeadLettered(queueB)

        assertThat(listOf(tester.countDeadLettered(queueA), tester.countDeadLettered(queueB)))
            .describedAs("Each queue counts only its own dead-letters")
            .containsExactly(1L, 1L)

        assertThat(tester.reEnqueueAllDeadLettered(queueA))
            .describedAs("Re-enqueuing one queue heals only that queue")
            .isEqualTo(1)
        tester.assertWorkState("The targeted queue is re-enqueued", deadInA, PostTransactionWorkState.PENDING)
        tester.assertWorkState("Other queues are untouched", deadInB, PostTransactionWorkState.DEAD_LETTERED)

        assertThat(listOf(tester.countDeadLettered(queueA), tester.countDeadLettered(queueB)))
            .describedAs("Only the untouched queue still has dead-letters")
            .containsExactly(0L, 1L)

        assertThat(tester.reEnqueueAllDeadLettered(queueB))
            .describedAs("Re-enqueuing the remaining queue heals it")
            .isEqualTo(1)
        tester.assertWorkState("The remaining queue is re-enqueued", deadInB, PostTransactionWorkState.PENDING)
        assertThat(tester.countDeadLettered(queueB))
            .describedAs("No dead-letters remain in the remaining queue")
            .isEqualTo(0)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `re-enqueue only affects dead-lettered rows`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val dueAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(1)

        val pendingKey = tester.insertPending(queueName = queueName, claimBucket = 1, subject = null, nextAttemptAt = dueAt)

        val claimedKey = tester.insertPending(queueName = queueName, claimBucket = 2, subject = null, nextAttemptAt = dueAt)
        tester.claimDue(queueName = queueName, claimBucket = 2).single()

        val retryKey = tester.insertPending(queueName = queueName, claimBucket = 3, subject = null, nextAttemptAt = dueAt)
        tester.writeOutcome(
            claim = tester.claimDue(queueName = queueName, claimBucket = 3).single(),
            outcome = PostTransactionWorkOutcome.RetryWait(
                attemptCount = 1,
                nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW.plusHours(1),
                lastError = PostTransactionWorkError(message = "retry", type = "RetryError"),
            ),
        )

        val succeededKey = tester.insertPending(queueName = queueName, claimBucket = 4, subject = null, nextAttemptAt = dueAt)
        tester.writeOutcome(
            claim = tester.claimDue(queueName = queueName, claimBucket = 4).single(),
            outcome = PostTransactionWorkOutcome.Succeeded(recordedAt = PostTransactionWorkStoreTester.DEFAULT_NOW),
        )

        val deadKey = tester.insertDeadLettered(queueName, claimBucket = 5)

        assertThat(tester.countDeadLettered(queueName))
            .describedAs("Only the dead-lettered row counts toward the queue's dead-letters")
            .isEqualTo(1)

        assertThat(tester.reEnqueueAllDeadLettered(queueName, now = PostTransactionWorkStoreTester.DEFAULT_NOW.plusHours(1)))
            .describedAs("Only the dead-lettered row is re-enqueued")
            .isEqualTo(1)
        tester.assertWork(deadKey, reason = "The dead-lettered row is revived") {
            hasState(PostTransactionWorkState.PENDING)
            hasReviveCount(1)
        }
        tester.assertWork(pendingKey, reason = "A pending row is left alone, including its revive count") {
            hasState(PostTransactionWorkState.PENDING)
            hasReviveCount(0)
        }
        tester.assertWorkState("A claimed row is left alone", claimedKey, PostTransactionWorkState.CLAIMED)
        tester.assertWorkState("A retry-wait row is left alone", retryKey, PostTransactionWorkState.RETRY_WAIT)
        tester.assertWorkState("A succeeded row is left alone", succeededKey, PostTransactionWorkState.SUCCEEDED)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `revive count accumulates across repeated revivals`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val error = PostTransactionWorkError(message = "still-failing", type = "IllegalStateException")
        val key = tester.insertDeadLettered(queueName, claimBucket = 1, attemptCount = 2, lastError = error)

        val firstRevival = PostTransactionWorkStoreTester.DEFAULT_NOW.plusHours(1)
        assertThat(tester.reEnqueueAllDeadLettered(queueName, now = firstRevival)).isEqualTo(1)
        tester.assertWork(key, reason = "The first revival records one attempt") {
            hasState(PostTransactionWorkState.PENDING)
            hasReviveCount(1)
            hasLastRevivedAt(firstRevival)
        }

        // The handler is still broken, so the row dead-letters again before the next revival.
        val reclaim = tester.claimDue(
            queueName = queueName,
            claimBucket = 1,
            now = firstRevival,
            claimExpiresAt = firstRevival.plusMinutes(5),
        ).single()
        tester.writeOutcome(
            claim = reclaim,
            outcome = PostTransactionWorkOutcome.DeadLettered(
                attemptCount = 1,
                recordedAt = firstRevival,
                lastError = error,
            ),
        )
        tester.assertWorkState("The row dead-letters again", key, PostTransactionWorkState.DEAD_LETTERED)

        val secondRevival = PostTransactionWorkStoreTester.DEFAULT_NOW.plusHours(2)
        assertThat(tester.reEnqueueAllDeadLettered(queueName, now = secondRevival)).isEqualTo(1)
        tester.assertWork(key, reason = "A second revival accumulates the revive count and moves the timestamp") {
            hasState(PostTransactionWorkState.PENDING)
            hasReviveCount(2)
            hasLastRevivedAt(secondRevival)
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `re-enqueue over an already-drained range is a no-op`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val key = tester.insertDeadLettered(queueName)
        val bounds = tester.deadLetteredKeyBounds(queueName)
        assertThat(bounds).describedAs("The seeded dead-letter defines a key range").isNotNull()

        assertThat(tester.reEnqueueDeadLetteredInRange(queueName, bounds!!.min, bounds.max))
            .describedAs("The first pass re-enqueues the dead-letter")
            .isEqualTo(1)
        tester.assertWorkState("The row is now pending", key, PostTransactionWorkState.PENDING)

        assertThat(tester.reEnqueueDeadLetteredInRange(queueName, bounds.min, bounds.max))
            .describedAs("Re-running the same range heals nothing -- already-pending rows are ignored")
            .isEqualTo(0)
        tester.assertWork(key, reason = "The no-op second pass leaves the revive count at one") {
            hasState(PostTransactionWorkState.PENDING)
            hasReviveCount(1)
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `dead-letter reads and re-enqueue are empty on a queue with no dead-letters`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        tester.insertPending(
            queueName = queueName,
            claimBucket = 1,
            subject = null,
            nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW,
        )

        assertThat(tester.deadLetteredKeyBounds(queueName))
            .describedAs("No dead-letters means no key bounds")
            .isNull()
        assertThat(tester.countDeadLettered(queueName))
            .describedAs("No dead-letters to count")
            .isEqualTo(0)
        assertThat(tester.reEnqueueAllDeadLettered(queueName))
            .describedAs("No dead-letters to re-enqueue")
            .isEqualTo(0)
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `keyset paging and range reset fall through to the work_id tie-break when created_at is shared`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val sharedCreatedAt = PostTransactionWorkStoreTester.DEFAULT_NOW.minusMinutes(30)
        val firstBucketKey = tester.insertDeadLettered(queueName, claimBucket = 1, createdAt = sharedCreatedAt)
        val secondBucketKey = tester.insertDeadLettered(queueName, claimBucket = 2, createdAt = sharedCreatedAt)

        // Both rows share created_at, so their keys can only be separated by the work_id tie-break. Derive the order
        // from the store instead of hard-coding work ids: the fake orders UUIDs by signed compareTo and Cockroach by
        // bytes, so which key is lower differs by backend, but the tie-break behavior under test does not.
        val bounds = tester.deadLetteredKeyBounds(queueName)
        assertThat(bounds).describedAs("Two dead-letters define a range").isNotNull()
        assertThat(bounds!!.min.createdAt)
            .describedAs("Both dead-letters share a created_at")
            .isEqualTo(bounds.max.createdAt)
        assertThat(bounds.min)
            .describedAs("The shared created_at leaves only the work_id tie-break to order them")
            .isNotEqualTo(bounds.max)

        val lowerKey = listOf(firstBucketKey, secondBucketKey).single { it.workId == bounds.min.workId }
        val higherKey = listOf(firstBucketKey, secondBucketKey).single { it.workId == bounds.max.workId }

        assertThat(tester.scanDeadLetteredKeysAfter(queueName, after = bounds.min, upTo = bounds.max, limit = 10))
            .describedAs("Paging after the lower key falls through created_at equality onto the work_id tie-break")
            .containsExactly(bounds.max)
        assertThat(tester.scanDeadLetteredKeysFrom(queueName, from = bounds.max, upTo = bounds.max, limit = 10))
            .describedAs("An inclusive lower bound on the higher key excludes its lower-work_id sibling")
            .containsExactly(bounds.max)

        assertThat(tester.reEnqueueDeadLetteredInRange(queueName, bounds.min, bounds.min))
            .describedAs("A range pinned to the lower key excludes the higher-work_id sibling via the tie-break")
            .isEqualTo(1)
        tester.assertWorkState("The lower-work_id row is re-enqueued", lowerKey, PostTransactionWorkState.PENDING)
        tester.assertWorkState(
            "The higher-work_id row stays dead-lettered",
            higherKey,
            PostTransactionWorkState.DEAD_LETTERED,
        )
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(PostTransactionWorkStoreBackend::class)
    fun `backlog counts one queue's unfinished work by stage and dates its oldest due row`(
        backend: PostTransactionWorkStoreBackend,
    ) {
        val tester = backend.createTester(db)
        val queueName = PostTransactionWorkStoreTester.uniqueQueueName()
        val now = PostTransactionWorkStoreTester.DEFAULT_NOW
        val oldestDueAt = now.minusMinutes(10)
        tester.insertPending(queueName, claimBucket = 1, subject = null, nextAttemptAt = oldestDueAt)
        tester.insertPending(queueName, claimBucket = 2, subject = null, nextAttemptAt = now.minusMinutes(1))
        tester.insertPending(queueName, claimBucket = 3, subject = null, nextAttemptAt = now)
        tester.writeOutcome(
            claim = tester.claimDue(queueName, claimBucket = 3).single(),
            outcome = PostTransactionWorkOutcome.RetryWait(
                attemptCount = 1,
                nextAttemptAt = now.plusMinutes(5),
                lastError = PostTransactionWorkError(message = "transient"),
            ),
        )
        tester.insertPending(queueName, claimBucket = 4, subject = null, nextAttemptAt = now)
        tester.claimDue(queueName, claimBucket = 4, claimExpiresAt = now.plusMinutes(2))
        tester.insertPending(queueName, claimBucket = 5, subject = null, nextAttemptAt = now)
        tester.claimDue(queueName, claimBucket = 5, claimExpiresAt = now.minusMinutes(1))
        tester.insertDeadLettered(queueName, claimBucket = 6)
        tester.insertPending(queueName, claimBucket = 7, subject = null, nextAttemptAt = now)
        tester.writeOutcome(
            claim = tester.claimDue(queueName, claimBucket = 7).single(),
            outcome = PostTransactionWorkOutcome.Succeeded(recordedAt = now),
        )
        tester.insertPending(PostTransactionWorkStoreTester.uniqueQueueName(), claimBucket = 1, nextAttemptAt = now)

        assertThat(tester.backlog(queueName, now))
            .describedAs(
                "Due, backoff, live-claim, expired-claim, and dead-letter rows each count once; the succeeded row and " +
                    "another queue's work are not part of this queue's backlog",
            )
            .isEqualTo(
                PostTransactionWorkBacklog(
                    due = 2,
                    retryBackoff = 1,
                    inFlight = 1,
                    claimExpired = 1,
                    deadLettered = 1,
                    oldestDueAt = oldestDueAt,
                ),
            )
        val backoffOnlyQueueName = PostTransactionWorkStoreTester.uniqueQueueName()
        tester.insertPending(backoffOnlyQueueName, claimBucket = 1, subject = null, nextAttemptAt = now.plusMinutes(5))
        assertThat(tester.backlog(backoffOnlyQueueName, now))
            .describedAs("A queue whose only work is not yet due has nothing due, so no oldest due row")
            .isEqualTo(
                PostTransactionWorkBacklog(
                    due = 0,
                    retryBackoff = 1,
                    inFlight = 0,
                    claimExpired = 0,
                    deadLettered = 0,
                    oldestDueAt = null,
                ),
            )
        assertThat(tester.backlog(PostTransactionWorkStoreTester.uniqueQueueName(), now))
            .describedAs("A queue with no unfinished work has an empty backlog and no oldest due row")
            .isEqualTo(
                PostTransactionWorkBacklog(
                    due = 0,
                    retryBackoff = 0,
                    inFlight = 0,
                    claimExpired = 0,
                    deadLettered = 0,
                    oldestDueAt = null,
                ),
            )
    }

    private fun deadLetterKey(key: PostTransactionWorkKey, createdAt: DateTime): PostTransactionWorkDeadLetterKey {
        return PostTransactionWorkDeadLetterKey(createdAt = createdAt, workId = key.workId)
    }

    enum class PostTransactionWorkStoreBackend {
        FAKE {
            override fun createTester(db: TestCockroachDb): PostTransactionWorkStoreTester {
                return PostTransactionWorkStoreTester(FakePostTransactionWorkStore())
            }
        },
        SQLDELIGHT {
            override fun createTester(db: TestCockroachDb): PostTransactionWorkStoreTester {
                return PostTransactionWorkStoreTester(
                    store = createPostTransactionWorkStore(),
                    connectionScope = object : ConnectionScope {
                        override fun <T> execute(block: (java.sql.Connection) -> T): T =
                            db.withConnection(block)
                    },
                )
            }
        },
        ;

        abstract fun createTester(db: TestCockroachDb): PostTransactionWorkStoreTester
    }
}
