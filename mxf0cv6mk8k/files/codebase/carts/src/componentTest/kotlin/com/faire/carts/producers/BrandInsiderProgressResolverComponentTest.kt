package com.faire.carts.producers

import com.faire.carts.BrandCartV2Fixture
import com.faire.carts.BrandStatsFixture
import com.faire.carts.CartItemFixture
import com.faire.carts.v2.BrandCartShipments
import com.faire.carts.v2.BrandCartShipmentsCalculator
import com.faire.carts.v2.BrandStats
import com.faire.carts.v2.CartItemPriceInfo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClockModule
import com.faire.proto.carts.BrandCartPromo
import com.faire.proto.carts.BrandCartV2
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private val BRAND_MINIMUM = moneyOf(100_00L, USD)

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class BrandInsiderProgressResolverComponentTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestClockModule())
        }
    }

    @Inject
    private lateinit var brandCartShipmentsCalculator: BrandCartShipmentsCalculator

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `brand with every shipment below minimum gets the static threshold`() {
        val progress = resolve(brandStats = brandStats(brandToken, shipmentWithSubtotal(50_00L)))

        assertThat(progress.brandsWithStaticThreshold).containsExactly(brandToken)
    }

    @Test
    fun `brand with a shipment above minimum does not get the static threshold`() {
        val progress = resolve(brandStats = brandStats(brandToken, shipmentWithSubtotal(150_00L)))

        assertThat(progress.brandsWithStaticThreshold).isEmpty()
    }

    @Test
    fun `brand without shipments does not get the static threshold`() {
        val progress = resolve(brandStats = brandStats(brandToken, shipments = null))

        assertThat(progress.brandsWithStaticThreshold).isEmpty()
    }

    @Test
    fun `brand without brand stats does not get the static threshold`() {
        val progress = resolve(brandStats = null)

        assertThat(progress.brandsWithStaticThreshold).isEmpty()
    }

    @Test
    fun `total adds converted promo values to the cart total`() {
        val brandCartV2 = BrandCartV2Fixture.create(brandToken = brandToken, total = moneyOf(200_00L, USD))
            .copy(brandPromos = listOf(BrandCartPromo(promotionValue = moneyOf(10_00L, USD))))

        val progress = BrandInsiderProgressResolver.resolve(
            brandCartsV2 = listOf(brandCartV2),
            brandStatsByBrandToken = mapOf(),
            currencyUnit = USD,
            convertPromoValue = { moneyOf(it.amountCents!! * 2, USD) },
        )

        assertThat(progress.totalsByBrand).containsExactlyEntriesOf(mapOf(brandToken to moneyOf(220_00L, USD)))
    }

    @Test
    fun `static brand keeps its full cart total next to a brand with a shipment above minimum`() {
        val aboveMinimumBrandToken = Token.generate<BRAND>()

        val progress = BrandInsiderProgressResolver.resolve(
            brandCartsV2 = listOf(
                brandCart(brandToken, totalCents = 250_00L),
                brandCart(aboveMinimumBrandToken, totalCents = 225_00L),
            ),
            brandStatsByBrandToken = mapOf(
                brandToken to brandStats(brandToken, shipmentWithSubtotal(50_00L)),
                aboveMinimumBrandToken to brandStats(aboveMinimumBrandToken, shipmentWithSubtotal(150_00L)),
            ),
            currencyUnit = USD,
            convertPromoValue = { it },
        )

        with(progress) {
            assertThat(brandsWithStaticThreshold).containsExactly(brandToken)
            assertThat(totalsByBrand).containsExactlyInAnyOrderEntriesOf(
                mapOf(
                    brandToken to moneyOf(250_00L, USD),
                    aboveMinimumBrandToken to moneyOf(225_00L, USD),
                ),
            )
        }
    }

    private fun resolve(brandStats: BrandStats?): BrandInsiderProgress {
        return BrandInsiderProgressResolver.resolve(
            brandCartsV2 = listOf(brandCart(brandToken, totalCents = 250_00L)),
            brandStatsByBrandToken = brandStats?.let { mapOf(brandToken to it) } ?: mapOf(),
            currencyUnit = USD,
            convertPromoValue = { it },
        )
    }

    private fun brandCart(brandToken: Token<BRAND>, totalCents: Long): BrandCartV2 {
        return BrandCartV2Fixture.create(brandToken = brandToken, total = moneyOf(totalCents, USD))
    }

    private fun brandStats(brandToken: Token<BRAND>, shipments: BrandCartShipments?): BrandStats {
        return BrandStatsFixture.create(brandToken = brandToken, shipments = shipments)
    }

    private fun shipmentWithSubtotal(subtotalCents: Long): BrandCartShipments {
        val cartItem = CartItemFixture.create()
        return brandCartShipmentsCalculator.calculate(
            cartItems = listOf(cartItem),
            itemPrices = mapOf(
                cartItem.token!!.toToken<CART_ITEM>() to CartItemPriceInfo(
                    originalTotalItemPrice = moneyOf(subtotalCents, USD),
                    discountedTotalItemPrice = moneyOf(subtotalCents, USD),
                ),
            ),
            minimumAmount = BRAND_MINIMUM,
            currency = USD,
        )
    }
}
