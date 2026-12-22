package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.FakeSessionData
import com.faire.core.session.SessionData
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.data.UserRole
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private val BRAND_TOKEN = Token.generate<BRAND>()
private val OPTION_TOKEN = Token.generate<PRODUCT_OPTION>()
private val PRICES = listOf(
    ProductOption.Price(wholesalePrice = moneyOf(20_00, USD)),
    ProductOption.Price(wholesalePrice = moneyOf(15_00, EUR)),
)
private val UNREDACTED_RESPONSE = ProductPageResponse(
    product = PdpProduct(
        options = mapOf(
            OPTION_TOKEN.id to ProductOption(
                token = OPTION_TOKEN.id,
                brandToken = BRAND_TOKEN.id,
                prices = PRICES,
            ),
        ),
    ),
)

private object FakeEmployeeSessionData : FakeSessionData(
    userToken = Token.generate<USER>(),
    type = SessionData.SessionType.USER,
    userRoles = setOf(UserRole.ADMIN),
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RedactedProductPageResponseProducerTest {
    private val producer = RedactedProductPageResponseProducer()

    @Test
    fun `redacts option prices for a retailer session`() {
        val response = producer.produce(
            response = UNREDACTED_RESPONSE,
            sessionData = FakeRetailerSessionData(retailerToken = Token.generate<RETAILER>()),
        )

        assertThat(response.product!!.options.getValue(OPTION_TOKEN.id).prices).isEmpty()
    }

    @Test
    fun `redacts option prices when there is no session`() {
        val response = producer.produce(response = UNREDACTED_RESPONSE, sessionData = null)

        assertThat(response.product!!.options.getValue(OPTION_TOKEN.id).prices).isEmpty()
    }

    @Test
    fun `keeps option prices for a user of the product's brand`() {
        val response = producer.produce(
            response = UNREDACTED_RESPONSE,
            sessionData = FakeBrandSessionData(brandToken = BRAND_TOKEN),
        )

        assertThat(response.product!!.options.getValue(OPTION_TOKEN.id).prices).isEqualTo(PRICES)
    }

    @Test
    fun `keeps option prices for an employee`() {
        val response = producer.produce(
            response = UNREDACTED_RESPONSE,
            sessionData = FakeEmployeeSessionData,
        )

        assertThat(response.product!!.options.getValue(OPTION_TOKEN.id).prices).isEqualTo(PRICES)
    }
}
