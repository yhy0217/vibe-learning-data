package com.faire.carts.nudges

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.v2.CartDataFetcher
import com.faire.carts.v2.CartRetailerLoader
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class CartsNudgeHelperTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var cartsNudgeHelper: CartsNudgeHelper

    @Inject
    private lateinit var cartRetailerLoader: CartRetailerLoader

    @Inject
    private lateinit var cartDataFetcher: CartDataFetcher

    @Inject
    private lateinit var getCartRequestValidator: ValidatedGetCartRequest.Validator

    private lateinit var retailerUserTester: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUserTester = retailerUserTesterFactory.create()
    }

    @Test
    fun `returns per brand stats with a promotion on one brand and sizes the chosen brand only`() {
        val brand = testSetupHelper.createBrand(
            firstOrderMinimumAmountCents = 99_00,
            reorderMinimumAmountCents = 66_00,
        )
        val (product, productOption) = publishProductWithOption(brand.token, wholesaleCents = 50_00L)
        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = 10_00L, // 10% discount
        )
        val otherBrand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 200_00L)
        val (otherProduct1, otherProduct1Option) = publishProductWithOption(otherBrand.token, wholesaleCents = 20_00L)
        val (otherProduct2, otherProduct2Option) = publishProductWithOption(otherBrand.token, wholesaleCents = 20_00L)

        retailerUserTester.addToCart(product, productOption, 10L)
        retailerUserTester.addToCart(otherProduct1, otherProduct1Option, 1L)
        retailerUserTester.addToCart(otherProduct2, otherProduct2Option, 1L)

        val brandTokens = setOf(brand.token, otherBrand.token)
        val (brandStatsByBrandToken, brandCartSizes) = retailerUserTester.inSession {
            val retailer = cartRetailerLoader.loadCartRetailer(retailerToken = retailerUserTester.retailerToken)
            val cartData = cartDataFetcher.getCartData(
                retailer = retailer,
                validatedGetCartRequest = getCartRequestValidator.validateBrandCartsRequest(
                    cartToken = retailerUserTester.cartToken,
                    brandTokens = brandTokens,
                    retailerToken = retailer.token,
                ),
            )
            cartsNudgeHelper.getBrandStatsByBrandToken(
                retailer = retailer,
                brandTokens = brandTokens,
                cartData = cartData,
            ) to brandTokens.associateWith { cartsNudgeHelper.getBrandCartSize(brandToken = it, cartData = cartData) }
        }

        with(brandStatsByBrandToken.getValue(brand.token).brandStats) {
            assertThat(itemTotal).isEqualToUSD(450_00L)
            assertThat(originalItemTotal).isEqualToUSD(500_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(-351_00L)
            assertThat(brandState).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        }
        with(brandStatsByBrandToken.getValue(otherBrand.token).brandStats) {
            assertThat(itemTotal).isEqualToUSD(40_00L)
            assertThat(originalItemTotal).isEqualToUSD(40_00L)
            assertThat(amountBelowMinimum).isEqualToUSD(160_00L)
            assertThat(brandState).isEqualTo(BrandCartV2.State.BELOW_MINIMUM)
        }
        assertThat(brandCartSizes).isEqualTo(mapOf(brand.token to 1, otherBrand.token to 2))
    }

    private fun publishProductWithOption(
        brandToken: Token<BRAND>,
        wholesaleCents: Long,
    ): Pair<ProductEvent, ProductOptionEvent> {
        val product = testSetupHelper.publishProduct(brandToken = brandToken)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(wholesaleCents, USD),
                    retailPrice = moneyOf(wholesaleCents * 2, USD),
                ),
            ),
        )
        return product to productOption
    }
}
