package com.faire.shipping.persistence

import com.faire.common.Token
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.observability.invariant.InvariantSeverity
import com.faire.persistence.BucketedMigratingEntityRouter
import com.faire.persistence.ServiceMigrationConfiguration
import jakarta.inject.Inject

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Resolve-then-route for ingresses that hold only an identity token (not the owner): resolves each
 * item's owner and runs the caller's block once per database the owners resolve to, each in its own
 * routed sub-scope; items whose owner does not resolve run once in a MySQL sub-scope. Must run
 * before any DB access locks the scope's `DatabaseSelector`. Subclasses supply the migration
 * configuration, resolver, and invariant labels.
 */
abstract class OwnerBucketRouter<K : Any> {
    @Inject
    protected lateinit var bucketedMigratingEntityRouter: BucketedMigratingEntityRouter

    @Inject
    private lateinit var invariantFactory: Invariant.Factory

    private val invariant by lazy { invariantFactory.create(logger) }

    protected abstract val migrationConfiguration: ServiceMigrationConfiguration<K>
    protected abstract val unresolvedOwnerInvariantKey: String
    protected abstract val unresolvedOwnerMessage: String
    protected abstract val unresolvedTokensLogKey: String

    /** Buckets commit independently, so per-bucket work must be safe to partially apply. */
    protected fun <I, T : Token<*>, R> mapEachOwnerBucket(
        items: List<I>,
        tokenOf: (I) -> T,
        resolveOwners: (List<T>) -> Map<T, K>,
        block: (List<I>) -> R,
    ): List<R> = mapEachOwnerBucketByKey(items, tokenOf, resolveOwners, { it.id }, block)

    protected fun <I, T : Token<*>> forEachOwnerBucket(
        items: List<I>,
        tokenOf: (I) -> T,
        resolveOwners: (List<T>) -> Map<T, K>,
        block: (List<I>) -> Unit,
    ) {
        mapEachOwnerBucket(items, tokenOf, resolveOwners, block)
    }

    /**
     * Like [mapEachOwnerBucket], but keyed by an arbitrary identity rather than a [Token];
     * [keyLogValueOf] supplies the value logged for items whose owner does not resolve.
     */
    protected fun <I, T : Any, R> mapEachOwnerBucketByKey(
        items: List<I>,
        keyOf: (I) -> T,
        resolveOwners: (List<T>) -> Map<T, K>,
        keyLogValueOf: (T) -> Any,
        block: (List<I>) -> R,
    ): List<R> {
        if (items.isEmpty()) return listOf()
        val ownerByKey = resolveOwners(items.map(keyOf))
        val routed = bucketedMigratingEntityRouter.mapEachRoutedBucket(
            config = migrationConfiguration,
            items = items.filter { ownerByKey[keyOf(it)] != null },
            routingKeyOf = { ownerByKey.getValue(keyOf(it)) },
        ) { bucketItems -> block(bucketItems) }

        val unrouted = items.filter { ownerByKey[keyOf(it)] == null }
        if (unrouted.isEmpty()) return routed
        invariant.recordInvariantViolationWithKey(
            key = unresolvedOwnerInvariantKey,
            message = unresolvedOwnerMessage,
            severity = InvariantSeverity.WARN,
            logMetadata = CustomLogDetails.metadata(
                "unresolvedCount" to unrouted.size,
                unresolvedTokensLogKey to unrouted.map { keyLogValueOf(keyOf(it)) },
            ),
        )
        return routed + bucketedMigratingEntityRouter.mapDefaultBucket(migrationConfiguration) { block(unrouted) }
    }

    protected fun <I, T : Any> forEachOwnerBucketByKey(
        items: List<I>,
        keyOf: (I) -> T,
        resolveOwners: (List<T>) -> Map<T, K>,
        keyLogValueOf: (T) -> Any,
        block: (List<I>) -> Unit,
    ) {
        mapEachOwnerBucketByKey(items, keyOf, resolveOwners, keyLogValueOf, block)
    }
}
