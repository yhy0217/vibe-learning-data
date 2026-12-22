package com.faire.brand

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test
import com.faire.proto.currency.CurrencyUnit as FaireCurrencyUnit

private val RETAILER_TOKEN = Token.generate<RETAILER>()
private val BRAND_TOKEN = Token.generate<BRAND>()
private val OTHER_BRAND_TOKEN = Token.generate<BRAND>()
private const val LAST_ORDER_AT = 1_700_000_000_000L

@TagProductArea(ProductArea.BRAND_CORE)
internal class LayoutBrandMinimumsMapperTest {

    @Test
    fun `maps the brand fields the minimum calculation reads`() {
        val brand = Brand(
            token = BRAND_TOKEN.id,
            firstOrderMinimumAmountCents = 200_00L,
            reorderMinimumAmountCents = 100_00L,
            minimums = listOf(Brand.Minimum()),
            shopCurrency = FaireCurrencyUnit.USD,
        )

        with(LayoutBrandMinimumsMapper.toBrandMinimumsBrand(brand)) {
            assertThat(token).isEqualTo(BRAND_TOKEN)
            assertThat(firstOrderMinimumAmountCents).isEqualTo(200_00L)
            assertThat(reorderMinimumAmountCents).isEqualTo(100_00L)
            assertThat(minimums).containsExactly(Brand.Minimum())
            assertThat(shopCurrency).isEqualTo(CurrencyUnit.USD)
        }
    }

    @Test
    fun `maps the retailer fields the minimum calculation reads`() {
        with(LayoutBrandMinimumsMapper.toBrandMinimumsRetailer(retailer(), overriddenBrandTokens = listOf())) {
            assertThat(token).isEqualTo(RETAILER_TOKEN)
            assertThat(country).isEqualTo(Country.USA)
            assertThat(state?.name).isEqualTo("CA")
            assertThat(lastOrderAt).isEqualTo(LAST_ORDER_AT)
            assertThat(prioritizeReorderMin).isFalse()
        }
    }

    // The zero-minimum short circuit in RealBrandMinimums keys off brandToken alone, so an override must arrive as
    // a populated entry for the overridden brand and nothing else.
    @Test
    fun `turns overridden brand tokens into override entries keyed by brand token`() {
        val result = LayoutBrandMinimumsMapper.toBrandMinimumsRetailer(
            retailer = retailer(),
            overriddenBrandTokens = listOf(BRAND_TOKEN),
        )

        assertThat(result.orderMinimumOverrides.map { it.brandToken }).containsExactly(BRAND_TOKEN.id)
    }

    @Test
    fun `leaves the overrides empty when the retailer holds none`() {
        val result = LayoutBrandMinimumsMapper.toBrandMinimumsRetailer(
            retailer = retailer(),
            overriddenBrandTokens = listOf(),
        )

        assertThat(result.orderMinimumOverrides).isEmpty()
    }

    @Test
    fun `carries every overridden brand when more than one is passed`() {
        val result = LayoutBrandMinimumsMapper.toBrandMinimumsRetailer(
            retailer = retailer(),
            overriddenBrandTokens = listOf(BRAND_TOKEN, OTHER_BRAND_TOKEN),
        )

        assertThat(result.orderMinimumOverrides.map { it.brandToken })
            .containsExactlyInAnyOrder(BRAND_TOKEN.id, OTHER_BRAND_TOKEN.id)
    }

    private fun retailer(): Retailer = Retailer(
        token = RETAILER_TOKEN.id,
        country = "USA",
        lastOrderAt = LAST_ORDER_AT,
        address = Address(country = "USA", state = "CA", postalCode = "94103"),
    )
}
