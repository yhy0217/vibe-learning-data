package com.faire.carts.actions

import com.faire.api.ApiException
import com.faire.api.DarkReads
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.carts.GetCheckoutSummaryService
import com.faire.carts.proto.CartsServiceGetCheckoutSummaryBlockingServer
import com.faire.carts.proto.GetCheckoutSummaryRequest
import com.faire.core.logging.CriticalUserJourney.CHECKOUT
import com.faire.core.logging.LogRequest
import com.faire.core.logging.TagCriticalUserJourney
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.misk.authentication.BackendAccess
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority
import com.faire.proto.carts.CheckoutSummaryResponseV2
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.PaymentTerm
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.data.ShippingMethod
import com.faire.proto.data.UserRole.RETAILER
import com.faire.ratelimit.IpAddressBasedRateLimiterFactory
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.testing.OpenForTesting
import com.faire.webserver.MonitorLatency
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.QueryParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes.APPLICATION_JSON
import misk.web.mediatype.MediaTypes.APPLICATION_PROTOBUF

@Singleton
@TagProductArea(ProductArea.CHECKOUT)
@OpenForTesting
internal class GetCheckoutSummaryAction @Inject constructor(
    private val ipAddressBasedRateLimiterFactory: IpAddressBasedRateLimiterFactory,
    private val getCheckoutSummaryService: GetCheckoutSummaryService,
) : WebAction, CartsServiceGetCheckoutSummaryBlockingServer {
    @Get("/api/v2/carts/checkout-summary")
    @DarkReads
    @TagCriticalUserJourney([CHECKOUT])
    @ResponseContentType(APPLICATION_JSON, APPLICATION_PROTOBUF)
    @EndpointPriority(Priority.CRITICAL)
    @UserSession(allowedRoles = [RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @MonitorLatency
    fun getCheckoutSummary(
        @QueryParam("brand_tokens") brandTokens: List<String>?,
        @QueryParam("promo_codes") promoCodes: List<String>?,
        @QueryParam("shipping_method_type") shippingMethodType: ShippingMethod.ShippingMethodType?,
        @QueryParam("shipping_address_token") shippingAddressToken: String?,
        @QueryParam("recover_from_unpaid") recoverFromUnpaid: Boolean?,
        @QueryParam("from_enrollment_modal") fromEnrollmentModal: Boolean?,
        @QueryParam("shipping_estimate_policy") shippingEstimatePolicy: ShippingEstimatePolicy?,
        @QueryParam("instrument_link_token") instrumentLinkToken: String?,
        @QueryParam("selected_payment_term") selectedPaymentTerm: PaymentTerm?,
        @QueryParam("selected_retailer_store") selectedRetailerStore: String?,
        @QueryParam("load_strategy") loadStrategy: LoadStrategy?,
        @QueryParam("include_only_selected_items") includeOnlySelectedItems: Boolean?,
    ): CheckoutSummaryResponseV2 {
        if (!ipAddressBasedRateLimiterFactory.get(RateLimitConfiguration.CHECKOUT_SUMMARY_PER_SECOND).tryAcquire()) {
            throw ApiException.tooManyRequests("Cannot get checkout-summary")
        }
        return GetCheckoutSummary(
            GetCheckoutSummaryRequest(
                brandTokens = brandTokens.orEmpty(),
                promoCodes = promoCodes.orEmpty(),
                shippingMethodType = shippingMethodType,
                shippingAddressToken = shippingAddressToken,
                recoverFromUnpaid = recoverFromUnpaid,
                fromEnrollmentModal = fromEnrollmentModal,
                shippingEstimatePolicy = shippingEstimatePolicy,
                instrumentLinkToken = instrumentLinkToken,
                selectedPaymentTerm = selectedPaymentTerm,
                selectedRetailerStore = selectedRetailerStore,
                loadStrategy = loadStrategy,
                includeOnlySelectedItems = includeOnlySelectedItems,
            ),
        )
    }

    @BackendAccess
    @UserSession(allowedRoles = [RETAILER])
    @RequiredCapabilities([CapabilityEnum.RETAILER_USE_CART])
    @LogRequest
    override fun GetCheckoutSummary(request: GetCheckoutSummaryRequest): CheckoutSummaryResponseV2 {
        val parsedRequest = CheckoutSummaryRequest.parse(
            brandTokens = request.brandTokens,
            promoCodes = request.promoCodes,
            shippingMethodType = request.shippingMethodType,
            shippingAddressToken = request.shippingAddressToken,
            recoverFromUnpaid = request.recoverFromUnpaid,
            fromEnrollmentModal = request.fromEnrollmentModal,
            shippingEstimatePolicy = request.shippingEstimatePolicy,
            instrumentLinkToken = request.instrumentLinkToken,
            selectedPaymentTerm = request.selectedPaymentTerm,
            selectedRetailerStore = request.selectedRetailerStore,
            loadStrategy = request.loadStrategy,
            includeOnlySelectedItems = request.includeOnlySelectedItems,
        )
        return getCheckoutSummaryService.getCheckoutSummary(parsedRequest)
    }
}
