package com.faire.brand.header

import com.faire.brand.BrandMinimums
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.UserSessionCurrencyProvider
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class EffectiveBrandMinimumProducerTest {
    private val brandMinimums = mockk<BrandMinimums>()
    private val userSessionCurrencyProvider = mockk<UserSessionCurrencyProvider> {
        every { get() } returns USD
    }
    private val producer = EffectiveBrandMinimumProducer(brandMinimums, userSessionCurrencyProvider)

    @Test
    fun `produce delegates to BrandMinimums with converted brand and retailer`() {
        val brand = createBrand()
        val retailer = createRetailer()
        every {
            brandMinimums.getEffectiveBrandMinimum(
                retailer = match { it.token?.id == retailer.token },
                brand = match { it.token.id == brand.token },
                currencyUnit = USD,
            )
        } returns moneyOf(150_00L, USD)

        val result = producer.produce(brand = brand, retailer = retailer)

        assertThat(result).isEqualTo(moneyOf(150_00L, USD))
    }

    @Test
    fun `produce passes null retailer when retailer arg is null`() {
        val brand = createBrand()
        every {
            brandMinimums.getEffectiveBrandMinimum(
                retailer = null,
                brand = match { it.token.id == brand.token },
                currencyUnit = USD,
            )
        } returns moneyOf(200_00L, USD)

        val result = producer.produce(brand = brand, retailer = null)

        assertThat(result).isEqualTo(moneyOf(200_00L, USD))
    }

    private fun createBrand(): Brand = Brand(token = Token.generate<BRAND>().id)

    private fun createRetailer(): Retailer = Retailer(
        token = Token.generate<RETAILER>().id,
        country = "USA",
    )
}
