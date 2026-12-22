package com.faire.shop_integration.syncpos.shopify.webhook

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.ShopifyProductPullerService
import com.faire.shop_integration.syncpos.shopify.ShopifyProductPullerService.ProductByIdPullResult
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGraphQLClient
import com.faire.shop_integration.syncpos.shopify.client.ShopifyThrottledException
import com.faire.shop_integration.syncpos.shopify.webhook.ShopifyListingWebhookProductFetchMetric.Outcome
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_DATA_REPLICATION)

/**
 * Saves the one product a product listing webhook names, as a best effort, when it is missing or soft-deleted locally.
 * It gives up right away, with one attempt at Shopify, and leaves the product to the store-wide product pull when the
 * per-POS-link cap is reached, Shopify throttles or fails the request, or the local read fails. It never throws, so a
 * failed fetch cannot fail the webhook that called it. The cap itself fails open while Redis is down.
 *
 * It takes no per-store lock, so a store-wide pull writing the same product at once can be overwritten by this save,
 * and a product unlisted while the fetch is in flight can be undeleted by it. The store-wide pull the webhook queues
 * before calling this repairs both. A product that does not exist locally can be created even if it was just unlisted.
 *
 * The REST inventory-level request made while saving new variants still retries; only the GraphQL requests make a
 * single attempt.
 *
 * Each outcome is counted on [ShopifyListingWebhookProductFetchMetric].
 */
@Singleton
internal class ShopifyListingWebhookProductFetcher @Inject internal constructor(
    private val productFetchRateLimiter: ShopifyListingWebhookProductFetchRateLimiter,
    private val settings: Settings,
    private val shopifyGraphQLClient: ShopifyGraphQLClient,
    private val shopifyProductPullerService: ShopifyProductPullerService,
    private val transactor: Transactor,
) {
    /**
     * Returns null, without reading, calling Shopify or counting anything, when
     * [ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210] is off for [posLinkToken].
     */
    fun fetchIfMissingOrDeleted(
        posLinkId: Id<DbPosLink>,
        posLinkToken: Token<RETAILER_POS_LINK>,
        productId: Long,
    ): Outcome? {
        if (!settings.get(posLinkToken, ENABLE_SHOPIFY_LISTING_WEBHOOK_PRODUCT_FETCH_PER_LINK_261210)) return null

        val outcome = resolveWithinCap(posLinkId, posLinkToken, productId)
        ShopifyListingWebhookProductFetchMetric.increment(
            ShopifyListingWebhookProductFetchMetric.Labels.OUTCOME withValue outcome,
        )
        return outcome
    }

    private fun resolveWithinCap(
        posLinkId: Id<DbPosLink>,
        posLinkToken: Token<RETAILER_POS_LINK>,
        productId: Long,
    ): Outcome {
        return try {
            val isMissingOrDeleted = transactor.callPrimaryReadOnly { session ->
                PosProductQueries.singleOrNullByExternalId(session, posLinkId, productId.toString())?.deleted != false
            }
            if (!isMissingOrDeleted) return Outcome.ALREADY_PRESENT
            if (!productFetchRateLimiter.tryAcquire(posLinkToken)) return Outcome.CAPPED

            val result = shopifyGraphQLClient.withSingleAttempt {
                shopifyProductPullerService.pullProductById(posLinkId, posLinkToken, productId)
            }
            when (result) {
                ProductByIdPullResult.SAVED -> Outcome.SAVED
                ProductByIdPullResult.NOT_FOUND -> Outcome.NOT_FOUND
                ProductByIdPullResult.UNPUBLISHED -> Outcome.UNPUBLISHED
            }
        } catch (_: ShopifyThrottledException) {
            Outcome.THROTTLED
        } catch (e: Exception) {
            logger.warn(
                throwable = e,
                message = "Failed to pull the listed product; relying on the store-wide product pull",
                metadata = CustomLogDetails.metadata(
                    "posLinkToken" to posLinkToken.id,
                    "productId" to productId,
                ),
            )
            Outcome.FAILED
        }
    }
}
