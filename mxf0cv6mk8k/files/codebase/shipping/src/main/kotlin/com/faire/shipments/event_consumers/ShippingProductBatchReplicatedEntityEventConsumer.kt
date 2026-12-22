package com.faire.shipments.event_consumers

import com.faire.catalogs.products.ProductEvent
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapToSet
import com.faire.core.event.CrdbBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPPING_PRODUCT_REPLICATION_261202
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.cache.FbfBrandReplicationCache
import com.faire.shipping.persistence.DbShippingProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Replicates FBF brands' `ProductEvent` stream into shipping's CRDB `products` table, gated by a
 * default-off kill switch, cached FBF brand membership, and field-level relevance checks.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShippingProductBatchReplicatedEntityEventConsumer @Inject constructor(
    private val settings: Settings,
    private val fbfBrandReplicationCache: FbfBrandReplicationCache,
) : CrdbBatchReplicatedExposedEntityEventConsumer<
    DbShippingProduct,
    ProductEvent,
    PRODUCT,
    >() {
    override fun preFilter(events: List<ProductEvent>): List<ProductEvent> {
        val brandTokens = events.mapToSet { it.brandToken }
        if (brandTokens.isEmpty()) {
            return listOf()
        }

        val enabledBrands = settings.batchRead(brandTokens, ENABLE_SHIPPING_PRODUCT_REPLICATION_261202)
            .filterValues { it }
            .keys
        if (enabledBrands.isEmpty()) {
            return listOf()
        }

        val fbfBrands = fbfBrandReplicationCache.filterFbfBrands(enabledBrands)
        if (fbfBrands.isEmpty()) {
            return listOf()
        }

        return events.filter { it.brandToken in fbfBrands }
    }

    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbShippingProduct?,
        event: ProductEvent,
    ): DbShippingProduct? {
        if (dbExistingEntity == null) {
            return super.createOrUpdateExistingIfRelevant(session, null, event)
        }
        if (event.version < dbExistingEntity.sourceVersion) {
            return null
        }
        if (!dbExistingEntity.hasRelevantChanges(event)) {
            return null
        }
        return doCreateOrUpdateEntity(session, dbExistingEntity, event)
    }
}
