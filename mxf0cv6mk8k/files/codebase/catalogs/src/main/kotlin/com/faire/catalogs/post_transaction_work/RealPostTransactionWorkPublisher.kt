package com.faire.catalogs.post_transaction_work

import com.faire.catalogs.post_transaction_work.PostTransactionWorkMetrics.Published
import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import com.squareup.wire.Message

fun <T : Message<T, *>> createPostTransactionWorkPublisher(
    store: PostTransactionWorkStore,
    clock: Clock,
    config: PostTransactionWorkQueueConfig<T>,
    payloadValidation: PostTransactionWorkPayloadValidation,
): PostTransactionWorkPublisher<T> = RealPostTransactionWorkPublisher(store, clock, config, payloadValidation)

/**
 * Inserts work into [store] inside the caller's transaction and counts it as [Published] once that transaction
 * commits. A payload that breaks its `faire.validation` or `tokenType` rules is rejected before anything is written,
 * failing the caller's transaction rather than dead-lettering on the worker.
 */
internal class RealPostTransactionWorkPublisher<T : Message<T, *>>(
    private val store: PostTransactionWorkStore,
    private val clock: Clock,
    private val config: PostTransactionWorkQueueConfig<T>,
    private val payloadValidation: PostTransactionWorkPayloadValidation,
) : PostTransactionWorkPublisher<T> {
    init {
        val payloadClass = checkNotNull(config.payloadAdapter.type) {
            "${config.queueName} payload adapter has no message type; Wire message adapters always declare one"
        }
        payloadValidation.prepare(payloadClass)
    }

    override fun publishEntityWork(
        session: WriteSession,
        subject: String,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey {
        return insert(
            session = session,
            claimBucket = config.shardSpace.bucketForSubject(subject),
            subject = subject,
            payload = payload,
            origin = origin,
        )
    }

    override fun publishWork(
        session: WriteSession,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey {
        return insert(
            session = session,
            claimBucket = config.shardSpace.randomBucket(),
            subject = null,
            payload = payload,
            origin = origin,
        )
    }

    private fun insert(
        session: WriteSession,
        claimBucket: Long,
        subject: String?,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey {
        payloadValidation.requireValid(payload)
        val work = PendingPostTransactionWork(
            claimBucket = claimBucket,
            queueName = config.queueName,
            subject = subject,
            payload = PostTransactionWorkPayload.of(payload.encode()),
            nextAttemptAt = clock.currentDateTime(),
            origin = origin.label,
        )
        val key = session.doWork { connection -> store.insert(connection, work) }
        session.addPostCommitTask { Published.record(config, origin.label) }
        return key
    }
}
