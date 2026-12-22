package com.faire.carts.actions

import com.faire.address.GeoConstraints
import com.faire.api.isUnauthorized
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.singleAddedItemToken
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToCAD
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetBrandsInCartWithTotalsActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand(profileImage = testSetupHelper.createImage())
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
    }

    @Test
    fun `retailers can call endpoint with empty cart`() {
        assertThat(retailerUser.getBrandsInCartWithTotals(cartToken = retailerUser.cartToken).brandInfo).isEmpty()
    }

    @Test
    fun `retailers can only fetch just brand info about their cart`() {
        val retailerUser2 = retailerUserTesterFactory.create()
        assertThatThrownBy {
            retailerUser.getBrandsInCartWithTotals(
                cartToken = retailerUser2.cartToken,
            )
        }.isUnauthorized()
    }

    @Test
    fun `retailers can only fetch brands in their cart`() {
        retailerUser.addToCart(product, productOption)

        val brandNotInCart = testSetupHelper.createBrand()
        with(retailerUser.getBrandsInCartWithTotals(cartToken = retailerUser.cartToken)) {
            assertThat(brandInfo.map { it.token }).doesNotContain(brandNotInCart.token.id)
            assertThat(brandInfo.single().token).isEqualTo(brand.token.id)
            assertThat(brandInfo.single().profileImage!!.token).isEqualTo(brand.profileImage!!.token)
            assertThat(brandInfo.single().brandCartTotal).isEqualToUSD(10_00L)
            assertThat(brandInfo.single().originalBrandCartTotal).isNull()
        }
    }

    @Test
    fun `retailers can only fetch brands in their cart in their currency`() {
        testSetupHelper.updateRetailer(retailerUser.retailerToken) { event ->
            event.copy(version = event.version + 1, currency = "CAD")
        }
        retailerUser.addToCart(product, productOption)

        with(retailerUser.getBrandsInCartWithTotals(cartToken = retailerUser.cartToken).brandInfo.single()) {
            assertThat(profileImage!!.token).isEqualTo(brand.profileImage!!.token)
            assertThat(brandCartTotal).isEqualToCAD(13_00L)
            assertThat(originalBrandCartTotal).isNull()
        }
    }

    @Test
    fun `retailers can fetch multiple brands with multiple products`() {
        repeat(6) { x ->
            val brand = testSetupHelper.createBrand(profileImage = testSetupHelper.createImage(), name = x.toString())
            val product = testSetupHelper.publishProduct(brandToken = brand.token)
            val productOption = testSetupHelper.createProductOption(
                productToken = product.token,
                prices = listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(x * 15_00L + 1_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(x * 20_00L + 2_00L, CurrencyUnit.USD),
                    ),
                ),
            )
            val product2 = testSetupHelper.publishProduct(brandToken = brand.token)
            val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)
            retailerUser.addToCart(product, productOption)
            retailerUser.addToCart(product2, productOption2)
            clock.advance(10, timeUnit = TimeUnit.MINUTES)
        }

        with(retailerUser.getBrandsInCartWithTotals(cartToken = retailerUser.cartToken).brandInfo) {
            // sort is stable since we sort by last edited
            for ((idx, brandInfo) in this.reversed().withIndex()) {
                assertThat(brandInfo.name).isEqualTo(idx.toString())
                assertThat(brandInfo.brandCartTotal).isEqualToUSD(idx * 15_00L + 1_00L + 10_00L)
                assertThat(brandInfo.originalBrandCartTotal).isNull()
            }
        }
    }

    @Test
    fun `only product level promotions show up in brandCartTotal`() {
        testSetupHelper.createProductBrandPromo(
            productToken = product.token,
            brandToken = brand.token,
            discountBps = 10_00L,
        )
        retailerUser.addToCart(product, productOption)

        with(retailerUser.getBrandsInCartWithTotals(cartToken = retailerUser.cartToken).brandInfo.single()) {
            assertThat(profileImage!!.token).isEqualTo(brand.profileImage!!.token)
            assertThat(brandCartTotal).isEqualToUSD(9_00L)
            assertThat(originalBrandCartTotal).isNull()
        }

        testSetupHelper.createBrandPromoCollection(
            brandToken = brand.token,
            type = BrandPromoCollection.Type.TIERED,
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    productToken = product.token,
                    minimumAmount = FaireMoney(1_00L, "USD"),
                    discountBps = 50_00L,
                ),
            ),
        )

        with(retailerUser.getBrandsInCartWithTotals(cartToken = retailerUser.cartToken).brandInfo.single()) {
            assertThat(profileImage!!.token).isEqualTo(brand.profileImage!!.token)
            assertThat(brandCartTotal).isEqualToUSD(9_00L)
            assertThat(originalBrandCartTotal).isNull()
        }
    }

    @Test
    fun `item-level saved-for-later only brands are excluded from brands in cart with totals`() {
        val brand2 = testSetupHelper.createBrand(profileImage = testSetupHelper.createImage())
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        retailerUser.addToCart(product, productOption)
        val savedItemToken = retailerUser.addToCart(product2, productOption2).singleAddedItemToken()
        retailerUser.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = savedItemToken.id,
                        quantity = 1L,
                        savedForLater = true,
                    ),
                ),
            ),
        )

        with(retailerUser.getBrandsInCartWithTotals(cartToken = retailerUser.cartToken)) {
            assertThat(brandInfo.map { it.token }).containsExactly(brand.token.id)
            assertThat(brandInfo.single().brandCartTotal).isEqualToUSD(10_00L)
        }
    }
}
