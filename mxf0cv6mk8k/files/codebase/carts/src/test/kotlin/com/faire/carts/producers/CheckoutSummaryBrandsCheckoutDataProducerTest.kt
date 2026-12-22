package com.faire.carts.producers

import com.faire.carts.v2.checkout_summary.producers.BrandCheckoutTotals
import com.faire.carts.v2.checkout_summary.producers.BrandCheckoutTotalsResolver
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.orders.CalculatedBrandOrderFixture
import com.faire.orders.CalculatedOrder
import com.faire.orders.CalculatedOrderTestFixtures
import com.faire.proto.carts.CheckoutSummaryResponseV2.BrandCheckoutData
import com.faire.proto.carts.CheckoutSummaryResponseV2.BrandCheckoutData.BrandOptInCheckbox
import com.faire.proto.data.Disclaimer
import com.faire.proto.data.ProtoBrandCheckoutInputs
import com.faire.proto.data.ProtoCheckoutBlockedStateAndBrandInputs
import com.faire.proto.data.ProtoCheckoutTermsAndAuthHold
import com.faire.proto.data.TaxDetail
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

private val USD = CurrencyUnit.USD

@TagProductArea(ProductArea.CHECKOUT)
internal class CheckoutSummaryBrandsCheckoutDataProducerTest {
    private val firstBrandToken = Token.generate<BRAND>()
    private val secondBrandToken = Token.generate<BRAND>()
    private val calculatedOrder = calculatedOrder(firstBrandToken, secondBrandToken)
    private val totals = BrandCheckoutTotals(
        estimatedShippingTotal = moneyOf(8_00L, USD),
        discountTotal = moneyOf(-5_00L, USD),
        brandPromo = null,
        brandPromos = listOf(),
        cartItemTaxTotals = listOf(),
        shippingTaxTotal = null,
    )
    private val producer = CheckoutSummaryBrandsCheckoutDataProducer(
        brandCheckoutTotalsResolver = mockk<BrandCheckoutTotalsResolver> {
            every { resolve(any(), USD, USD) } returns totals
        },
    )

    @Test
    fun `keys the brand data in the calculated order's brand order with each brand's totals`() {
        val result = produce()

        assertThat(result.keys).containsExactly(firstBrandToken.id, secondBrandToken.id)
        val first = result.getValue(firstBrandToken.id)
        assertThat(first.brandName).isEqualTo("Brand ${firstBrandToken.id}")
        assertThat(first.estimatedShippingTotal).isEqualTo(totals.estimatedShippingTotal)
        assertThat(first.discountTotal).isEqualTo(totals.discountTotal)
    }

    @Test
    fun `copies the RPC brand inputs onto the brand they belong to`() {
        val optInCheckbox = BrandOptInCheckbox(message = "Share your email")
        val result = produce(
            blockedStateAndBrandInputs = ProtoCheckoutBlockedStateAndBrandInputs(
                brandInputsByBrandToken = mapOf(
                    firstBrandToken.id to ProtoBrandCheckoutInputs(
                        overInternationalLimit = true,
                        importLimit = moneyOf(2_500_00L, USD),
                        shareEmailOptInCheckbox = optInCheckbox,
                    ),
                ),
            ),
        )

        val first = result.getValue(firstBrandToken.id)
        assertThat(first.overInternationalLimit).isTrue()
        assertThat(first.importLimit).isEqualTo(moneyOf(2_500_00L, USD))
        assertThat(first.shareEmailOptInCheckbox).isEqualTo(optInCheckbox)
        assertThat(result.getValue(secondBrandToken.id).overInternationalLimit).isNull()
    }

    @Test
    fun `marks Insider eligibility, auth holds, duties and DTF disclaimers per brand`() {
        val dutiesAndTaxes = listOf(TaxDetail(name = "Duties"))
        val dtfDisclaimer = Disclaimer(message = "Duties are paid upfront")

        val result = produce(
            dedupedInsiderEligibleByBrand = mapOf(firstBrandToken to true),
            estimatedDutiesAndTaxesForBrand = mapOf(firstBrandToken to dutiesAndTaxes, secondBrandToken to null),
            dtfCheckoutDisclaimerByBrand = mapOf(secondBrandToken to dtfDisclaimer),
            authHoldBrandTokens = listOf(secondBrandToken.id),
        )

        val first = result.getValue(firstBrandToken.id)
        val second = result.getValue(secondBrandToken.id)
        assertThat(first.isEligibleForInsider).isTrue()
        assertThat(second.isEligibleForInsider).isFalse()
        assertThat(first.hasAuthHold).isFalse()
        assertThat(second.hasAuthHold).isTrue()
        assertThat(first.dutiesAndTaxes).isEqualTo(dutiesAndTaxes)
        assertThat(second.dutiesAndTaxes).isEmpty()
        assertThat(first.checkoutDisclaimers).isEmpty()
        assertThat(second.checkoutDisclaimers).containsExactly(dtfDisclaimer)
        assertThat(first.showInsiderShippingSavings).isFalse()
    }

    private fun produce(
        blockedStateAndBrandInputs: ProtoCheckoutBlockedStateAndBrandInputs = ProtoCheckoutBlockedStateAndBrandInputs(),
        dedupedInsiderEligibleByBrand: Map<Token<BRAND>, Boolean> = mapOf(),
        estimatedDutiesAndTaxesForBrand: Map<Token<BRAND>, List<TaxDetail>?> = mapOf(),
        dtfCheckoutDisclaimerByBrand: Map<Token<BRAND>, Disclaimer> = mapOf(),
        authHoldBrandTokens: List<String> = listOf(),
    ): Map<String, BrandCheckoutData> = producer.produce(
        rpcResult = CheckoutSummaryRpcResultFixtures.rpcResult(
            calculatedOrder = calculatedOrder,
            termsAndAuthHold = ProtoCheckoutTermsAndAuthHold(authHoldBrandTokens = authHoldBrandTokens),
            blockedStateAndBrandInputs = blockedStateAndBrandInputs,
        ),
        displayCurrency = USD,
        dedupedInsiderEligibleByBrand = dedupedInsiderEligibleByBrand,
        estimatedDutiesAndTaxesForBrand = estimatedDutiesAndTaxesForBrand,
        dtfCheckoutDisclaimerByBrand = dtfCheckoutDisclaimerByBrand,
    )

    private fun calculatedOrder(vararg brandTokens: Token<BRAND>): CalculatedOrder =
        CalculatedOrderTestFixtures.calculatedOrderWithSubtotals(
            retailerToken = Token.generate<RETAILER>(),
            displayCurrency = USD,
            brands = brandTokens.associateWith { CalculatedBrandOrderFixture(subtotal = moneyOf(100_00L, USD)) },
        )
}
