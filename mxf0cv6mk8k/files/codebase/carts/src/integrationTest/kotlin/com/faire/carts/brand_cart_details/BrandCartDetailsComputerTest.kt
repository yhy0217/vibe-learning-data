package com.faire.carts.brand_cart_details

import com.faire.address.Country
import com.faire.address.GeoConstraints.CAN_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.carts.BrandCartDetailsComputer
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.CreateBrandInvoiceCartAction
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleBrandCartToken
import com.faire.carts.persistence.BrandCartDetailsQueries
import com.faire.carts.persistence.DbBrandCartDetails
import com.faire.carts.persistence.DbBrandCartDetailsTable
import com.faire.carts.proto.CreateBrandInvoiceCartRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.ObjectAssert
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class BrandCartDetailsComputerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var createBrandInvoiceCartAction: CreateBrandInvoiceCartAction

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var brandCartDetailsComputer: BrandCartDetailsComputer

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.publishProduct(brandToken = brand.token)
        productOption = testSetupHelper.createProductOption(productToken = product.token)
    }

    @Test
    fun `updateBrandCartDetails creates new details when none exist`() {
        retailerUser.addToCart(product, productOption, 9L).getSingleBrandCartToken()
        val brandCartToken = retailerUser.addToCart(product, productOption, 9L).getSingleBrandCartToken()

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brand.token))

        assertBrandCartDetails(brandCartToken).hasExpectedState(
            expectedToken = brandCartToken,
            expectedCartToken = retailerUser.cartToken,
            expectedBrandToken = brand.token,
            expectedContainsSale = false,
        )
    }

    @Test
    fun `updateBrandCartDetails updates existing details`() {
        val brandCartToken = retailerUser.addToCart(product, productOption, 30L).getSingleBrandCartToken()

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brand.token))

        val firstComputedAt = transactor.callPrimaryReadOnly { session ->
            BrandCartDetailsQueries.listByTokens(session, setOf(brandCartToken)).single().lastComputedAt
        }

        clock.advance(Duration.ofHours(1))

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brand.token))

        transactor.callPrimaryReadOnly { session ->
            val details = session.createYawnCriteria(DbBrandCartDetailsTable) { table ->
                addEq(table.brandCartToken, brandCartToken)
            }.uniqueResult()

            assertThat(details!!.lastComputedAt.isAfter(firstComputedAt)).isTrue()
        }
    }

    @Test
    fun `updateBrandCartDetails handles mixed creates and updates`() {
        // Create a second brand for this test
        val brand2 = testSetupHelper.createBrand()
        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(productToken = product2.token)

        val brandCarts = retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption.token.id,
                    quantity = 30L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = productOption2.token.id,
                    quantity = 30L,
                ),
            ),
        )

        val brandCartToken1 = brandCarts.brandCarts.single { it.brandToken == brand.token.id }.token!!.toToken<BRAND_CART>()
        val brandCartToken2 = brandCarts.brandCarts.single { it.brandToken == brand2.token.id }.token!!.toToken<BRAND_CART>()

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brand.token))

        transactor.callPrimaryReadOnly { session ->
            val details1 = BrandCartDetailsQueries.listByTokens(session, setOf(brandCartToken1, brandCartToken2))
            assertThat(details1).hasSize(1)
            assertThat(details1.first().brandCartToken).isEqualTo(brandCartToken1)
        }

        clock.advance(Duration.ofHours(1))

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brand.token, brand2.token))

        transactor.callPrimaryReadOnly { session ->
            assertThat(BrandCartDetailsQueries.singleByToken(session, brandCartToken1)).isNotNull()
            assertThat(BrandCartDetailsQueries.singleByToken(session, brandCartToken2)).isNotNull()
        }
    }

    @Test
    fun `containsSale is true when retailer qualifies for product level promo`() {
        val brandWithPromo = testSetupHelper.createBrand()
        val productWithPromo = testSetupHelper.publishProduct(brandToken = brandWithPromo.token)
        val productOptionWithPromo = testSetupHelper.createProductOption(
            productToken = productWithPromo.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, USD),
                    retailPrice = moneyOf(20_00L, USD),
                ),
                ProductOption.Price(
                    geoConstraint = CAN_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, CurrencyUnit.CAD),
                    retailPrice = moneyOf(20_00L, CurrencyUnit.CAD),
                ),
            ),
        )

        testSetupHelper.createProductBrandPromo(
            productToken = productWithPromo.token,
            brandToken = brandWithPromo.token,
            code = "PRODUCT_SALE_USA",
            discountBps = 20_00L,
            countries = setOf(Country.USA),
        )

        val usaBrandCartToken = retailerUser.addToCart(productWithPromo, productOptionWithPromo, 1L).getSingleBrandCartToken()

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brandWithPromo.token))

        assertBrandCartDetails(usaBrandCartToken).hasExpectedState(
            expectedToken = usaBrandCartToken,
            expectedCartToken = retailerUser.cartToken,
            expectedBrandToken = brandWithPromo.token,
            expectedContainsSale = true,
            expectedHasOpenEndedPromo = false,
        )

        // Canadian retailer should NOT have containsSale = true (promo doesn't apply to their geo)
        val canadianRetailer = retailerUserTesterFactory.create(country = Country.CAN, currency = CurrencyUnit.CAD)

        val canadaBrandCartToken = canadianRetailer.addToCart(productWithPromo, productOptionWithPromo, 1L).getSingleBrandCartToken()

        brandCartDetailsComputer.updateBrandCartDetails(canadianRetailer.retailerToken, setOf(brandWithPromo.token))

        assertBrandCartDetails(canadaBrandCartToken).hasExpectedState(
            expectedToken = canadaBrandCartToken,
            expectedCartToken = canadianRetailer.cartToken,
            expectedBrandToken = brandWithPromo.token,
            expectedContainsSale = false,
        )
    }

    @Test
    fun `containsSale is true only when retailer qualifies for brand level promo with retailer audience`() {
        val brandWithPromo = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(brandToken = brandWithPromo.token)
        val productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, USD),
                    retailPrice = moneyOf(20_00L, USD),
                ),
                ProductOption.Price(
                    geoConstraint = CAN_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, CurrencyUnit.CAD),
                    retailPrice = moneyOf(20_00L, CurrencyUnit.CAD),
                ),
            ),
        )

        // Create a brand-level promo for EXISTING_RETAILERS in USA only
        testSetupHelper.createBrandPromoCollection(
            brandToken = brandWithPromo.token,
            code = "EXISTING_USA_ONLY",
            childPromos = listOf(
                testSetupHelper.createBrandPromo(
                    minimumAmount = moneyOf(50_00L, USD),
                    discountCents = 10_00L,
                    countries = setOf(Country.USA),
                ),
            ),
            retailerAudience = BrandPromoCollection.RetailerAudience.EXISTING_RETAILERS,
        )

        val usaBrandCartToken = retailerUser.addToCart(product, productOption, 1L).getSingleBrandCartToken()

        // New USA retailer should not have containsSale = true (not an existing customer)
        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brandWithPromo.token))

        assertBrandCartDetails(usaBrandCartToken).hasExpectedState(
            expectedToken = usaBrandCartToken,
            expectedCartToken = retailerUser.cartToken,
            expectedBrandToken = brandWithPromo.token,
            expectedContainsSale = false,
        )

        // Create an order to make the USA retailer an existing customer
        testSetupHelper.createBrandOrder(retailerUser.retailerToken, brandWithPromo.token)

        // Now the USA retailer should qualify for the promo and containsSale should be true
        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brandWithPromo.token))

        assertBrandCartDetails(usaBrandCartToken).hasExpectedState(
            expectedToken = usaBrandCartToken,
            expectedCartToken = retailerUser.cartToken,
            expectedBrandToken = brandWithPromo.token,
            expectedContainsSale = true,
            expectedHasActiveTieredPromo = true,
            expectedHasOpenEndedPromo = true,
        )

        // Canadian retailer (even if existing) should NOT have containsSale = true (wrong geo)
        val canadianRetailer = retailerUserTesterFactory.create(country = Country.CAN, currency = CurrencyUnit.CAD)

        // Make Canadian retailer an existing customer
        testSetupHelper.createBrandOrder(canadianRetailer.retailerToken, brandWithPromo.token)

        val canadaBrandCartToken = canadianRetailer.addToCart(product, productOption, 1L).getSingleBrandCartToken()

        brandCartDetailsComputer.updateBrandCartDetails(canadianRetailer.retailerToken, setOf(brandWithPromo.token))

        assertBrandCartDetails(canadaBrandCartToken).hasExpectedState(
            expectedToken = canadaBrandCartToken,
            expectedCartToken = canadianRetailer.cartToken,
            expectedBrandToken = brandWithPromo.token,
            expectedContainsSale = false,
        )
    }

    @Test
    fun `updateBrandCartDetails computes details for brand cart with no items`() {
        val addToCartResponse = retailerUser.addToCart(product, productOption, 1L)
        val brandCartToken = addToCartResponse.getSingleBrandCartToken()
        val cartItemToken = addToCartResponse.getAllCartItems().single().token!!.toToken<CART_ITEM>()

        // Remove the item to create an empty brand cart
        retailerUser.removeFromCart(cartItemToken)

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brand.token))

        assertBrandCartDetails(brandCartToken).hasExpectedState(
            expectedToken = brandCartToken,
            expectedCartToken = retailerUser.cartToken,
            expectedBrandToken = brand.token,
            expectedContainsSale = false,
        )
    }

    @Test
    fun `updateBrandCartDetails does not compute details for checked out brand carts`() {
        retailerUser.addToCart(product, productOption, 10L)
        retailerUser.checkoutCart(listOf(brand.token))

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brand.token))

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.createYawnCriteria(DbBrandCartDetailsTable) { }.exists()).isFalse()
        }
    }

    @Test
    fun `updateBrandCartDetails computes details for saved for later brand carts`() {
        val brandCartToken = retailerUser.addToCart(product, productOption, 5L).getSingleBrandCartToken()
        retailerUser.updateBrandCartSavedForLater(brand.token, savedForLater = true)

        brandCartDetailsComputer.updateBrandCartDetails(retailerUser.retailerToken, setOf(brand.token))

        assertBrandCartDetails(brandCartToken).hasExpectedState(
            expectedToken = brandCartToken,
            expectedCartToken = retailerUser.cartToken,
            expectedBrandToken = brand.token,
            expectedContainsSale = false,
        )
    }

    @Test
    fun `logs error and skips for retailers with no owning retailer user`() {
        val retailer = testSetupHelper.createRetailer()
        val brandUser = brandUserTesterFactory.create(brandToken = brand.token)
        val request = CreateBrandInvoiceCartRequest(
            retailerToken = retailer.token.id,
            brandToken = brand.token.id,
            cartToken = Token.generate<CART>().id,
        )
        val cartToken = createBrandInvoiceCartAction.CreateBrandInvoiceCart(request).cartToken!!.toToken<CART>()
        testSetupHelper.createBrandInvoice(brand.token, retailer.token, cartToken)

        brandUser.addToBrandInvoiceCart(cartToken, product, productOption)

        brandCartDetailsComputer.updateBrandCartDetails(retailer.token, setOf(brand.token))

        transactor.callPrimaryReadOnly { session ->
            assertThat(session.createYawnCriteria(DbBrandCartDetailsTable) { }.exists()).isFalse()
        }

        assertThat(TestErrorAppender.takeLastMessage()).isEqualTo("Cannot compute brand cart details for retailer.")
    }

    private fun assertBrandCartDetails(brandCartToken: Token<BRAND_CART>): ObjectAssert<DbBrandCartDetails> {
        return transactor.callPrimaryReadOnly { session ->
            val details = session.createYawnCriteria(DbBrandCartDetailsTable) { table ->
                addEq(table.brandCartToken, brandCartToken)
            }.uniqueResult()
            @Suppress("NoEmptyAssertThat")
            assertThat(details!!)
        }
    }
}

private fun ObjectAssert<DbBrandCartDetails>.hasExpectedState(
    expectedToken: Token<BRAND_CART>,
    expectedCartToken: Token<CART>,
    expectedBrandToken: Token<BRAND>,
    expectedContainsSale: Boolean = false,
    expectedHasActiveTieredPromo: Boolean = false,
    expectedHasOpenEndedPromo: Boolean = false,
) {
    satisfies { details ->
        assertThat(details.brandCartToken).isEqualTo(expectedToken)
        assertThat(details.cartToken).isEqualTo(expectedCartToken)
        assertThat(details.brandToken).isEqualTo(expectedBrandToken)
        assertThat(details.containsSale).isEqualTo(expectedContainsSale)
        assertThat(details.hasActiveTieredPromo).isEqualTo(expectedHasActiveTieredPromo)
        assertThat(details.hasOpenEndedPromo).isEqualTo(expectedHasOpenEndedPromo)
    }
}
