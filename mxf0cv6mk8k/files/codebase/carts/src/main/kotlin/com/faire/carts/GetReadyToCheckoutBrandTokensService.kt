package com.faire.carts

import com.faire.carts.CoreCartSetting.MULTI_BRAND_ACTIONS_MAX_CHECKOUT_BRAND_COUNT
import com.faire.carts.persistence.BrandCartQueries
import com.faire.carts.producers.GetReadyToCheckoutBrandTokensProducerGraph
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.persistence.Transactor
import com.faire.proto.carts.BrandCartsSortBy
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
@TagProductArea(ProductArea.CART)
internal class GetReadyToCheckoutBrandTokensService @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val getReadyToCheckoutBrandTokensProducerGraph: GetReadyToCheckoutBrandTokensProducerGraph,
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
) {
    fun getReadyToCheckoutBrandTokens(): Set<Token<BRAND>> {
        val retailer = actionScopedCartRetailer.get()
        val cartToken = retailer.cartToken ?: return setOf()

        val isFaireSourceEligibleRetailer = faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(
            retailerToken = retailer.token,
        )
        val brandTokens = transactor.callPrimaryReadOnly { session ->
            BrandCartQueries.getBrandTokensInCart(
                session = session,
                cartToken = cartToken,
                maxResults = settings.get(MULTI_BRAND_ACTIONS_MAX_CHECKOUT_BRAND_COUNT).toInt(),
                includeAutoRemovedBrandCarts = false,
                excludeFbfBenefitBrands = isFaireSourceEligibleRetailer,
                sortBrandCartsBy = listOf(BrandCartsSortBy.LAST_ITEM_ADDED_AT),
            )
        }
        if (brandTokens.isEmpty()) return setOf()

        return getReadyToCheckoutBrandTokensProducerGraph.produce(
            cartRetailer = retailer,
            validatedGetCartRequest = getCartRequestValidator.validateBrandCartsRequest(
                cartToken = cartToken,
                brandTokens = brandTokens,
                retailerToken = retailer.token,
            ),
            includeEmptyBrandCarts = true,
        ).brandTokens
    }
}
