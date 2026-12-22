// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.replication.EnsureInventoryLocationReplicationFromCatalogsService
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
@EndpointPriority(Priority.CRITICAL)
internal class BackendProductOptionEventConsumer @Inject constructor(
    private val forceProductReplicationHelper: ForceProductReplicationForDataReplicationHelper,
    private val ensureInventoryLocationReplicationService: EnsureInventoryLocationReplicationFromCatalogsService,
) :
    BatchReplicatedExposedEntityEventConsumer<DbBackendProductOption, ProductOptionEvent, PRODUCT_OPTION>(),
    BackendProductOptionReplicationEventConsumer {

    override fun shouldConsume(event: ProductOptionEvent): Boolean = true

    override fun groupBatches(
        events: Map<Token<PRODUCT_OPTION>, ProductOptionEvent>,
    ): Iterable<Map<Token<PRODUCT_OPTION>, ProductOptionEvent>> {
        val eventsByBrandTokenAndProductToken = events.entries.groupBy { (_, ev) -> ev.brandToken to ev.productToken }

        return eventsByBrandTokenAndProductToken.entries.asSequence()
            .map { (_, eventsEntries) -> eventsEntries.associate { it.toPair() } }
            .asIterable()
    }

    override fun beforeUpdate(events: List<ProductOptionEvent>) {
        // In order to ensure that we can sync the [events], we forcibly synchronize the products. We require this because
        // the join is an `id` join rather than token. Thus, it can't be lazily satisfied.
        forceProductReplicationHelper.forceReplicateProducts(
            events = events,
            getProductToken = { it.productToken },
        )
        // Options need the brand's location before their location-level inventory rows can be created. If it is still
        // missing, the option syncs without them and a later sync creates them.
        ensureInventoryLocationReplicationService.checkAndAttemptInventoryLocationReplication(
            events.mapToSet { it.brandToken },
        )
    }
}
