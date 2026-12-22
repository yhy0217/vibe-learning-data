package com.faire.carts.actions

import com.faire.address.Country.GBR
import com.faire.address.Country.USA
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.money.withOriginalAmount
import com.faire.core.time.TestClock
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.HOURS

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartV2ActionPromosTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var clock: TestClock

    @Test
    fun `CartItems are always up-to-date with live product promotions`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        retailerUser.addToCart(product, productOption)

        assertThat(retailerUser.getCart().getSingleCartItem().totalPriceWithPromos).isNull()

        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = 30_00L,
            endAt = clock.currentDateTime().plusHours(2),
        )

        with(retailerUser.getCart().getSingleCartItem().totalPriceWithPromos!!) {
            assertThat(discountBps).isEqualTo(30_00L)
            assertThat(discountedItemPrice).isEqualTo(moneyOf(7_00L, USD))
        }

        clock.advance(3, HOURS) // Promo expires

        assertThat(retailerUser.getCart().getSingleCartItem().totalPriceWithPromos).isNull()
    }

    @Test
    fun `cart item with tester applies discount to tester with total discount`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            testerPrices = listOf(
                ProductEvent.TesterPrice(
                    version = 0L,
                    countryGroup = null,
                    country = USA,
                    testerPrice = moneyOf(10_00, USD),
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(productToken = product.token)

        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = 30_00L,
            endAt = clock.currentDateTime().plusDays(7),
        )

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption, quantity = 6L, includesTester = true)

        with(retailerUser.getCart().getSingleCartItem()) {
            assertThat(testerPromoPrice!!.discountBps).isEqualTo(30_00L)
            assertThat(testerPromoPrice!!.discountedItemPrice).isEqualTo(moneyOf(7_00L, USD))
            assertThat(testerPrice).isEqualTo(moneyOf(10_00L, USD))

            assertThat(price).isEqualTo(moneyOf(10_00L, USD))
            assertThat(promoPrice!!.discountBps).isEqualTo(30_00L)
            assertThat(promoPrice!!.discountedItemPrice).isEqualTo(moneyOf(7_00L, USD))

            assertThat(totalPrice).isEqualTo(moneyOf(70_00, USD))
            assertThat(totalPriceWithPromos!!.discountBps).isEqualTo(30_00L)
            assertThat(totalPriceWithPromos!!.discountedItemPrice)
                .isEqualTo(moneyOf(49_00L, USD))
        }
    }

    @Test
    fun `cart item with different currency returns values in currency, ignoring tester`() {
        conversionRateRetriever.configureRate(USD, GBP, 0.7)

        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            testerPrices = listOf(
                ProductEvent.TesterPrice(
                    version = 0L,
                    countryGroup = null,
                    country = GBR,
                    testerPrice = moneyOf(10_00, USD),
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, USD),
                    retailPrice = moneyOf(20_00L, USD),
                ),
            ),
        )

        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = 30_00L,
            endAt = clock.currentDateTime().plusDays(7),
        )

        val retailerUser = retailerUserTesterFactory.create(country = GBR, currency = GBP)
        retailerUser.addToCart(product, productOption, quantity = 6L, includesTester = false)

        with(retailerUser.getCart().getSingleCartItem()) {
            assertThat(testerPromoPrice).isNull()
            assertThat(testerPrice).isNull()

            assertThat(price).isEqualTo(moneyOf(7_00, GBP).withOriginalAmount(moneyOf(10_00, USD)))
            assertThat(promoPrice!!.discountBps).isEqualTo(30_00L)
            assertThat(promoPrice!!.discountedItemPrice).isEqualTo(moneyOf(4_90, GBP))

            assertThat(totalPrice).isEqualTo(moneyOf(42_00, GBP))
            assertThat(totalPriceWithPromos!!.discountBps).isEqualTo(30_00L)
            assertThat(totalPriceWithPromos!!.discountedItemPrice).isEqualTo(moneyOf(29_40, GBP))
        }
    }

    @Test
    fun `calculating promo price for open-sizing cart item`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brand.token, perStyleMinOrderQuantity = 6L)
        val productOption1 = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(24_00L, USD),
                    retailPrice = moneyOf(48_00L, USD),
                ),
            ),
        )
        val productOption2 = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(12_00L, USD),
                    retailPrice = moneyOf(24_00L, USD),
                ),
            ),
        )

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.addToCart(product, productOption1, 8L)
        retailerUser.addToCart(product, productOption2, 12L)

        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = 30_00L,
            endAt = clock.currentDateTime().plusDays(7),
        )

        with(retailerUser.getCart().getSingleCartItem()) {
            assertThat(price).isEqualTo(moneyOf(16_80L, USD)) // total / quantity = (8 * 24 + 12 * 12) / (8 + 12)
            assertThat(totalPrice).isEqualTo(moneyOf(336_00L, USD)) // 8 * 24 + 12 * 12
            assertThat(promoPrice!!.discountBps).isEqualTo(30_00L)
            assertThat(promoPrice!!.discountedItemPrice).isEqualTo(moneyOf(11_76L, USD)) // 16.8 * 0.7
            assertThat(totalPriceWithPromos!!.discountBps).isEqualTo(30_00L)
            assertThat(totalPriceWithPromos!!.discountedItemPrice).isEqualTo(moneyOf(235_20L, USD)) // 336 * 0.7
        }
    }
}
