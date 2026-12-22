package com.faire.catalogs.brand.service

import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.persistence.queries.CatalogProductOptionPurchasabilityTrackingQueries
import com.faire.catalogs.products.settings.CatalogsProductsSetting.EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927
import com.faire.catalogs.proto.GetRecentlyOosProductOptionsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.http.safeExecute
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.retailers.pos.internal.GetBrandInventorySyncEnabledRequest
import com.faire.retailers.pos.internal.GetBrandInventorySyncEnabledResponse
import com.faire.retailers.pos.internal.RetailersPosInternalClient
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val emptyBannerResponse = GetRecentlyOosProductOptionsResponse(
    mostRecentOosProductOption = null,
    recentlyOosProductOptionsCount = 0,
)

/**
 * Service for retrieving recently out-of-stock(OOS) product option information to power brand-facing inventory alerts.
 *
 * This service provides data for displaying a banner to brand users showing their most recently OOS product options.
 * It queries [DbCatalogProductOptionPurchasabilityTracking] to find product options that went OOS within the last 14 days,
 * returning both the single most recent OOS product option and a count of all recently sold-out product options.
 *
 * The service specifically tracks product options that are currently SALES_PAUSED and have a recorded
 * lastBecameUnpurchasableAt timestamp within the 14-day window. Product options that have come back in stock are excluded from the results.
 *
 * When a product option has experienced multiple OOS events, the service uses
 * the most recent OOS timestamp to determine recency and ordering.
 *
 * Note: This service integrates with shop-integration to suppress OOS banners for brands with Shopify inventory sync enabled.
 */

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@OpenForTesting
internal class RecentlyOosProductsService @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val shopIntegrationClient: RetailersPosInternalClient,
    private val settings: Settings,
) {
    fun getRecentlyOosProductOptions(brandToken: Token<BRAND>): GetRecentlyOosProductOptionsResponse {
        // Precondition 1: exclude brands with inventory sync turned on
        if (isBrandInventorySyncEnabled(brandToken)) {
            return emptyBannerResponse
        }

        return transactor.callPrimaryReadOnly { session ->
            // Precondition 2: Brand must be active
            if (!BrandQueries.isActiveByToken(session, brandToken)) {
                return@callPrimaryReadOnly emptyBannerResponse
            }

            // Precondition 3: Brand must have OOS products in last 14 days
            val excludeDormant = settings.getAndRecordAssignment(brandToken, EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927)
            val fourteenDaysAgo = clock.currentDateTime().minusDays(14).withTimeAtStartOfDay()
            val recentlyOosProductOptionsCount = CatalogProductOptionPurchasabilityTrackingQueries
                .countRecentlyOosByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    since = fourteenDaysAgo,
                    excludeDormant = excludeDormant,
                )

            if (recentlyOosProductOptionsCount == 0L) {
                return@callPrimaryReadOnly emptyBannerResponse
            }

            val mostRecentOption = CatalogProductOptionPurchasabilityTrackingQueries
                .findMostRecentlyOosByBrandToken(
                    session = session,
                    brandToken = brandToken,
                    since = fourteenDaysAgo,
                    excludeDormant = excludeDormant,
                )

            val mostRecentOosProductOption = mostRecentOption?.let { option ->
                GetRecentlyOosProductOptionsResponse.MostRecentOosProductOption(
                    productToken = option.productToken.id,
                    productName = option.productName,
                    productOptionToken = option.productOptionToken.id,
                    productOptionName = option.productOptionName,
                    lastBecameUnpurchasableAt = option.lastBecameUnpurchasableAt!!.millis,
                )
            }

            GetRecentlyOosProductOptionsResponse(
                mostRecentOosProductOption = mostRecentOosProductOption,
                recentlyOosProductOptionsCount = recentlyOosProductOptionsCount,
            )
        }
    }

    /**
     * Checks if a brand has Shopify inventory sync enabled through their active shop integration link.
     *
     * Makes an RPC call to shop-integration service's GetBrandInventorySyncEnabled endpoint, which queries
     * the DbBrandLink table for active integrations with inventory_sync_enabled=true.
     *
     * @param brandToken The brand token to check for inventory sync status
     * @return true if the brand has an active Shopify integration with inventory sync enabled, false otherwise.
     *         Defaults to true on RPC failure as a safety measure to avoid showing the banner to brands
     */
    private fun isBrandInventorySyncEnabled(brandToken: Token<BRAND>): Boolean {
        val inventorySyncStatus = shopIntegrationClient.GetBrandInventorySyncEnabled().safeExecute(
            request = GetBrandInventorySyncEnabledRequest(brandToken = brandToken.id),
            defaultResponse = { _, throwable ->
                logger.warn("RecentlyOosProductsService cannot reach shop-integration server: ${throwable.message}")
                return@safeExecute GetBrandInventorySyncEnabledResponse(
                    inventorySyncEnabled = true,
                )
            },
        )
        return inventorySyncStatus.inventorySyncEnabled == true
    }
}
