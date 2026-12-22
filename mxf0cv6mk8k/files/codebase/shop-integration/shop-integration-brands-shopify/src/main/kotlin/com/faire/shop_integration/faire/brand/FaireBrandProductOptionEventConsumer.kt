package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.core.event.BatchReplicatedExposedEntityEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.faire.brand.replication.EnsureProductReplicationToShopIntegrationService
import com.faire.shop_integration.link.brand.BrandActiveShopifyIntegrationCache
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Replicates Faire-side product-option (variant) changes into shop-integration's brand-scoped mirror
 * ([DbFaireBrandProductOption]).
 *
 * Filtering: an event is consumed only when the brand has an active Shopify integration. Marked [Priority.CRITICAL]
 * because Shopify sync correctness — including inventory and price pushes — depends on this mirror and the matches it
 * maintains; Critical consumers are included into automated critical-event monitors.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)
@EndpointPriority(Priority.CRITICAL)
internal class FaireBrandProductOptionEventConsumer @Inject internal constructor(
    private val brandActiveShopifyIntegrationCache: BrandActiveShopifyIntegrationCache,
    private val brandProductOptionMatcher: BrandProductOptionMatcher,
    ensureProductReplicationToShopIntegrationServiceProvider: Provider<EnsureProductReplicationToShopIntegrationService>,
) : BatchReplicatedExposedEntityEventConsumer<
    DbFaireBrandProductOption,
    ProductOptionEvent,
    PRODUCT_OPTION,
    >() {
    private val ensureProductReplicationToShopIntegrationService by lazy {
        ensureProductReplicationToShopIntegrationServiceProvider.get()
    }

    override fun shouldConsume(event: ProductOptionEvent): Boolean {
        return brandActiveShopifyIntegrationCache.hasActiveShopifyIntegration(event.brandToken)
    }

    override fun beforeUpdate(events: List<ProductOptionEvent>) {
        ensureProductReplicationToShopIntegrationService.checkAndAttemptProductsReplication(
            productTokens = events.mapToSet { it.productToken },
        )
    }

    override fun onCreatedOrUpdatedEntityBatch(
        session: WriteSession,
        dbEntities: Collection<DbFaireBrandProductOption>,
        events: Collection<ProductOptionEvent>,
    ) {
        super.onCreatedOrUpdatedEntityBatch(session, dbEntities, events)

        val brandTokenByOptionToken = events.associate { it.token to it.brandToken }
        val optionsByBrandToken = dbEntities.groupBy { brandTokenByOptionToken.getValue(it.token) }

        processMatchEntriesForOptions(session, optionsByBrandToken)
    }

    private fun processMatchEntriesForOptions(
        session: WriteSession,
        optionsByBrandToken: Map<Token<TokenType.BRAND>, List<DbFaireBrandProductOption>>,
    ) {
        for ((brandToken, dbOptions) in optionsByBrandToken) {
            val dbBrandLink = BrandLinkQueries.findActiveByBrandToken(session, brandToken) ?: continue
            brandProductOptionMatcher.createMatchRowsForOptionsIfMissing(session, dbBrandLink, dbOptions)
            brandProductOptionMatcher.updateMatchesForDeletedOptions(session, dbBrandLink, dbOptions)
        }
    }
}
