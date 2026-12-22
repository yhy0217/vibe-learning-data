package com.faire.carts

import com.faire.api.ApiException.Companion.notFound
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.persistence.BrandQueries
import com.faire.carts.producers.GetCartListSummaryResponseProducerGraph
import com.faire.carts.proto.GetCartListSummaryResponse
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val DEFAULT_AUTOMATIC_SUMMARY_BRAND_COUNT = 5

@Singleton
@TagProductArea(ProductArea.CART)
internal class GetCartListSummaryService @Inject constructor(
    private val transactor: Transactor,
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val getCartListSummaryResponseProducerGraph: GetCartListSummaryResponseProducerGraph,
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) {
    fun getCartSummary(brandTokens: List<Token<BRAND>>?): GetCartListSummaryResponse {
        val retailer = actionScopedCartRetailer.get()
        val cartToken = retailer.cartToken ?: throw notFound(message = "No cart found for ${retailer.token}")

        val isFaireSourceEligibleRetailer = faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(
            retailerToken = retailer.token,
        )

        val brandTokensToUse = when {
            brandTokens.isNullOrEmpty() -> getAutomaticSummaryBrandTokens(
                cartToken = cartToken,
                excludeFbfBenefitBrands = isFaireSourceEligibleRetailer,
            )
            isFaireSourceEligibleRetailer -> filterToNonFbfBrandTokens(brandTokens.toSet())
            else -> brandTokens.toSet()
        }

        if (brandTokensToUse.isNullOrEmpty()) return GetCartListSummaryResponse()

        val validatedGetCartRequest = getCartRequestValidator.validateBrandCartsRequest(cartToken, brandTokensToUse, retailer.token)

        // We use brandTokens instead of brandTokensToUse here since we want the brands the _user_ selected, not that we defaulted to
        val selectedBrandsCount = brandTokens?.size ?: 0
        val cartSummary = getCartListSummaryResponseProducerGraph.produce(
            cartRetailer = retailer,
            validatedGetCartRequest = validatedGetCartRequest,
            selectedBrandsCount = selectedBrandsCount,
            includeEmptyBrandCarts = true,
        )

        if (brandTokens.isNullOrEmpty() && cartSummary.brandTokensReadyToCheckout.isEmpty()) return GetCartListSummaryResponse()

        return cartSummary
    }

    private fun getAutomaticSummaryBrandTokens(
        cartToken: Token<CART>,
        excludeFbfBenefitBrands: Boolean,
    ): Set<Token<BRAND>>? {
        val brandTokens = getBrandTokensForCart(
            cartToken = cartToken,
            excludeFbfBenefitBrands = excludeFbfBenefitBrands,
            maxResults = DEFAULT_AUTOMATIC_SUMMARY_BRAND_COUNT + 1,
        )

        return brandTokens.takeIf { it.size <= DEFAULT_AUTOMATIC_SUMMARY_BRAND_COUNT }
    }

    /**
     * cart/list-summary provides information on which brand carts are ready for checkout and can be checkout out together.
     * Faire Source brands carts cannot be checkout out alongside non-Faire Source brand carts and are excluded
     * from the summary when the retailer has access to Faire Source.
     */
    private fun filterToNonFbfBrandTokens(brandTokens: Set<Token<BRAND>>): Set<Token<BRAND>> {
        val fbfStatusMap = transactor.callPrimaryReadOnly { session ->
            BrandQueries.getFulfilledByFaireStatusMapByTokens(session, brandTokens)
        }

        val fbfBrandTokens = fbfStatusMap.filterValues { faireFulfillmentEligibilityChecker.isFbfBenefitsBrandStatusType(it) }.keys

        return brandTokens - fbfBrandTokens
    }

    private fun getBrandTokensForCart(
        cartToken: Token<CART>,
        excludeFbfBenefitBrands: Boolean,
        maxResults: Int,
    ): Set<Token<BRAND>> {
        return transactor.callPrimaryReadOnly { session ->
            BrandCartQueries.getBrandTokensInCart(
                session = session,
                cartToken = cartToken,
                maxResults = maxResults,
                includeAutoRemovedBrandCarts = false,
                excludeFbfBenefitBrands = excludeFbfBenefitBrands,
            )
        }
    }
}
