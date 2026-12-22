package com.faire.catalogs.post_transaction_work

import com.faire.persistence.WriteSession
import com.squareup.wire.Message
import java.util.UUID

/**
 * Test publisher that runs [config]'s handler once the publishing transaction commits, standing in for the worker in
 * test graphs that do not install the post-transaction work runtime.
 *
 * The payload is round-tripped through the queue's adapter, as the worker would decode it, and handled in a post-commit
 * task on the publishing [WriteSession], so a rolled-back transaction runs nothing. Retries, leasing, and claim state
 * are not modelled; use [FakePostTransactionWorkPublisher] or the store tester to assert on those.
 */
class FakeCommitDispatchingPostTransactionWorkPublisher<T : Message<T, *>>(
    private val config: PostTransactionWorkQueueConfig<T>,
) : PostTransactionWorkPublisher<T> {
    override fun publishEntityWork(
        session: WriteSession,
        subject: String,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey = dispatchOnCommit(session, config.shardSpace.bucketForSubject(subject), payload)

    override fun publishWork(
        session: WriteSession,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey = dispatchOnCommit(session, config.shardSpace.randomBucket(), payload)

    private fun dispatchOnCommit(session: WriteSession, claimBucket: Long, payload: T): PostTransactionWorkKey {
        val encoded = payload.encode()
        session.addPostCommitTask { config.handler.handle(config.payloadAdapter.decode(encoded)) }
        return PostTransactionWorkKey(
            claimBucket = claimBucket,
            queueName = config.queueName,
            workId = UUID.randomUUID(),
        )
    }
}
