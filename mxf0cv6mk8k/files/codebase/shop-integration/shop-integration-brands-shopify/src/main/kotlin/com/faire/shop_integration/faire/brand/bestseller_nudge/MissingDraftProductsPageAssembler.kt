package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.proto.data.PaginationData
import com.faire.proto.data.Product
import com.faire.shop_integration.SearchShopifyMissingDraftsRequest
import com.faire.shop_integration.SearchShopifyMissingDraftsResponse
import com.faire.shop_integration.ShopifyMissingDraftProduct
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries.MissingDraftProductOptionRow

private val UNPUBLISHED_OPTION_LIFECYCLE_STATES = setOf(
    Product.LifecycleState.DRAFT,
    Product.LifecycleState.UNPUBLISHED,
)

@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal object MissingDraftProductsPageAssembler {
    const val BESTSELLER_RANK_THRESHOLD = 10

    fun assemble(
        rows: List<MissingDraftProductOptionRow>,
        positionByExternalId: Map<String, Int>,
        nameQuery: String?,
        sortBy: SearchShopifyMissingDraftsRequest.SortBy?,
        pageNumber: Int,
        pageSize: Int,
    ): SearchShopifyMissingDraftsResponse {
        val rankedProducts = groupAndSort(rows, positionByExternalId)
        val matchingProducts = if (nameQuery.isNullOrBlank()) {
            rankedProducts
        } else {
            rankedProducts.filter { it.name.contains(nameQuery.trim(), ignoreCase = true) }
        }
        val sortedProducts = sortProducts(matchingProducts, sortBy)

        val totalResults = sortedProducts.size
        val offset = (pageNumber - 1) * pageSize
        val pageProducts = if (offset in 0 until totalResults) {
            sortedProducts.drop(offset).take(pageSize)
        } else {
            listOf()
        }
        val pageCount = (totalResults + pageSize - 1) / pageSize

        return SearchShopifyMissingDraftsResponse(
            paginationData = PaginationData(
                pageNumber = pageNumber.toLong(),
                pageSize = pageSize.toLong(),
                pageCount = pageCount.toLong(),
                totalResults = totalResults.toLong(),
            ),
            products = pageProducts.map { it.toProto() },
        )
    }

    private fun sortProducts(
        rankedProducts: List<MissingDraftProduct>,
        sortBy: SearchShopifyMissingDraftsRequest.SortBy?,
    ): List<MissingDraftProduct> {
        return when (sortBy) {
            SearchShopifyMissingDraftsRequest.SortBy.A_TO_Z ->
                rankedProducts.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            SearchShopifyMissingDraftsRequest.SortBy.Z_TO_A ->
                rankedProducts.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.name })
            SearchShopifyMissingDraftsRequest.SortBy.MOST_RELEVANT,
            SearchShopifyMissingDraftsRequest.SortBy.SORT_BY_UNKNOWN,
            null,
            -> rankedProducts
        }
    }

    private fun groupAndSort(
        rows: List<MissingDraftProductOptionRow>,
        positionByExternalId: Map<String, Int>,
    ): List<MissingDraftProduct> {
        return rows
            .groupBy { it.faireProductToken }
            .map { (productToken, productRows) ->
                val representative = productRows.first()
                MissingDraftProduct(
                    faireProductToken = productToken,
                    faireProductId = representative.faireProductId,
                    name = representative.name,
                    imageUrl = representative.imageUrl,
                    optionCount = productRows.map { it.faireProductOptionToken }.distinct().size,
                    unpublishedOptionCount = productRows
                        .filter { it.faireProductOptionLifecycleState in UNPUBLISHED_OPTION_LIFECYCLE_STATES }
                        .map { it.faireProductOptionToken }
                        .distinct()
                        .size,
                    productIsDraft = representative.faireProductLifecycleState == Product.LifecycleState.DRAFT,
                    rank = productRows.mapNotNull { positionByExternalId[it.posProductExternalId] }.minOrNull(),
                )
            }
            .sortedWith(
                compareBy<MissingDraftProduct> { it.rank == null }
                    .thenBy { it.rank ?: 0 }
                    .thenBy { it.faireProductId.longValue() },
            )
    }

    internal data class MissingDraftProduct(
        val faireProductToken: Token<PRODUCT>,
        val faireProductId: Id<*>,
        val name: String,
        val imageUrl: String?,
        val optionCount: Int,
        val unpublishedOptionCount: Int,
        val productIsDraft: Boolean,
        val rank: Int?,
    ) {
        val isBestseller: Boolean
            get() = rank != null && rank < BESTSELLER_RANK_THRESHOLD

        fun toProto(): ShopifyMissingDraftProduct {
            return ShopifyMissingDraftProduct(
                faireProductToken = faireProductToken.id,
                name = name,
                imageUrl = imageUrl,
                optionCount = optionCount,
                isBestseller = isBestseller,
                shopifyRank = rank,
                unpublishedOptionCount = unpublishedOptionCount,
                productIsDraft = productIsDraft,
            )
        }
    }
}
