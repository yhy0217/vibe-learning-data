package com.faire.carts.nudges.purchasability

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.proto.GetRecentlyPurchasableCartItemResponse
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.createProductOptionPurchasabilityTracking
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.ProductOption
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class GetRecentlyPurchasableCartItemActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var retailerUser: RetailerUserTester

    private lateinit var brand: BrandEvent

    private lateinit var product: ProductEvent

    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)
        product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            unitMultiplier = 1L,
        )
        productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(50_00L, USD),
                    retailPrice = moneyOf(100_00L, USD),
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `returns most recently purchasable cart item`() {
        val (anotherProduct, anotherProductOption) = getAnotherProduct()

        retailerUser.addToCart(product, productOption, 2L)
        retailerUser.addToCart(anotherProduct, anotherProductOption, 3L)

        clock.advance(Duration.ofDays(1))
        val unpurchasableAt = clock.currentDateTime().minusHours(5)
        val itemPurchasableAt = clock.currentDateTime().minusHours(2)
        val otherItemPurchasableAt = clock.currentDateTime().minusHours(1)

        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOption.token,
            lastBecameUnpurchasableAt = unpurchasableAt,
            lastBecamePurchasableAt = itemPurchasableAt,
        )
        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = anotherProductOption.token,
            lastBecameUnpurchasableAt = unpurchasableAt,
            lastBecamePurchasableAt = otherItemPurchasableAt,
        )

        val response = retailerUser.getRecentlyPurchasableCartItem()

        with(response) {
            assertThat(cartToken).isEqualTo(retailerUser.cartToken.id)
            assertThat(productOptionToken).isEqualTo(anotherProductOption.token.id)
            assertThat(brandCartTotal?.amountCents).isEqualTo(190_00L) // 2 * 50 + 3 * 30
            assertThat(brandMinimum?.amountCents).isEqualTo(50_00L)
            assertThat(amountBelowMinimum?.amountCents).isEqualTo(0L)
            assertThat(brandCartSize).isEqualTo(2)
            assertThat(cartItemQuantity).isEqualTo(3L)
            assertThat(cartItemTotalAmount?.amountCents).isEqualTo(90_00L) // 3 * 30
        }
    }

    @Test
    @RunJobs
    fun `excludes items after retailer completes purchase`() {
        retailerUser.addToCart(product, productOption, 1L)

        clock.advance(Duration.ofDays(1))

        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOption.token,
            lastBecameUnpurchasableAt = clock.currentDateTime().minusHours(5),
            lastBecamePurchasableAt = clock.currentDateTime().minusHours(1),
        )

        val responseBeforePurchase = retailerUser.getRecentlyPurchasableCartItem()
        assertThat(responseBeforePurchase.cartToken).isNotNull()

        retailerUser.checkoutCart(listOf(brand.token))

        val responseAfterPurchase = retailerUser.getRecentlyPurchasableCartItem()
        assertEmptyNotificationData(responseAfterPurchase)
    }

    @Test
    @RunJobs
    fun `features the brand cart above its minimum over a later restocked one below it`() {
        val belowMinimumBrand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500_00L)
        val (belowMinimumProduct, belowMinimumOption) = getAnotherProduct(brandToken = belowMinimumBrand.token)

        retailerUser.addToCart(product, productOption, 2L)
        retailerUser.addToCart(belowMinimumProduct, belowMinimumOption, 1L)

        clock.advance(Duration.ofDays(1))
        val unpurchasableAt = clock.currentDateTime().minusHours(5)
        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = productOption.token,
            lastBecameUnpurchasableAt = unpurchasableAt,
            lastBecamePurchasableAt = clock.currentDateTime().minusHours(2),
        )
        serviceEventFixture.createProductOptionPurchasabilityTracking(
            productOptionToken = belowMinimumOption.token,
            lastBecameUnpurchasableAt = unpurchasableAt,
            lastBecamePurchasableAt = clock.currentDateTime().minusHours(1),
        )

        val response = retailerUser.getRecentlyPurchasableCartItem()

        with(response) {
            assertThat(brandToken).isEqualTo(brand.token.id)
            assertThat(productOptionToken).isEqualTo(productOption.token.id)
            assertThat(brandCartTotal?.amountCents).isEqualTo(100_00L)
            assertThat(brandMinimum?.amountCents).isEqualTo(50_00L)
            assertThat(amountBelowMinimum?.amountCents).isEqualTo(0L)
            assertThat(brandCartSize).isEqualTo(1)
            assertThat(candidateBrandCartCount).isEqualTo(2)
        }
    }

    private fun getAnotherProduct(brandToken: Token<BRAND> = brand.token): Pair<ProductEvent, ProductOptionEvent> {
        val anotherProduct = testSetupHelper.publishProduct(
            brandToken = brandToken,
            unitMultiplier = 1L,
        )
        val anotherProductOption = testSetupHelper.createProductOption(
            productToken = anotherProduct.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(30_00L, USD),
                    retailPrice = moneyOf(60_00L, USD),
                ),
            ),
        )
        return (anotherProduct to anotherProductOption)
    }

    private fun assertEmptyNotificationData(response: GetRecentlyPurchasableCartItemResponse) {
        assertThat(response.cartToken).isNull()
    }
}
