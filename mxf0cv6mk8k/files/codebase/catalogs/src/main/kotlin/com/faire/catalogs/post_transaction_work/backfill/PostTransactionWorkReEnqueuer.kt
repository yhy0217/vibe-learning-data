package com.faire.catalogs.post_transaction_work.backfill

import com.faire.catalogs.post_transaction_work.ConnectionScope
import com.faire.catalogs.post_transaction_work.PostTransactionWorkDeadLetterBounds
import com.faire.catalogs.post_transaction_work.PostTransactionWorkDeadLetterKey
import com.faire.catalogs.post_transaction_work.PostTransactionWorkStore
import com.faire.core.time.Clock
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Transactional bridge the dead-letter re-enqueue backfill uses to reach the durable-work store.
 *
 * Each call runs in its own short read-write transaction via [ConnectionScope], separate from any business
 * transaction. The store is deliberately clock-free, so this supplies `now` from the injected [Clock] when
 * re-enqueuing; every read method is a straight pass-through to the store.
 */
@Singleton
internal class PostTransactionWorkReEnqueuer @Inject constructor(
    private val connectionScope: ConnectionScope,
    private val store: PostTransactionWorkStore,
    private val clock: Clock,
) {
    fun bounds(queueName: String): PostTransactionWorkDeadLetterBounds? =
        connectionScope.execute { connection -> store.deadLetteredKeyBounds(connection, queueName) }

    fun count(queueName: String): Long =
        connectionScope.execute { connection -> store.countDeadLettered(connection, queueName) }

    fun scanKeysFrom(
        queueName: String,
        from: PostTransactionWorkDeadLetterKey,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long,
    ): List<PostTransactionWorkDeadLetterKey> =
        connectionScope.execute { connection ->
            store.scanDeadLetteredKeysFrom(connection, queueName, from, upTo, limit)
        }

    fun scanKeysAfter(
        queueName: String,
        after: PostTransactionWorkDeadLetterKey,
        upTo: PostTransactionWorkDeadLetterKey,
        limit: Long,
    ): List<PostTransactionWorkDeadLetterKey> =
        connectionScope.execute { connection ->
            store.scanDeadLetteredKeysAfter(connection, queueName, after, upTo, limit)
        }

    fun countInRange(
        queueName: String,
        startKey: PostTransactionWorkDeadLetterKey,
        endKey: PostTransactionWorkDeadLetterKey,
    ): Long =
        connectionScope.execute { connection ->
            store.countDeadLetteredInRange(connection, queueName, startKey, endKey)
        }

    fun reEnqueueRange(
        queueName: String,
        startKey: PostTransactionWorkDeadLetterKey,
        endKey: PostTransactionWorkDeadLetterKey,
    ): Long =
        connectionScope.execute { connection ->
            store.reEnqueueDeadLetteredInRange(connection, queueName, startKey, endKey, clock.currentDateTime())
        }
}
