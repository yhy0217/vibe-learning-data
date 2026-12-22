package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductPageResponse.PdpProduct
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val PRICES = listOf(
    ProductOption.Price(wholesalePrice = FaireMoney(amountCents = 2_000L, currency = "USD")),
    ProductOption.Price(wholesalePrice = FaireMoney(amountCents = 1_500L, currency = "EUR")),
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductOptionPricesRedactorTest {
    @Test
    fun `a retailer gets no per-country price list`() {
        val response = redact(FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>()))

        assertThat(optionPrices(response)).isEmpty()
    }

    @Test
    fun `a logged-out session gets no option prices`() {
        val response = redact(FakeLoggedOutSessionData)

        assertThat(optionPrices(response)).isEmpty()
    }

    @Test
    fun `a request without a session gets no option prices`() {
        val response = redact(sessionData = null)

        assertThat(optionPrices(response)).isEmpty()
    }

    @Test
    fun `a user of the product's brand keeps option prices`() {
        val response = redact(FakeBrandSessionData(brandToken = BRAND_TOKEN))

        assertThat(optionPrices(response)).isEqualTo(PRICES)
    }

    @Test
    fun `a user of another brand gets no option prices`() {
        val response = redact(FakeBrandSessionData(brandToken = Token.generate<BRAND>()))

        assertThat(optionPrices(response)).isEmpty()
    }

    @Test
    fun `an employee keeps option prices`() {
        val response = redact(FakeEmployeeSessionData)

        assertThat(optionPrices(response)).isEqualTo(PRICES)
    }

    @Test
    fun `an option without a brand token keeps prices only for employees`() {
        val optionWithoutBrand = responseWithOption(brandToken = null)

        assertThat(optionPrices(ProductOptionPricesRedactor.redact(optionWithoutBrand, FakeEmployeeSessionData)))
            .isEqualTo(PRICES)
        assertThat(optionPrices(ProductOptionPricesRedactor.redact(optionWithoutBrand, FakeBrandSessionData(BRAND_TOKEN))))
            .isEmpty()
    }

    @Test
    fun `a response without a product is returned unchanged`() {
        val response = ProductPageResponse(requestId = "empty")

        assertThat(ProductOptionPricesRedactor.redact(response, FakeLoggedOutSessionData)).isEqualTo(response)
    }

    private fun redact(sessionData: SessionData?): ProductPageResponse {
        return ProductOptionPricesRedactor.redact(responseWithOption(brandToken = BRAND_TOKEN), sessionData)
    }

    private fun responseWithOption(brandToken: Token<BRAND>?): ProductPageResponse {
        val option = ProductOption(token = OPTION_TOKEN.id, brandToken = brandToken?.id, prices = PRICES)
        return ProductPageResponse(product = PdpProduct(options = mapOf(OPTION_TOKEN.id to option)))
    }

    private fun optionPrices(response: ProductPageResponse): List<ProductOption.Price> {
        return response.product!!.options.getValue(OPTION_TOKEN.id).prices
    }
}
