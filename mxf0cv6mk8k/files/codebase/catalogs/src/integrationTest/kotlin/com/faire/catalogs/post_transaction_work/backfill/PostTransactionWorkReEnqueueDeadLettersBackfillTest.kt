package com.faire.catalogs.post_transaction_work.backfill

import app.cash.backfila.client.spi.parametersToBytes
import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.post_transaction_work.ConnectionScope
import com.faire.catalogs.post_transaction_work.PostTransactionWorkDynamicConfig
import com.faire.catalogs.post_transaction_work.PostTransactionWorkHandler
import com.faire.catalogs.post_transaction_work.PostTransactionWorkQueueDefinition
import com.faire.catalogs.post_transaction_work.PostTransactionWorkQueueModule
import com.faire.catalogs.post_transaction_work.PostTransactionWorkState
import com.faire.catalogs.post_transaction_work.PostTransactionWorkStore
import com.faire.catalogs.post_transaction_work.PostTransactionWorkStoreTester
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.data.TestRequest
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.Test

private class NoOpHandler @Inject constructor() : PostTransactionWorkHandler<TestRequest> {
    override fun handle(payload: TestRequest) = Unit
}

@TagProductArea(ProductArea.COCKROACH_DB)
private object RegisteredQueue : PostTransactionWorkQueueDefinition<TestRequest> by
PostTransactionWorkQueueDefinition.create<TestRequest, NoOpHandler>(
    queueName = PostTransactionWorkStoreTester.uniqueQueueName(),
    dynamicConfig = { PostTransactionWorkDynamicConfig(claimLeases = 1) },
)

/**
 * Runs the dead-letter re-enqueue backfill by name through embedded Backfila, so the app's real registration (startup
 * configurator over every `BackfillBackend`) and operator dispatch are exercised against the real store, with every
 * query passing the test transactor's index check. The re-enqueue details themselves are covered by the backfill's unit
 * and component tests.
 *
 * One test queue is registered so the run has a partition to heal. The worker runtime is not installed, so nothing
 * claims the revived rows and the test can observe them in their freshly revived state -- and no polling loop advances
 * the shared test clock, which `TestClock.sleepInterruptibly` does instead of sleeping.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.COCKROACH_DB)
internal class PostTransactionWorkReEnqueueDeadLettersBackfillTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        PostTransactionWorkQueueModule(RegisteredQueue),
        PostTransactionWorkReEnqueueBackfillModule,
    )

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var store: PostTransactionWorkStore

    @Inject
    private lateinit var connectionScope: ConnectionScope

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `a wet run of the registered backfill revives dead-letters in registered queues`() {
        val tester = PostTransactionWorkStoreTester(store = store, connectionScope = connectionScope)
        val deadLetters = (1..2).map { bucket ->
            tester.insertDeadLettered(RegisteredQueue.queueName, claimBucket = bucket.toLong())
        }
        val unregisteredQueueDeadLetter = tester.insertDeadLettered(PostTransactionWorkStoreTester.uniqueQueueName())

        backfila.runBackfill<PostTransactionWorkReEnqueueDeadLettersBackfill>(
            parameters = parametersToBytes(ReEnqueueDeadLettersParameters()),
        )

        for (key in deadLetters) {
            tester.assertWork(key, reason = "A wet run resets a registered queue's dead-letters to pending") {
                hasState(PostTransactionWorkState.PENDING)
                hasAttemptCount(0)
                hasNoClaimOwnership()
                hasReviveCount(1)
                hasLastRevivedAt(clock.currentDateTime())
            }
        }
        tester.assertWorkState(
            reason = "A queue the service does not register has no worker, so its dead-letters are left alone",
            key = unregisteredQueueDeadLetter,
            expectedState = PostTransactionWorkState.DEAD_LETTERED,
        )
    }
}
