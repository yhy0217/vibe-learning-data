package com.faire.carts.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.proto.carts.FirstOrderIncentiveData
import com.faire.proto.carts.InternalCartSummaryResponse
import com.faire.proto.data.BrandDiscount
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val BRAND_TITLE = "1 brand ready to checkout"
private const val BRANDS_TITLE = "2 brands ready to checkout"
private const val MULTI_SELECT_TITLE = "2 selected"
private const val ADD_BRANDS_PROMO = "Add 1 more brand to get an additional \$50 off"
private const val EARNED_PROMO = "You\u2019ve earned \$150 off!"

@TagProductArea(ProductArea.CART)
internal class GetCartListSummaryResponseProducerTest {
    private val stringTranslator: StringTranslator = mockk(relaxed = true)
    private val moneyFormatter: MoneyFormatter = mockk(relaxed = true)
    private val producer = GetCartListSummaryResponseProducer(stringTranslator, moneyFormatter)

    @Test
    fun `title uses v2 brand wording`() {
        every { stringTranslator.get("cart_redesign.list_summary.title.v2", mapOf("count" to 1)) } returns BRAND_TITLE

        val result = produce(brandTokensReadyToCheckout = listOf("b1"))

        assertThat(result.title).isEqualTo(BRAND_TITLE)
    }

    @Test
    fun `title uses v2 brand wording for multiple brands`() {
        every { stringTranslator.get("cart_redesign.list_summary.title.v2", mapOf("count" to 2)) } returns BRANDS_TITLE

        val result = produce(brandTokensReadyToCheckout = listOf("b1", "b2"))

        assertThat(result.title).isEqualTo(BRANDS_TITLE)
    }

    @Test
    fun `multi-select title takes precedence over brand wording when brands are selected`() {
        every { stringTranslator.get("cart_redesign.list_summary.summaryResponseTitle", 2) } returns MULTI_SELECT_TITLE

        val result = produce(brandTokensReadyToCheckout = listOf("b1"), selectedBrandsCount = 2)

        assertThat(result.title).isEqualTo(MULTI_SELECT_TITLE)
    }

    @Test
    fun `falls back to brand wording when multi-select is on but no brands selected`() {
        every { stringTranslator.get("cart_redesign.list_summary.title.v2", mapOf("count" to 1)) } returns BRAND_TITLE

        val result = produce(brandTokensReadyToCheckout = listOf("b1"), selectedBrandsCount = 0)

        assertThat(result.title).isEqualTo(BRAND_TITLE)
    }

    @Test
    fun `promo text asks for the remaining brands of a tiered first order incentive`() {
        every { moneyFormatter.format(moneyOf(50_00, USD), showCents = NONZERO) } returns "\$50"
        every {
            stringTranslator.get(
                "cart_redesign.list_summary.promo_message.tiered.add_brands",
                mapOf("count" to 1, "amount" to "\$50"),
            )
        } returns ADD_BRANDS_PROMO

        val result = produce(tieredBrandTokens = listOf("b1", "b2"))

        assertThat(result.promoText).isEqualTo(ADD_BRANDS_PROMO)
    }

    @Test
    fun `promo text celebrates the earned tiered first order incentive`() {
        every { moneyFormatter.format(moneyOf(150_00, USD), showCents = NONZERO) } returns "\$150"
        every {
            stringTranslator.get(
                "cart_redesign.list_summary.promo_message.tiered.earned",
                mapOf("amount" to "\$150"),
            )
        } returns EARNED_PROMO

        val result = produce(tieredBrandTokens = listOf("b1", "b2", "b3"))

        assertThat(result.promoText).isEqualTo(EARNED_PROMO)
    }

    private fun produce(
        brandTokensReadyToCheckout: List<String> = listOf(),
        selectedBrandsCount: Int = 0,
        tieredBrandTokens: List<String>? = null,
    ) = producer.produces(
        cartSummary = if (tieredBrandTokens == null) {
            InternalCartSummaryResponse(brandTokensReadyToCheckout = brandTokensReadyToCheckout)
        } else {
            InternalCartSummaryResponse(
                brandTokensReadyToCheckout = tieredBrandTokens,
                numPromosApplied = 0,
                firstOrderIncentiveBps = 50_00,
                firstOrderIncentiveData = FirstOrderIncentiveData(
                    discountType = BrandDiscount.Type.TIERED_FOI_DISCOUNT,
                    baseCap = moneyOf(100_00, USD),
                    gatedCap = moneyOf(150_00, USD),
                    minEligibleBrandCount = 3,
                ),
            )
        },
        checkoutBlockedReasonByBrandCartToken = mapOf(),
        brandCarts = listOf(),
        selectedBrandsCount = selectedBrandsCount,
    )
}
