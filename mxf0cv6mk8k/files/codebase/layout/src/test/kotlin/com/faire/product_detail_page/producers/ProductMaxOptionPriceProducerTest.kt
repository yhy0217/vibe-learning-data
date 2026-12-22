package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.CoreUserSessionCurrencyProvider
import com.faire.core.session.SessionData
import com.faire.money.MoneyChanger
import com.faire.product.ProductPriceProvider
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val CHEAP_OPTION = ProductOption(token = Token.generate<PRODUCT_OPTION>().id)
private val EXPENSIVE_OPTION = ProductOption(token = Token.generate<PRODUCT_OPTION>().id)
private val PRODUCT_OPTIONS = listOf(CHEAP_OPTION, EXPENSIVE_OPTION)
    .associateBy { it.token!!.toToken<PRODUCT_OPTION>() }

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductMaxOptionPriceProducerTest {
    private val moneyChanger = mockk<MoneyChanger>()
    private val productPriceProvider = mockk<ProductPriceProvider>()
    private val userSessionCurrencyProvider = mockk<CoreUserSessionCurrencyProvider>()
    private val sessionData = mockk<SessionData>()

    private val producer = ProductMaxOptionPriceProducer(
        moneyChanger = moneyChanger,
        productPriceProvider = productPriceProvider,
        userSessionCurrencyProvider = userSessionCurrencyProvider,
    )

    @BeforeEach
    fun setUp() {
        every { sessionData.isLoggedIn } returns true
        every { userSessionCurrencyProvider.get() } returns USD
        every { moneyChanger.convert(any<FaireMoney>(), USD) } answers { firstArg() }
    }

    @Test
    fun `serves the wholesale and retail price of the option with the highest wholesale price`() {
        stubMaxOptionPrice(
            ProductOption.Price(
                wholesalePrice = moneyOf(35_00L, USD),
                retailPrice = moneyOf(60_00L, USD),
            ),
        )

        val result = producer.produces(PRODUCT_OPTIONS, sessionData)

        with(result) {
            assertThat(wholesalePrice).isEqualTo(moneyOf(35_00L, USD))
            assertThat(retailPrice).isEqualTo(moneyOf(60_00L, USD))
        }
    }

    @Test
    fun `converts both prices to the session currency`() {
        every { userSessionCurrencyProvider.get() } returns CAD
        every { moneyChanger.convert(moneyOf(35_00L, USD), CAD) } returns moneyOf(48_00L, CAD)
        every { moneyChanger.convert(moneyOf(60_00L, USD), CAD) } returns moneyOf(82_00L, CAD)
        stubMaxOptionPrice(
            ProductOption.Price(
                wholesalePrice = moneyOf(35_00L, USD),
                retailPrice = moneyOf(60_00L, USD),
            ),
            displayCurrency = CAD,
        )

        val result = producer.produces(PRODUCT_OPTIONS, sessionData)

        with(result) {
            assertThat(wholesalePrice).isEqualTo(moneyOf(48_00L, CAD))
            assertThat(retailPrice).isEqualTo(moneyOf(82_00L, CAD))
        }
    }

    @Test
    fun `keeps a missing retail price null`() {
        stubMaxOptionPrice(ProductOption.Price(wholesalePrice = moneyOf(35_00L, USD), retailPrice = null))

        val result = producer.produces(PRODUCT_OPTIONS, sessionData)

        with(result) {
            assertThat(wholesalePrice).isEqualTo(moneyOf(35_00L, USD))
            assertThat(retailPrice).isNull()
        }
    }

    @Test
    fun `serves no prices when no published option has a wholesale price`() {
        stubMaxOptionPrice(null)

        val result = producer.produces(PRODUCT_OPTIONS, sessionData)

        assertThat(result).isEqualTo(ProductMaxOptionPriceProducer.MaxOptionPrice(null, null))
    }

    @Test
    fun `serves no prices to a logged-out session`() {
        every { sessionData.isLoggedIn } returns false
        stubMaxOptionPrice(
            ProductOption.Price(
                wholesalePrice = moneyOf(35_00L, USD),
                retailPrice = moneyOf(60_00L, USD),
            ),
        )

        val result = producer.produces(PRODUCT_OPTIONS, sessionData)

        assertThat(result).isEqualTo(ProductMaxOptionPriceProducer.MaxOptionPrice(null, null))
    }

    private fun stubMaxOptionPrice(price: ProductOption.Price?, displayCurrency: CurrencyUnit = USD) {
        every {
            productPriceProvider.getMaxOptionPriceForProductPage(
                options = PRODUCT_OPTIONS.values,
                displayCurrency = displayCurrency,
            )
        } returns price
    }
}
