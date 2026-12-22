package com.faire.catalogs.false_oos.service

import com.faire.catalogs.false_oos.service.FalseOosDetectionService.InventorySource.CATALOG_CONNECT
import com.faire.catalogs.false_oos.service.FalseOosDetectionService.InventorySource.SHOPIFY
import com.faire.catalogs.products.settings.CatalogsProductsSetting.EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927
import com.faire.catalogs.settings.FalseOosNudgeSetting.FALSE_OOS_NUDGE_XP_260325
import com.faire.catalogs.web_bridge.service.search.WebBridgeInStockLookup
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.env.Env
import com.faire.core.http.safeExecute
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.pos.internal.GetBrandInventorySyncEnabledRequest
import com.faire.retailers.pos.internal.GetBrandInventorySyncEnabledResponse
import com.faire.retailers.pos.internal.GetBrandLinkSummaryRequest
import com.faire.retailers.pos.internal.GetBrandLinkSummaryResponse
import com.faire.retailers.pos.internal.GetBrandProductOptionInventoryRequest
import com.faire.retailers.pos.internal.GetBrandProductOptionInventoryResponse
import com.faire.retailers.pos.internal.RetailersPosInternalClient
import com.faire.settings.Settings
import com.faire.shop_integration.BrandLinkSummary
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

/**
 * Detects "false out-of-stock" (false OOS) products for a brand: products that are OOS on Faire but
 * still in stock on the brand's external source of truth (Shopify or a Catalog Connect crawl).
 *
 * Detection flow:
 *  1. Check the [FALSE_OOS_NUDGE_XP_260325] experiment. Control brands return [shouldShowBanner] =
 *     false immediately without any downstream calls.
 *  2. Fetch OOS Faire products for the brand.
 *  3. Look up the brand's external integration via [RetailersPosInternalClient.GetBrandLinkSummary].
 *     - If a Shopify link exists, the Shopify inventory path is used.
 *     - Otherwise we fall back to the Catalog Connect (WebBridge) path.
 *  4. For Shopify brands, check [RetailersPosInternalClient.GetBrandInventorySyncEnabled]. Brands
 *     with auto-sync turned on are ineligible (Shopify already pushes inventory updates) and we
 *     return shouldShowBanner = false.
 *  5. Pull external in-stock signals:
 *     - Shopify path: [RetailersPosInternalClient.GetBrandProductOptionInventory] (which queries
 *       DbInventoryCount in shop-integration; no live Shopify API call).

 *     - Catalog Connect path: [WebBridgeInStockLookup.findInStockFaireProductOptionTokens] in this
 *       process. Queries the WebBridge Elasticsearch index directly by Faire product-option token
 *       and returns only those marked `inStock = true` by the most recent crawl.
 *  6. Cross-reference Faire OOS products against external in-stock products and sort the result
 *     by 180-day GMV descending.
 *
 * Detection results are cached in Redis keyed by brand_token: 3 hours in production, 1 minute on
 * staging/prerelease so manual testing isn't blocked on stale results.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@OpenForTesting
internal class FalseOosDetectionService @Inject internal constructor(
    private val settings: Settings,
    private val shopIntegrationClient: RetailersPosInternalClient,
    private val webBridgeInStockLookup: WebBridgeInStockLookup,
    private val dataLoader: DataLoader,
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
    env: Env,
) {
    private val resultCache = redisOnlyCacheProvider.getRedisLoadingCache<Token<BRAND>, FalseOosDetectionResult>(
        cacheName = "FalseOosDetectionService.resultCache",
        expireAfter = if (env.isStagingOrPrerelease) STAGING_CACHE_TTL else PRODUCTION_CACHE_TTL,
        valueTypeLiteral = typeLiteral<FalseOosDetectionResult>(),
        loader = { brandTokens ->
            brandTokens.associateWith { runDetection(it) }
        },
        cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.PRODUCT_PURCHASABILITY,
    )

    /**
     * Returns the detection result for [brandToken]. Hits the Redis cache when available
     * ([PRODUCTION_CACHE_TTL] / [STAGING_CACHE_TTL]).
     *
     * For brands in the experiment's control group we short-circuit and return
     * [emptyResult] without ever populating the cache or making any downstream calls.
     */
    fun detectFalseOos(brandToken: Token<BRAND>): FalseOosDetectionResult {
        if (!settings.getAndRecordAssignment(brandToken, FALSE_OOS_NUDGE_XP_260325)) {
            return emptyResult
        }
        return resultCache.get(brandToken)
    }

    /**
     * Drop any cached detection result for [brandToken] so the next call to [detectFalseOos]
     * re-runs the pipeline. Called by [FalseOosExclusionService] on exclusion writes so that
     * just-dismissed options stop driving the banner immediately (rather than after the cache
     * TTL elapses); the exclusion-filter inside `RealFalseOosDetectionDataLoader` would otherwise
     * be bypassed by the cached result.
     */
    fun invalidate(brandToken: Token<BRAND>) {
        resultCache.delete(brandToken)
    }

    private fun runDetection(brandToken: Token<BRAND>): FalseOosDetectionResult {
        val oosProducts = dataLoader.findOosProductsForBrand(
            brandToken = brandToken,
            excludeDormant = settings.getAndRecordAssignment(brandToken, EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927),
        )
        if (oosProducts.isEmpty()) {
            return emptyResult
        }

        val linkSummary = getBrandLinkSummary(brandToken)
        val isShopifyLinked = linkSummary?.link_ref?.type == RetailerPosType.SHOPIFY

        if (isShopifyLinked) {
            // Brands with auto-sync enabled are ineligible: Shopify already keeps inventory in sync.
            if (isBrandInventorySyncEnabled(brandToken)) {
                return autoSyncIneligibleResult
            }
            return runShopifyDetection(brandToken, oosProducts)
        }

        return runCatalogConnectDetection(brandToken, oosProducts)
    }

    private fun runShopifyDetection(
        brandToken: Token<BRAND>,
        oosProducts: List<OosProduct>,
    ): FalseOosDetectionResult {
        // Use fold-with-seed rather than reduce so an empty `oosProducts` doesn't throw
        // UnsupportedOperationException on the empty chunk list. Currently guarded upstream
        // (runDetection short-circuits on empty oosProducts), but keeping the function
        // independently safe avoids a latent crash if that guard ever moves.
        val quantitiesByOptionToken = oosProducts
            .chunked(SHOPIFY_INVENTORY_REQUEST_CHUNK_SIZE)
            .fold(mapOf<String, Long>()) { acc, chunk ->
                acc + fetchShopifyInventory(brandToken, chunk.map { it.productOptionToken.id })
            }

        val falseOosProducts = oosProducts
            .filter { product ->
                val available = quantitiesByOptionToken[product.productOptionToken.id] ?: 0L
                available >= product.caseSize
            }
            .sortedByDescending { it.last180DGmv }

        return buildResult(falseOosProducts, SHOPIFY)
    }

    private fun fetchShopifyInventory(
        brandToken: Token<BRAND>,
        productOptionTokenIds: List<String>,
    ): Map<String, Long> {
        return shopIntegrationClient.GetBrandProductOptionInventory().safeExecute(
            request = GetBrandProductOptionInventoryRequest(
                brandToken = brandToken.id,
                productOptionTokens = productOptionTokenIds,
            ),
            defaultResponse = { _, throwable ->
                logger.warn(
                    "FalseOosDetectionService cannot reach shop-integration GetBrandProductOptionInventory: " +
                        "${throwable.message}",
                )
                GetBrandProductOptionInventoryResponse()
            },
        ).productOptionTokenToAvailableQuantity
    }

    private fun runCatalogConnectDetection(
        brandToken: Token<BRAND>,
        oosProducts: List<OosProduct>,
    ): FalseOosDetectionResult {
        if (oosProducts.isEmpty()) {
            return FalseOosDetectionResult(
                shouldShowBanner = false,
                falseOosCount = 0,
                topProduct = null,
                falseOosProducts = listOf(),
                inventorySource = CATALOG_CONNECT,
                isAutoSyncIneligible = false,
            )
        }

        val inStockFaireOptionTokens = webBridgeInStockLookup.findInStockFaireProductOptionTokens(
            brandToken = brandToken,
            faireProductOptionTokens = oosProducts.map { it.productOptionToken.id },
        )

        val falseOosProducts = oosProducts
            .filter { it.productOptionToken.id in inStockFaireOptionTokens }
            .sortedByDescending { it.last180DGmv }

        return buildResult(falseOosProducts, CATALOG_CONNECT)
    }

    private fun buildResult(
        falseOosProducts: List<OosProduct>,
        inventorySource: InventorySource,
    ): FalseOosDetectionResult {
        val top = falseOosProducts.firstOrNull()
        return FalseOosDetectionResult(
            shouldShowBanner = top != null,
            falseOosCount = falseOosProducts.size,
            topProduct = top?.let { product ->
                TopProduct(
                    productToken = product.productToken,
                    productOptionToken = product.productOptionToken,
                    productName = product.productName,
                    productOptionName = product.productOptionName,
                )
            },
            falseOosProducts = falseOosProducts,
            inventorySource = inventorySource,
            isAutoSyncIneligible = false,
        )
    }

    private fun getBrandLinkSummary(brandToken: Token<BRAND>): BrandLinkSummary? {
        return shopIntegrationClient.GetBrandLinkSummary().safeExecute(
            request = GetBrandLinkSummaryRequest(brandToken = brandToken.id),
            defaultResponse = { _, throwable ->
                logger.warn(
                    "FalseOosDetectionService cannot reach shop-integration GetBrandLinkSummary: ${throwable.message}",
                )
                GetBrandLinkSummaryResponse(summary = null)
            },
        ).summary
    }

    /**
     * Defaults to true on RPC failure so we never show the banner when we can't confirm sync state.
     */
    private fun isBrandInventorySyncEnabled(brandToken: Token<BRAND>): Boolean {
        val response = shopIntegrationClient.GetBrandInventorySyncEnabled().safeExecute(
            request = GetBrandInventorySyncEnabledRequest(brandToken = brandToken.id),
            defaultResponse = { _, throwable ->
                logger.warn(
                    "FalseOosDetectionService cannot reach shop-integration GetBrandInventorySyncEnabled: " +
                        "${throwable.message}",
                )
                GetBrandInventorySyncEnabledResponse(inventorySyncEnabled = true)
            },
        )
        return response.inventorySyncEnabled == true
    }

    /**
     * Loader for the OOS-product input set. Kept as an interface so the detection service can be
     * unit-tested without a database, and so the persistence-layer query lives next to other
     * Catalogs queries (the actual implementation is wired up in a separate change).
     */
    interface DataLoader {
        fun findOosProductsForBrand(brandToken: Token<BRAND>, excludeDormant: Boolean): List<OosProduct>
    }

    /**
     * One Faire product option that is currently OOS on Faire and is a candidate for false-OOS
     * detection.
     *
     * @property caseSize Number of units that must ship together. For non-case-pack options this is
     *   `1`. For case-pack options (e.g. a "6-pack"), this is the pack size — used to decide whether
     *   the available inventory is actually purchasable: if `availableQuantity < caseSize` the
     *   option is genuinely OOS even when `availableQuantity > 0`, because the brand cannot ship a
     *   full case.
     */
    data class OosProduct(
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productName: String,
        val productOptionName: String,
        val last180DGmv: Double,
        val caseSize: Long,
    )

    /** External inventory data source consulted to determine the false-OOS verdict. */
    enum class InventorySource {
        SHOPIFY,
        CATALOG_CONNECT,
    }

    data class TopProduct(
        val productToken: Token<PRODUCT>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productName: String,
        val productOptionName: String,
    )

    /**
     * Cached detection result for one brand.
     *
     * @property falseOosProducts Full ranked list of false-OOS products (sorted descending by 180-day GMV).
     *   Cursor-paginated downstream by `FalseOosProductsAction`; cached so subsequent pages do not
     *   re-run detection. Nullable purely for rolling-deploy backwards compatibility — entries cached by
     *   the previous version of this service deserialize without this field; callers treat absent as
     *   [emptyList].
     * @property isAutoSyncIneligible True when the brand has Shopify auto-sync enabled, in which case the
     *   review modal is gated off (HTTP 403) by `FalseOosProductsAction`. We cache this verdict so the
     *   gating decision survives across requests within the cache TTL without re-issuing the
     *   GetBrandInventorySyncEnabled RPC. Nullable for rolling-deploy backwards compatibility — callers
     *   treat absent as `false` (eligible).
     */
    data class FalseOosDetectionResult(
        val shouldShowBanner: Boolean,
        val falseOosCount: Int,
        val topProduct: TopProduct?,
        val falseOosProducts: List<OosProduct>? = null,
        val inventorySource: InventorySource?,
        val isAutoSyncIneligible: Boolean? = null,
    )

    companion object {
        /** TTL for cached detection results in Redis in production. */
        val PRODUCTION_CACHE_TTL: Duration = Duration.ofHours(3)

        /**
         * TTL for cached detection results in Redis on staging/prerelease. Short so manual testers see
         * inventory/exclusion changes without waiting out the production TTL or hand-busting the cache.
         */
        val STAGING_CACHE_TTL: Duration = Duration.ofMinutes(1)

        /**
         * Maximum number of product-option tokens per [RetailersPosInternalClient.GetBrandProductOptionInventory]
         * request. The server rejects requests above 500; we chunk the OOS candidate list so brands with large
         * OOS catalogs still get a full inventory cross-reference instead of silently falling back to empty.
         */
        private const val SHOPIFY_INVENTORY_REQUEST_CHUNK_SIZE = 500

        private val emptyResult = FalseOosDetectionResult(
            shouldShowBanner = false,
            falseOosCount = 0,
            topProduct = null,
            falseOosProducts = listOf(),
            inventorySource = null,
            isAutoSyncIneligible = false,
        )

        private val autoSyncIneligibleResult = FalseOosDetectionResult(
            shouldShowBanner = false,
            falseOosCount = 0,
            topProduct = null,
            falseOosProducts = listOf(),
            inventorySource = null,
            isAutoSyncIneligible = true,
        )
    }
}
