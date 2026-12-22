@file:TagProductArea(ProductArea.COCKROACH_DB)

package com.faire.catalogs.post_transaction_work

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.squareup.wire.Message
import java.util.UUID

/**
 * Service-owned handler for one type of durable post-transaction work.
 *
 * The worker runtime deserializes the claimed row's payload into [T] using the queue's configured
 * [ProtoAdapter][com.squareup.wire.ProtoAdapter] and calls [handle] once per work item. The handler
 * should be idempotent: the same payload may be delivered more than once after claim expiry or reclaim.
 *
 * Throwing from [handle] signals failure. The worker runtime decides whether to retry or dead-letter
 * based on the queue's retry policy — the handler does not manage its own retry state.
 */
interface PostTransactionWorkHandler<T : Message<T, *>> {
    fun handle(payload: T)
}

/**
 * Records durable post-transaction work inside the caller's active database transaction.
 *
 * Each publisher instance is bound to a single queue through its [PostTransactionWorkQueueConfig].
 * The queue name, bucket count, and payload type are fixed at construction — callers just provide
 * the session, optional subject, payload, and [origin][PostTransactionWorkOrigin].
 *
 * Work published through this interface becomes visible to workers only after the surrounding
 * transaction commits. Callers write business rows and side-effect work in the same transaction,
 * so the two are atomically committed or rolled back together.
 *
 * Two methods distinguish entity-scoped work from standalone work:
 *
 * - [publishEntityWork] records work targeted at a specific entity identified by [subject][String].
 *   The subject is hashed to assign a claim bucket, so closely-spaced edits for the same entity
 *   land in the same bucket.
 *
 * - [publishWork] records work that is not bound to a specific entity. The claim bucket is assigned
 *   randomly.
 *
 * Both methods must be called from an active write transaction, and throw [IllegalArgumentException] before writing
 * anything when the payload breaks its `faire.validation` or `(.faire.common.tokenType)` rules.
 */
interface PostTransactionWorkPublisher<T : Message<T, *>> {
    /**
     * Records durable work targeted at a specific entity.
     *
     * @param session the active write session providing the transaction context.
     * @param subject identifies the entity this work targets (e.g., a product token).
     * @param payload proto message carrying the handler input. Encoded to bytes at publish time.
     * @param origin why the work was published; stored with the row and attached to its metrics.
     * @return stable key for later reads and debugging.
     */
    fun publishEntityWork(
        session: WriteSession,
        subject: String,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey

    /**
     * Records durable work that is not bound to a specific entity.
     *
     * @param session the active write session providing the transaction context.
     * @param payload proto message carrying the handler input. Encoded to bytes at publish time.
     * @param origin why the work was published; stored with the row and attached to its metrics.
     * @return stable key for later reads and debugging.
     */
    fun publishWork(
        session: WriteSession,
        payload: T,
        origin: PostTransactionWorkOrigin,
    ): PostTransactionWorkKey
}

/**
 * Why a piece of durable work was published, such as a product create or a product update.
 *
 * [label] is stored on the row and becomes the `origin` tag on the per-item metrics, so adopters implement this with
 * an enum: labels stay a small fixed set of short snake_case values and never carry per-entity data.
 */
interface PostTransactionWorkOrigin {
    val label: String
}

/** Stable identity for one durable row and the partition used by claim workers. */
data class PostTransactionWorkKey(
    val claimBucket: Long,
    val queueName: String,
    val workId: UUID,
)
