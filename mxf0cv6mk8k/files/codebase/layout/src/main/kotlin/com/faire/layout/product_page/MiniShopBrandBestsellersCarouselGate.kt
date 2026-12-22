package com.faire.layout.product_page

import com.faire.category.CategoryNames
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.ActionScopedCacheProvider
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.LayoutServiceSetting.PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED
import com.faire.layout.OnClickEventNames.MINI_BRAND_BESTSELLERS_CAROUSEL
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MINI_SHOP_CAROUSEL_MAX_PRODUCTS
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.typedRequest
import com.faire.orders.RetailerOrderedBrandsCache
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.ProductPageLayoutRequest
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)

private const val BESTSELLER_PRODUCTS_CACHE_NAME =
    "MiniShopBrandBestsellersCarouselGate.bestsellerProducts"

private val NO_BESTSELLERS = BestsellerProducts(
    productTokens = listOf(),
    postSlottingCandidateSetId = null,
)

/**
 * Control cedes the collection slot only to a full row of bestsellers for a new-to-brand retailer.
 * Known new-to-brand Buy Mode treatment uses [fetchBestsellerProducts] without the legacy switch or threshold.
 */
@Singleton
@RunOnRequestThread
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class MiniShopBrandBestsellersCarouselGate @Inject constructor(
    private val retailerOrderedBrandsCache: RetailerOrderedBrandsCache,
    private val searchBrandProductsClient: SearchBrandProductsClient,
    private val settings: Settings,
    actionScopedCacheProvider: ActionScopedCacheProvider,
) : Producer {

    private val slowLogger = SlowLogger(logger)

    private val bestsellerProductsCache: LoadingCacheClient<CacheKey, BestsellerProducts> =
        actionScopedCacheProvider.getLoadingCache(BESTSELLER_PRODUCTS_CACHE_NAME) { keys ->
            keys.associateWith { fetchBestsellerProducts(it) }
        }

    @Produces
    fun produces(context: LayoutCompilerContext): MiniShopBestsellersDecision {
        return MiniShopBestsellersDecision { evaluate(context) }
    }

    fun fetchBestsellerProducts(context: LayoutCompilerContext): BestsellerProducts? {
        val key = cacheKey(context) ?: return null
        return bestsellerProductsCache.get(key)
    }

    private fun evaluate(context: LayoutCompilerContext): BestsellerProducts? {
        if (!settings.get(PDP_MINI_SHOP_BRAND_BESTSELLERS_GATE_ENABLED)) return null
        if (context.typedRequest<ProductPageLayoutRequest>()?.isSDUI != true) return null

        val session = RetailerSessionData.fromSessionData(context.sessionData) ?: return null
        val retailer = context.retailer ?: return null
        val key = cacheKey(context) ?: return null
        val isNewToBrand = retailerOrderedBrandsCache.isFirstOrderForBrand(
            retailerToken = key.retailerToken,
            lastOrderAt = retailer.lastOrderedAtMillis,
            brandToken = key.brandToken,
        )
        if (!isNewToBrand) return null

        val products = bestsellerProductsCache.get(key)
        val minProducts = MiniShopBestsellersMinProductsResolver.resolve(settings, session)
        return products.takeIf { it.productTokens.size >= minProducts }
    }

    private fun cacheKey(context: LayoutCompilerContext): CacheKey? {
        return CacheKey(
            brandToken = context.brand?.token?.toToken<BRAND>() ?: return null,
            retailerToken = context.retailerTokenOptional ?: return null,
            productToken = context.identifier?.toToken<PRODUCT>() ?: return null,
            requestId = context.requestId ?: return null,
            productContainerDefinition = ComponentContainerDefinitionConverter
                .getComponentContainerDefinition(MINI_BRAND_BESTSELLERS_CAROUSEL)
                ?.productContainerDefinition ?: return null,
        )
    }

    private fun fetchBestsellerProducts(key: CacheKey): BestsellerProducts {
        // A search failure must not drop the collection recommender that consults this gate: degrade to no
        // bestsellers so the collection carousel keeps the slot rather than leaving it empty.
        val response = try {
            searchBrandProductsClient.searchBrandProducts(
                caller = Caller.MINI_SHOP_BRAND_BESTSELLERS,
                brandToken = key.brandToken,
                retailerToken = key.retailerToken,
                paginationData = RequestPaginationData(
                    pageNumber = 1L,
                    // +1 to cover the one slot lost when the anchor product is itself one of the brand's
                    // bestsellers; searchBrandProducts has no anchor/exclude param to drop it server-side.
                    pageSize = (MINI_SHOP_CAROUSEL_MAX_PRODUCTS + 1).toLong(),
                ),
                category = CategoryNames.BESTSELLERS,
                requestId = key.requestId,
                productContainerDefinition = key.productContainerDefinition,
            )
        } catch (e: Exception) {
            slowLogger.warn(
                key = "buy-mode-bestsellers-search-failed",
                throwable = e,
                messageSupplier = { "Buy Mode brand bestsellers search failed" },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "brandToken" to key.brandToken.id,
                        "productToken" to key.productToken.id,
                        "requestId" to key.requestId,
                    )
                },
            )
            return NO_BESTSELLERS
        }
        return BestsellerProducts(
            productTokens = response.productTokens
                .asSequence()
                .filterNot { it == key.productToken }
                .distinct()
                .take(MINI_SHOP_CAROUSEL_MAX_PRODUCTS)
                .toList(),
            postSlottingCandidateSetId = response.postSlottingCandidateSetId,
        )
    }

    private data class CacheKey(
        val brandToken: Token<BRAND>,
        val retailerToken: Token<RETAILER>,
        val productToken: Token<PRODUCT>,
        val requestId: String,
        val productContainerDefinition: ProductContainerDefinition,
    )
}
