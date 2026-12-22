package com.faire.carts.actions

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INSTRUMENT_LINK
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.common.nullIfEmpty
import com.faire.common.toToken
import com.faire.proto.carts.LoadStrategy
import com.faire.proto.data.PaymentTerm
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.data.ShippingMethod

internal data class CheckoutSummaryRequest(
    val brandTokens: List<Token<BRAND>>,
    val promoCodes: List<String>,
    val shippingMethodType: ShippingMethod.ShippingMethodType?,
    val shippingAddressToken: Token<ADDRESS>?,
    val recoverFromUnpaid: Boolean,
    val fromEnrollmentModal: Boolean,
    val shippingEstimatePolicy: ShippingEstimatePolicy?,
    val instrumentLinkToken: Token<INSTRUMENT_LINK>?,
    val selectedPaymentTerm: PaymentTerm?,
    val selectedRetailerStore: Token<RETAILER_STORE>?,
    val loadStrategy: LoadStrategy?,
    val includeOnlySelectedItems: Boolean,
) {
    companion object {
        fun parse(
            brandTokens: List<String>?,
            promoCodes: List<String>?,
            shippingMethodType: ShippingMethod.ShippingMethodType?,
            shippingAddressToken: String?,
            recoverFromUnpaid: Boolean?,
            fromEnrollmentModal: Boolean?,
            shippingEstimatePolicy: ShippingEstimatePolicy?,
            instrumentLinkToken: String?,
            selectedPaymentTerm: PaymentTerm?,
            selectedRetailerStore: String?,
            loadStrategy: LoadStrategy?,
            includeOnlySelectedItems: Boolean?,
        ): CheckoutSummaryRequest {
            return CheckoutSummaryRequest(
                brandTokens = brandTokens.orEmpty().map { it.toToken() },
                promoCodes = promoCodes.orEmpty(),
                shippingMethodType = shippingMethodType,
                shippingAddressToken = shippingAddressToken?.nullIfEmpty()?.toToken(),
                recoverFromUnpaid = recoverFromUnpaid ?: false,
                fromEnrollmentModal = fromEnrollmentModal ?: false,
                shippingEstimatePolicy = shippingEstimatePolicy,
                instrumentLinkToken = instrumentLinkToken?.nullIfEmpty()?.toToken(),
                selectedPaymentTerm = selectedPaymentTerm,
                selectedRetailerStore = selectedRetailerStore?.nullIfEmpty()?.toToken(),
                loadStrategy = loadStrategy,
                includeOnlySelectedItems = includeOnlySelectedItems ?: false,
            )
        }
    }
}
