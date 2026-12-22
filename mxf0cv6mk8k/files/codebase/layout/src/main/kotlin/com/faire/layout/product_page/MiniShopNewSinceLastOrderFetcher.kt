package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.MINI_SHOP_CAROUSEL_MAX_PRODUCTS
import com.faire.layout.product_page.MoreFromBrandRecommendationService.Companion.PDP_PRODUCT_EXCLUSION_CAPACITY
import com.faire.layout.product_page.metrics.MiniShopNewSinceFailedMetric
import com.faire.layout.product_page.metrics.MiniShopNewSinceFailure
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.RequestPaginationData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

private val logger = Logger.getLogger(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
private val CONTAINER = ProductContainerDefinition(
    productSurfaceContainer = ProductSurfaceContainer.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL,
    productContainerVariant = ProductContainerVariant.PRODUCT_MINI_BRAND_SHOP_CONTEXTUAL_NEW_SINCE_LAST_ORDER,
)

@Singleton
@TagProductArea(ProductArea.PRODUCT_PAGE_MINISHOP_AND_RECOMMENDATIONS)
internal class MiniShopNewSinceLastOrderFetcher @Inject constructor(
    private val searchClient: SearchBrandProductsClient,
) {
    private val slowLogger = SlowLogger(logger)

    fun fetch(context: LayoutCompilerContext, anchor: DateTime): MiniShopNewSinceProducts? {
        val brand = context.brand?.token?.toToken<BRAND>() ?: return null
        val product = context.identifier?.toToken<PRODUCT>() ?: return null
        val requestId = context.requestId ?: return null
        val response = try {
            searchClient.searchBrandProducts(
                caller = Caller.MINI_SHOP_NEW_SINCE_LAST_ORDER,
                brandToken = brand,
                retailerToken = context.retailerTokenOptional,
                paginationData = RequestPaginationData(
                    pageNumber = 1,
                    pageSize = (MINI_SHOP_CAROUSEL_MAX_PRODUCTS + PDP_PRODUCT_EXCLUSION_CAPACITY).toLong(),
                ),
                requestId = requestId,
                filterKeys = listOf("sorting:newest"),
                firstPurchasableAfter = anchor,
                sortByFirstPurchasableAt = true,
                productContainerDefinition = CONTAINER,
            )
        } catch (e: Exception) {
            slowLogger.warn(
                key = "buy-mode-new-since-search-failed",
                throwable = e,
                messageSupplier = { "Buy Mode new-since-last-order search failed" },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "brandToken" to brand.id,
                        "productToken" to product.id,
                        "requestId" to requestId,
                    )
                },
            )
            MiniShopNewSinceFailedMetric.increment(
                MiniShopNewSinceFailedMetric.Labels.REASON withValue MiniShopNewSinceFailure.SEARCH_ERROR,
            )
            return null
        }
        if (!response.firstPurchasableFilterApplied) {
            MiniShopNewSinceFailedMetric.increment(
                MiniShopNewSinceFailedMetric.Labels.REASON withValue MiniShopNewSinceFailure.FILTER_NOT_APPLIED,
            )
            return null
        }
        val products = response.productTokens.asSequence()
            .filterNot { it == product }
            .distinct()
            .take(MINI_SHOP_CAROUSEL_MAX_PRODUCTS)
            .toList()
        if (products.size < MiniShopProductAllocator.VISIBLE_ROW_SIZE) return null

        return MiniShopNewSinceProducts(products, response.postSlottingCandidateSetId)
    }
}

internal data class MiniShopNewSinceProducts(
    val productTokens: List<Token<PRODUCT>>,
    val postSlottingCandidateSetId: String?,
)
