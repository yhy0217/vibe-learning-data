package com.faire.catalogs.product_attribute_coverage

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.http.safeExecute
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.pos.internal.ActiveMatchedShopifyOptionsMissingProductAttributeSummary
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest.ProductAttribute
import com.faire.retailers.pos.internal.GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryResponse
import com.faire.retailers.pos.internal.RetailersPosInternalClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.FAIRE_PLUS)
private const val CACHE_TIME_TO_LIVE_SECONDS = 10L
private const val CACHE_NAME =
    "ActiveMatchedShopifyOptionsMissingProductAttributeSummaryCacheProvider.ActiveMatchedShopifyOptionsMissingProductAttributeSummary"

private val DEFAULT_SUMMARY = ActiveMatchedShopifyOptionsMissingProductAttributeSummary(
    isContentSyncEnabled = false,
    numOfProductOptionsMissingAttributes = 0,
    shopifyBulkProductEditLink = null,
)

@Singleton
class ActiveMatchedShopifyOptionsMissingProductAttributeSummaryCache @Inject internal constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
    private val retailersPosInternalClient: RetailersPosInternalClient,
) {
    private val cache =
        redisOnlyCacheProvider.getRedisLoadingCache<CacheKey, ActiveMatchedShopifyOptionsMissingProductAttributeSummary>(
            cacheName = CACHE_NAME,
            expireAfter = Duration.ofSeconds(CACHE_TIME_TO_LIVE_SECONDS),
            valueTypeLiteral = typeLiteral<ActiveMatchedShopifyOptionsMissingProductAttributeSummary>(),
            loader = ::loadActiveShopifyManagedProductOptions,
            cacheSerializationPerformance = CacheSerializationPerformance.STANDARD,
            productArea = ProductArea.FAIRE_PLUS,
        )

    private fun loadActiveShopifyManagedProductOptions(
        keys: Set<CacheKey>,
    ): Map<CacheKey, ActiveMatchedShopifyOptionsMissingProductAttributeSummary> {
        return keys.associateWith { key ->
            val rpcResponse =
                retailersPosInternalClient.GetActiveMatchedShopifyOptionsMissingProductAttributeSummary()
                    .safeExecute(
                        request = GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryRequest(
                            brandToken = key.brandToken.id,
                            productAttributesToCheck = key.productAttributesToCheck,
                        ),
                    ) { _, throwable ->
                        logger.error(
                            throwable,
                            "Couldn't load active Shopify matched products options for brand with token: ${key.brandToken.id}",
                        )

                        GetActiveMatchedShopifyOptionsMissingProductAttributeSummaryResponse(
                            summary = DEFAULT_SUMMARY,
                        )
                    }

            rpcResponse.summary ?: DEFAULT_SUMMARY
        }
    }

    fun getActiveMatchedShopifyOptionsMissingProductAttributeSummary(
        brandToken: Token<BRAND>,
        productAttributesToCheck: List<ProductAttribute>,
    ): ActiveMatchedShopifyOptionsMissingProductAttributeSummary {
        return cache.get(CacheKey(brandToken, productAttributesToCheck))
    }

    private data class CacheKey(
        val brandToken: Token<BRAND>,
        val productAttributesToCheck: List<ProductAttribute>,
    )
}
