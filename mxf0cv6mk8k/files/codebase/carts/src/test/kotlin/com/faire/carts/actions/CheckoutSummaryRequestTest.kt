package com.faire.carts.actions

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INSTRUMENT_LINK
import com.faire.common.TokenType.RETAILER_STORE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryRequestTest {
    @Test
    fun `defaults missing parameters`() {
        val request = parse()

        assertThat(request).isEqualTo(
            CheckoutSummaryRequest(
                brandTokens = listOf(),
                promoCodes = listOf(),
                shippingMethodType = null,
                shippingAddressToken = null,
                recoverFromUnpaid = false,
                fromEnrollmentModal = false,
                shippingEstimatePolicy = null,
                instrumentLinkToken = null,
                selectedPaymentTerm = null,
                selectedRetailerStore = null,
                loadStrategy = null,
                includeOnlySelectedItems = false,
            ),
        )
    }

    @Test
    fun `converts token parameters`() {
        val brandToken = Token.generate<BRAND>()
        val addressToken = Token.generate<ADDRESS>()
        val instrumentLinkToken = Token.generate<INSTRUMENT_LINK>()
        val retailerStoreToken = Token.generate<RETAILER_STORE>()

        val request = parse(
            brandTokens = listOf(brandToken.id),
            promoCodes = listOf("PROMO"),
            shippingAddressToken = addressToken.id,
            instrumentLinkToken = instrumentLinkToken.id,
            selectedRetailerStore = retailerStoreToken.id,
        )

        assertThat(request.brandTokens).containsExactly(brandToken)
        assertThat(request.promoCodes).containsExactly("PROMO")
        assertThat(request.shippingAddressToken).isEqualTo(addressToken)
        assertThat(request.instrumentLinkToken).isEqualTo(instrumentLinkToken)
        assertThat(request.selectedRetailerStore).isEqualTo(retailerStoreToken)
    }

    @Test
    fun `treats empty token parameters as absent`() {
        val request = parse(shippingAddressToken = "", instrumentLinkToken = "", selectedRetailerStore = "")

        assertThat(request.shippingAddressToken).isNull()
        assertThat(request.instrumentLinkToken).isNull()
        assertThat(request.selectedRetailerStore).isNull()
    }

    @Test
    fun `passes boolean flags through`() {
        val request = parse(recoverFromUnpaid = true, fromEnrollmentModal = true, includeOnlySelectedItems = true)

        assertThat(request.recoverFromUnpaid).isTrue()
        assertThat(request.fromEnrollmentModal).isTrue()
        assertThat(request.includeOnlySelectedItems).isTrue()
    }

    private fun parse(
        brandTokens: List<String>? = null,
        promoCodes: List<String>? = null,
        shippingAddressToken: String? = null,
        recoverFromUnpaid: Boolean? = null,
        fromEnrollmentModal: Boolean? = null,
        instrumentLinkToken: String? = null,
        selectedRetailerStore: String? = null,
        includeOnlySelectedItems: Boolean? = null,
    ): CheckoutSummaryRequest {
        return CheckoutSummaryRequest.parse(
            brandTokens = brandTokens,
            promoCodes = promoCodes,
            shippingMethodType = null,
            shippingAddressToken = shippingAddressToken,
            recoverFromUnpaid = recoverFromUnpaid,
            fromEnrollmentModal = fromEnrollmentModal,
            shippingEstimatePolicy = null,
            instrumentLinkToken = instrumentLinkToken,
            selectedPaymentTerm = null,
            selectedRetailerStore = selectedRetailerStore,
            loadStrategy = null,
            includeOnlySelectedItems = includeOnlySelectedItems,
        )
    }
}
