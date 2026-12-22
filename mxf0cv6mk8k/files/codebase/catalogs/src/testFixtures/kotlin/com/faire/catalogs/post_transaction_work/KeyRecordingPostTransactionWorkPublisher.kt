package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.squareup.wire.Message

/**
 * Decorates a real [PostTransactionWorkPublisher] and records every key it returns, so database-backed tests can drive
 * a caller and then read exactly the rows it wrote through [PostTransactionWorkStoreTester], including after rollback.
 */
@TagProductArea(ProductArea.COCKROACH_DB)
class KeyRecordingPostTransactionWorkPublisher<T : Message<T, *>>(
    private val delegate: PostTransactionWorkPublisher<T>,
) : PostTransactionWorkPublisher<T> {
    val keys: List<PostTransactionWorkKey>
        @Synchronized get() = _keys.toList()

    private val _keys = mutableListOf<PostTransactionWorkKey>()

    override fun publishEntityWork(
        session: WriteSession,
        subject: String,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey = record(delegate.publishEntityWork(session, subject, payload, origin))

    override fun publishWork(
        session: WriteSession,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey = record(delegate.publishWork(session, payload, origin))

    @Synchronized
    private fun record(key: PostTransactionWorkKey): PostTransactionWorkKey {
        _keys += key
        return key
    }
}
