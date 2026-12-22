package com.faire.catalogs.post_transaction_work

import com.faire.common.test.ResettableFake
import com.faire.persistence.WriteSession
import com.squareup.wire.Message

private val UNUSED_CONNECTION: java.sql.Connection = java.lang.reflect.Proxy.newProxyInstance(
    java.sql.Connection::class.java.classLoader,
    arrayOf(java.sql.Connection::class.java),
) { _, method, _ ->
    throw UnsupportedOperationException(
        "FakePostTransactionWorkPublisher should not use the JDBC connection: ${method.name}",
    )
} as java.sql.Connection

/**
 * Recording fake for tests that depend on [PostTransactionWorkPublisher] without needing a database.
 *
 * Each publish call records a [PublishedWork] entry and delegates to the backing [store] so the work is also
 * available through [PostTransactionWorkStoreTester] for lifecycle assertions. Callers can inspect [published] to
 * verify what work was requested, or use the returned [PostTransactionWorkKey] to read the stored row directly.
 *
 * The [WriteSession] parameter is accepted but unused -- the fake delegates to a [FakePostTransactionWorkStore]
 * which operates in memory. Calls are synchronized because app-wide bindings reach this fake from every write,
 * including writes on worker threads.
 */
class FakePostTransactionWorkPublisher<T : Message<T, *>>(
    private val queueName: String,
    claimBuckets: Int = PostTransactionWorkShardSpace.DEFAULT_CLAIM_BUCKETS,
    private val store: PostTransactionWorkStore = FakePostTransactionWorkStore(),
) : PostTransactionWorkPublisher<T>, ResettableFake {
    private val shardSpace = PostTransactionWorkShardSpace(claimBuckets = claimBuckets)

    val published: List<PublishedWork>
        @Synchronized get() = _published.toList()

    private val _published = mutableListOf<PublishedWork>()

    /** Clears recorded [published] work, and the backing [store] when it is resettable, between test methods. */
    @Synchronized
    override fun reset() {
        _published.clear()
        (store as? ResettableFake)?.reset()
    }

    @Synchronized
    override fun publishEntityWork(
        session: WriteSession,
        subject: String,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey {
        return record(
            claimBucket = shardSpace.bucketForSubject(subject),
            subject = subject,
            payload = payload,
            origin = origin,
        )
    }

    @Synchronized
    override fun publishWork(
        session: WriteSession,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey {
        return record(
            claimBucket = shardSpace.randomBucket(),
            subject = null,
            payload = payload,
            origin = origin,
        )
    }

    private fun record(
        claimBucket: Long,
        subject: String?,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey {
        val encoded = PostTransactionWorkPayload.of(payload.encode())
        val key = store.insert(
            UNUSED_CONNECTION,
            PendingPostTransactionWork(
                claimBucket = claimBucket,
                queueName = queueName,
                subject = subject,
                payload = encoded,
                nextAttemptAt = PostTransactionWorkStoreTester.DEFAULT_NOW,
                origin = origin.label,
            ),
        )
        _published.add(PublishedWork(key = key, subject = subject, payload = encoded, origin = origin))
        return key
    }

    data class PublishedWork(
        val key: PostTransactionWorkKey,
        val subject: String?,
        val payload: PostTransactionWorkPayload,
        val origin: PostTransactionWorkOrigin,
    )
}
