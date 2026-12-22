package com.faire.shipments.event_consumers

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.event.CrdbBatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPPING_PRODUCT_REPLICATION_261202
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.cache.FbfBrandReplicationCache
import com.faire.shipping.persistence.DbShippingProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Replicates FBF brands' `ProductOptionEvent` stream into shipping's CRDB `product_options` table,
 * gated by a default-off kill switch, cached FBF brand membership, and field-level relevance checks.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShippingProductOptionBatchReplicatedEntityEventConsumer @Inject constructor(
    private val settings: Settings,
    private val fbfBrandReplicationCache: FbfBrandReplicationCache,
) : CrdbBatchReplicatedExposedEntityEventConsumer<
    DbShippingProductOption,
    ProductOptionEvent,
    PRODUCT_OPTION,
    >() {
    override fun preFilter(events: List<ProductOptionEvent>): List<ProductOptionEvent> {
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

    override fun groupBatches(
        events: Map<Token<PRODUCT_OPTION>, ProductOptionEvent>,
    ): Iterable<Map<Token<PRODUCT_OPTION>, ProductOptionEvent>> {
        return events.values
            .sortedBy { it.token.id }
            .chunked(PRODUCT_OPTION_TXN_CHUNK_SIZE) { chunk ->
                chunk.associateBy { it.token }
            }
    }

    override fun shouldUpdateAfterSyncingChildEntities(): Boolean = false

    override fun createOrUpdateExistingIfRelevant(
        session: WriteSession,
        dbExistingEntity: DbShippingProductOption?,
        event: ProductOptionEvent,
    ): DbShippingProductOption? {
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

    companion object {
        internal const val PRODUCT_OPTION_TXN_CHUNK_SIZE = 25
    }
}
