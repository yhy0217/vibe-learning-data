// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.fromJson
import com.faire.common.toMap
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.google.gson.Gson
import com.google.gson.JsonIOException
import com.google.gson.JsonSyntaxException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

private val logger = Logger.getLogger(ProductArea.PRODUCTS_PLATFORM)

@Singleton
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@EndpointPriority(Priority.CRITICAL)
internal class BackendProductEventConsumer @Inject constructor(
    private val gson: Gson,
) : BatchReplicatedExposedEntityEventConsumer<DbBackendProduct, ProductEvent, PRODUCT>(),
    BackendProductReplicationEventConsumer {
    override fun shouldConsume(event: ProductEvent): Boolean = true

    /**
     * Product replication uses event source versions and Hibernate optimistic locking for same-row races. Avoiding the
     * inherited `FOR UPDATE` read keeps worker transactions from holding product row locks while syncing the product
     * graph; conflicting writes still fail and retry through event consumption.
     */
    override fun isCompatibleWithPessimisticWriteLock(session: ReadSession): Boolean = false

    @VisibleForTesting
    public override fun groupBatches(
        events: Map<Token<PRODUCT>, ProductEvent>,
    ): Iterable<Map<Token<PRODUCT>, ProductEvent>> {
        return events.entries.groupBy { (_, ev) -> ev.brandToken }.values
            .map { entries -> entries.toMap() }
    }

    /** Synchronously applies a serialized [ProductEvent] to the local replica. */
    fun consumeSingleEventJson(eventJson: String): Token<PRODUCT>? {
        return try {
            val event = gson.fromJson<ProductEvent>(eventJson)
            consumeBatch(listOf(event))
            event.token
        } catch (e: JsonIOException) {
            logger.warn(e, "Failed to deserialize ProductEvent JSON for eager replica sync")
            null
        } catch (e: JsonSyntaxException) {
            logger.warn(e, "Failed to deserialize ProductEvent JSON for eager replica sync")
            null
        }
    }
}
