package com.faire.product_promo_messages

import com.faire.brand.promos.CartItemData
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.persistence.CartItemPromoDetail
import com.faire.product_promo_messages.metrics.CartItemPromoDataSkippedMetric
import com.faire.proto.data.FaireMoney
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.EUR
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Named
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.BRAND_PROMOS)
internal class CartItemPromoDataResolverTest {
    @Test
    fun `toCartItemData reconstructs the single item price and quantity`() {
        val cartItemToken = Token.generate<CART_ITEM>()
        val productToken = Token.generate<PRODUCT>()

        assertThat(
            CartItemPromoDataResolver.toCartItemData(
                createDetail(cartItemToken = cartItemToken, productToken = productToken),
            ),
        ).isEqualTo(
            CartItemData(
                token = cartItemToken,
                productToken = productToken,
                itemPrice = moneyOf(1_250L, USD),
                testerPrice = null,
                quantity = 2L,
            ),
        )
        MetricAssert.assertThatMetric(CartItemPromoDataSkippedMetric).recordedNoMetrics()
    }

    @Test
    fun `toCartItemData includes the tester price only when the item includes a tester`() {
        assertThat(testerPriceFor(includesTester = true)).isEqualTo(moneyOf(300L, USD))
        assertThat(testerPriceFor(includesTester = false)).isNull()
        assertThat(testerPriceFor(includesTester = null)).isNull()
        MetricAssert.assertThatMetric(CartItemPromoDataSkippedMetric).recordedNoMetrics()
    }

    @Test
    fun `toCartItemData reads the tester price in its own currency`() {
        val cartItemData = CartItemPromoDataResolver.toCartItemData(
            createDetail(currency = EUR, testerPriceCurrency = USD, includesTester = true),
        )!!

        with(cartItemData) {
            assertThat(itemPrice).isEqualTo(moneyOf(1_250L, EUR))
            assertThat(testerPrice).isEqualTo(moneyOf(300L, USD))
        }
        MetricAssert.assertThatMetric(CartItemPromoDataSkippedMetric).recordedNoMetrics()
    }

    @Test
    fun `toCartItemData ignores missing tester price fields when no tester is included`() {
        val cartItemData = CartItemPromoDataResolver.toCartItemData(
            createDetail(testerPriceCents = null, testerPriceCurrency = null, includesTester = false),
        )!!

        assertThat(cartItemData.testerPrice).isNull()
        MetricAssert.assertThatMetric(CartItemPromoDataSkippedMetric).recordedNoMetrics()
    }

    @ParameterizedTest
    @MethodSource("incompleteCartItemCases")
    fun `toCartItemData returns null and increments metric when projected columns are null`(
        incompleteDetail: CartItemPromoDetail,
    ) {
        val result = CartItemPromoDataResolver.toCartItemData(incompleteDetail)

        assertThat(result).isNull()
        MetricAssert.assertThatMetric(CartItemPromoDataSkippedMetric).hasCountOf(1)
    }

    companion object {
        @JvmStatic
        fun incompleteCartItemCases(): Stream<Named<CartItemPromoDetail>> = Stream.of(
            Named.of("null quantity", createDetail(quantity = null)),
            Named.of("null priceCents", createDetail(priceCents = null)),
            Named.of("null currency", createDetail(currency = null)),
            Named.of(
                "null testerPriceCents when includesTester is true",
                createDetail(testerPriceCents = null, includesTester = true),
            ),
            Named.of(
                "null testerPriceCurrency when includesTester is true",
                createDetail(testerPriceCurrency = null, includesTester = true),
            ),
            Named.of(
                "all projected fields null",
                createDetail(
                    quantity = null,
                    priceCents = null,
                    currency = null,
                    testerPriceCents = null,
                    testerPriceCurrency = null,
                    includesTester = true,
                ),
            ),
        )
    }
}

private fun createDetail(
    cartItemToken: Token<CART_ITEM> = Token.generate<CART_ITEM>(),
    productToken: Token<PRODUCT> = Token.generate<PRODUCT>(),
    quantity: Long? = 2L,
    priceCents: Long? = 1_250L,
    currency: CurrencyUnit? = USD,
    testerPriceCents: Long? = 300L,
    testerPriceCurrency: CurrencyUnit? = USD,
    includesTester: Boolean? = false,
): CartItemPromoDetail = CartItemPromoDetail(
    cartItemToken = cartItemToken,
    productToken = productToken,
    productOptionToken = Token.generate<PRODUCT_OPTION>(),
    quantity = quantity,
    priceCents = priceCents,
    currency = currency,
    testerPriceCents = testerPriceCents,
    testerPriceCurrency = testerPriceCurrency,
    includesTester = includesTester,
)

private fun testerPriceFor(includesTester: Boolean?): FaireMoney? =
    CartItemPromoDataResolver.toCartItemData(createDetail(includesTester = includesTester))!!.testerPrice
