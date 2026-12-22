package com.faire.shipments.event_consumers

import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.settings.FulfillmentSetting.ENABLE_SHIPPING_PRODUCT_REPLICATION_261202
import com.faire.settings.Settings
import com.faire.shipping.fulfillment.persistence.cache.FbfBrandReplicationCache
import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentPreferences
import com.faire.shipping.persistence.DbShippingProductOptionFulfillmentPreferencesTable
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Replicates FBF brands' `ProductOptionFulfillmentPreferencesEvent` stream into shipping's CRDB
 * `product_option_fulfillment_preferences` table, keyed by `productOptionToken` and gated by a
 * default-off kill switch and cached FBF brand membership.
 */
@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ShippingProductOptionFulfillmentPreferencesBatchReplicatedEntityEventConsumer @Inject constructor(
    private val settings: Settings,
    private val fbfBrandReplicationCache: FbfBrandReplicationCache,
) : BatchReplicatedEntityEventConsumer<
    DbShippingProductOptionFulfillmentPreferences,
    ProductOptionFulfillmentPreferencesEvent,
    Token<PRODUCT_OPTION>,
    >() {
    @Inject
    @CrdbReadWrite
    override lateinit var transactor: Transactor

    override fun preFilter(
        events: List<ProductOptionFulfillmentPreferencesEvent>,
    ): List<ProductOptionFulfillmentPreferencesEvent> {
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

    override fun toEntityKey(event: ProductOptionFulfillmentPreferencesEvent): Token<PRODUCT_OPTION> {
        return event.productOptionToken
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, DbShippingProductOptionFulfillmentPreferences> {
        if (entityKeys.isEmpty()) return mapOf()

        return session.createYawnCriteria(DbShippingProductOptionFulfillmentPreferencesTable) { prefs ->
            addIn(prefs.productOptionToken, entityKeys)
        }.list().associateBy { it.productOptionToken }
    }
}
