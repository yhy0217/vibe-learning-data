package com.faire.carts

import com.faire.api.ApiException.Companion.notFound
import com.faire.carts.actions.CheckoutSummaryRequest
import com.faire.carts.producers.CheckoutSummaryProducerGraph
import com.faire.carts.v2.CartRetailer
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.proto.carts.CheckoutSummaryResponseV2
import com.faire.proto.data.ShippingMethod
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

@Singleton
@TagProductArea(ProductArea.CHECKOUT)
internal class GetCheckoutSummaryService @Inject constructor(
    private val actionScopedCartRetailer: ActionScoped<CartRetailer>,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val checkoutSummaryProducerGraph: CheckoutSummaryProducerGraph,
    private val getCartRequestValidator: ValidatedGetCartRequest.Validator,
    private val checkoutBrandCartSortPolicy: CheckoutBrandCartSortPolicy,
) {
    fun getCheckoutSummary(request: CheckoutSummaryRequest): CheckoutSummaryResponseV2 {
        val retailer = actionScopedCartRetailer.get()
        val cartToken = retailer.cartToken ?: throw notFound(message = "No cart found for ${retailer.token}")

        return checkoutSummaryProducerGraph.produce(
            cartRetailer = retailer,
            validatedGetCartRequest = getCartRequestValidator.validateBrandCartsRequest(
                cartToken = cartToken,
                brandTokens = request.brandTokens.toSet(),
                retailerToken = retailer.token,
                sortBrandCartsBy = checkoutBrandCartSortPolicy.sortKeys(),
            ),
            cartToken = cartToken,
            includeOnlySelectedItems = request.includeOnlySelectedItems,
            loadStrategy = request.loadStrategy,
            shippingAddressToken = request.shippingAddressToken,
            instrumentLinkToken = request.instrumentLinkToken,
            selectedRetailerStore = request.selectedRetailerStore,
            promoCodes = request.promoCodes,
            shippingMethod = request.shippingMethodType?.let { ShippingMethod(type = it) },
            selectedPaymentTerm = request.selectedPaymentTerm,
            requestShippingEstimatePolicy = request.shippingEstimatePolicy,
            recoverFromUnpaid = request.recoverFromUnpaid,
            fromEnrollmentModal = request.fromEnrollmentModal,
            isCheckoutInterstitial = false,
            isPerfDarkRead = actionScopedRequestInformation.getIfInScope()?.isPerfDarkReads == true,
        )
    }
}
