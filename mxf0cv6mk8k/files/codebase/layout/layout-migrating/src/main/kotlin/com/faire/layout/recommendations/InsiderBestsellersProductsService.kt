package com.faire.layout.recommendations

import com.faire.category.CategoryPathIdentifiers.BESTSELLERS
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutEntitiesProvider
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.search.ProductsCatNavClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.filters.SupportedCatNavFilterKeyFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

// Over-fetch so the result still fills maxProducts after the free-shipping re-check drops brands.
private const val FETCH_SIZE_MULTIPLIER = 2L

/**
 * Bestseller products restricted to brands offering the retailer Insider free shipping.
 *
 * Backs the post-order Insider carousel's no-IFS variant. Popularity-based retrieval, so it works for
 * retailers without personalization signals.
 */
@Singleton
@TagProductArea(ProductArea.INSIDER)
class InsiderBestsellersProductsService @Inject internal constructor(
    private val catNavClient: ProductsCatNavClient,
    private val filterKeyFactory: SupportedCatNavFilterKeyFactory,
    private val insiderBenefitService: CoreInsiderBenefitService,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
) {
    /**
     * @return up to [maxProducts] bestseller product tokens in search order, restricted to brands
     * with Insider free shipping for [retailer].
     */
    fun getBestsellerIfsProductTokens(
        retailer: InsiderBenefitServiceRetailer,
        maxProducts: Int,
    ): List<Token<PRODUCT>> {
        val response = catNavClient.search(
            categoryPathIdentifier = BESTSELLERS,
            retailerToken = retailer.token,
            filterKeys = listOf(filterKeyFactory.isInsiderFreeShipping()),
            paginationData = RequestPaginationData(
                pageNumber = 1,
                pageSize = FETCH_SIZE_MULTIPLIER * maxProducts,
            ),
        )
        val searchProductTokens = response.productTokens
        if (searchProductTokens.isEmpty()) return listOf()

        val productsByToken = layoutEntitiesProvider.getLayoutProductsByToken(searchProductTokens)
        val brandTokens = productsByToken.values.mapNotNullToSet { product ->
            product.brandToken?.toToken<BRAND>()
        }

        // We do both the search filter and filtering here because the search filter sometimes returns
        // non-free shipping brands. This is intended to be fixed in longer-term work to replace the
        // search RPC to retailers service to get free shipping data with replicated tables in search
        // from the retailers service as the source of truth for free shipping filters.
        val brandsWithFreeShipping = insiderBenefitService.areBrandsEligibleForFreeShipping(retailer, brandTokens)
        val freeShippingBrandTokens = brandsWithFreeShipping.filterValues { it }.keys

        return searchProductTokens
            .filter { productToken ->
                val brandToken = productsByToken[productToken]?.brandToken?.toToken<BRAND>()
                brandToken in freeShippingBrandTokens
            }
            .take(maxProducts)
    }
}
