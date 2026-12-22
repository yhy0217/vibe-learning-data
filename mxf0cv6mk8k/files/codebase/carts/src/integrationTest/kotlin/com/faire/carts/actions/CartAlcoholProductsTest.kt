package com.faire.carts.actions

import com.faire.address.Country.NLD
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getSingleCartItem
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.retailers.RetailerUserTester
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.TestEventRecorder
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.CartItemV2.CartItemUpdate
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateResolutionType
import com.faire.proto.data.CartItemIssue.Reason.ALCOHOL_RESTRICTED_REGION
import com.faire.proto.data.Order
import com.faire.restricted_products.AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES
import com.faire.restricted_products.AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS
import com.faire.restricted_products.isAlcoholDisclaimer
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.ALCOHOL)
internal class CartAlcoholProductsTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var eventRecorder: TestEventRecorder

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var beerProduct: ProductEvent
    private lateinit var beerProductOption: ProductOptionEvent
    private lateinit var coffeeProduct: ProductEvent
    private lateinit var coffeeProductOption: ProductOptionEvent

    @BeforeEach
    fun setUp() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val beerTaxonomyTypeToken = testSetupHelper.createTaxonomyType(name = "Beer").token
        val coffeeTaxonomyTypeToken = testSetupHelper.createTaxonomyType(name = "Coffee").token

        val brand = testSetupHelper.createBrand(shipsFromCountry = NLD)
        beerProduct = testSetupHelper.publishProduct(
            brandToken = brand.token,
            taxonomyTypeToken = beerTaxonomyTypeToken,
        )
        beerProductOption = testSetupHelper.createProductOption(productToken = beerProduct.token)

        coffeeProduct = testSetupHelper.publishProduct(
            brandToken = brand.token,
            taxonomyTypeToken = coffeeTaxonomyTypeToken,
        )
        coffeeProductOption = testSetupHelper.createProductOption(productToken = coffeeProduct.token)

        settingsMutator.writeSingleValue(
            setting = ALCOHOL_TAXONOMY_TYPE_TOKENS,
            value = setOf(beerTaxonomyTypeToken),
        )

        settingsMutator.writeSingleValue(
            setting = ALCOHOL_ENABLED_COUNTRIES,
            value = setOf(NLD),
        )

        retailerUser = retailerUserTesterFactory.create(country = NLD)
    }

    private fun alcoholRestrictionUpdates(brandCart: BrandCartV2, productToken: String): List<CartItemUpdate> {
        val onLineItems = brandCart.cartItems.values.filter { it.productToken == productToken }.flatMap { it.itemUpdates }
        val onRemoved = brandCart.removedCartItems.values.filter { it.productToken == productToken }.flatMap { it.itemUpdates }
        return onLineItems + onRemoved
    }

    @Test
    @RunJobs
    fun `no alcohol restrictions without ALCOHOL_TAXONOMY_TYPE_TOKENS`() {
        settingsMutator.writeSingleValue(setting = ALCOHOL_TAXONOMY_TYPE_TOKENS, value = setOf())

        retailerUser.addToCart(beerProduct, beerProductOption)
        retailerUser.addToCart(coffeeProduct, coffeeProductOption)

        assertThat(retailerUser.getCart().brandCarts.single().cartItems.values)
            .allSatisfy { cartItem ->
                assertThat(cartItem.issues).isEmpty()
                assertThat(cartItem.itemUpdates).isEmpty()
            }

        val usRetailer = retailerUserTesterFactory.create()
        usRetailer.addToCart(beerProduct, beerProductOption)
        usRetailer.addToCart(coffeeProduct, coffeeProductOption)

        assertThat(usRetailer.getCart().brandCarts.single().cartItems.values)
            .allSatisfy { cartItem ->
                assertThat(cartItem.issues).isEmpty()
                assertThat(cartItem.itemUpdates).isEmpty()
            }
    }

    @Test
    @RunJobs
    fun `no alcohol restrictions for alcohol enabled retailer user`() {
        retailerUser.addToCart(beerProduct, beerProductOption)
        retailerUser.addToCart(coffeeProduct, coffeeProductOption)

        assertThat(retailerUser.getCart().brandCarts.single().cartItems.values)
            .allSatisfy { cartItem ->
                assertThat(cartItem.issues).isEmpty()
                assertThat(cartItem.itemUpdates).isEmpty()
            }
    }

    @Test
    @RunJobs
    fun `ALCOHOL_TAXONOMY_TYPE_TOKENS causes cart issues for alcohol restricted retailer user`() {
        val usRetailer = retailerUserTesterFactory.create()
        usRetailer.addToCart(beerProduct, beerProductOption)
        usRetailer.addToCart(coffeeProduct, coffeeProductOption)
        taskRunner.runTask<AutoResolutionTask>()

        val brandCart = usRetailer.getCart().brandCarts.single()
        with(brandCart.cartItems.values) {
            assertThat(single { it.productToken == coffeeProduct.token.id }.itemUpdates).isEmpty()
        }
        val beerUpdates = alcoholRestrictionUpdates(brandCart, beerProduct.token.id)
        assertThat(beerUpdates.map { it.reason }).contains(ALCOHOL_RESTRICTED_REGION)
        with(beerUpdates.single { it.reason == ALCOHOL_RESTRICTED_REGION }) {
            assertThat(resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)
            assertThat(message).isEqualTo("Alcohol is not available in your country")
        }
    }

    @Test
    @RunJobs
    fun `alcohol restricted user cannot place order, and issues created after order failure`() {
        val cart = retailerUser.addToCart(beerProduct, beerProductOption, quantity = 10)
        assertThat(cart.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItem = cart.getSingleCartItem()

        // ban alcohol for retailerUser (was allowed for NLD previously)
        settingsMutator.writeSingleValue(
            setting = ALCOHOL_ENABLED_COUNTRIES,
            value = setOf(),
        )

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            retailerUser.cartToken.id,
            listOf(cartItem.token!!),
        )

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(beerProduct.brandToken.id)

        taskRunner.runTask<AutoResolutionTask>()
        val brandCart = retailerUser.getCart(brandTokens = listOf(beerProduct.brandToken)).brandCarts.single()
        val beerUpdates = alcoholRestrictionUpdates(brandCart, beerProduct.token.id)
        assertThat(beerUpdates.map { it.reason }).contains(ALCOHOL_RESTRICTED_REGION)
        with(beerUpdates.single { it.reason == ALCOHOL_RESTRICTED_REGION }) {
            assertThat(resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)
            assertThat(message).isEqualTo("Alcohol is not available in your country")
        }
    }

    @Test
    @RunJobs
    fun `no cart fixing for alcohol enabled country`() {
        retailerUser.addToCart(beerProduct, beerProductOption)
        retailerUser.addToCart(coffeeProduct, coffeeProductOption)

        assertThat(retailerUser.getCart().brandCarts.single().cartItems.values)
            .allSatisfy { cartItem ->
                assertThat(cartItem.issues).isEmpty()
                assertThat(cartItem.itemUpdates).isEmpty()
            }
    }

    @Test
    fun `alcohol sale disclaimer shows if cart contains alcohol product`() {
        retailerUser.addToCart(beerProduct, beerProductOption)

        assertThat(retailerUser.getCart().brandCarts.single().disclaimers.single()).isAlcoholDisclaimer()
    }

    @Test
    fun `no alcohol sale disclaimer if cart contains no alcohol product`() {
        retailerUser.addToCart(coffeeProduct, coffeeProductOption)

        assertThat(retailerUser.getCart().brandCarts.single().disclaimers).isEmpty()
    }

    @Test
    fun `no alcohol sale disclaimer when retailer is restricted`() {
        val usRetailer = retailerUserTesterFactory.create()

        usRetailer.addToCart(beerProduct, beerProductOption)

        assertThat(usRetailer.getCart().brandCarts.single().disclaimers.singleOrNull { it.title == "Alcohol regulation" })
            .isNull()
    }

    @Test
    fun `no alcohol sale disclaimer for brand carts with no alcohol products`() {
        // A random non-restricted product (table) from another brand
        val otherBrand = testSetupHelper.createBrand()
        val otherBrandProduct = testSetupHelper.publishProduct(brandToken = otherBrand.token)
        val otherBrandProductOption = testSetupHelper.createProductOption(productToken = otherBrandProduct.token)

        retailerUser.addToCart(beerProduct, beerProductOption)
        retailerUser.addToCart(otherBrandProduct, otherBrandProductOption)

        with(retailerUser.getCart().brandCarts) {
            assertThat(single { it.brandToken == beerProduct.brandToken.id }.disclaimers.single())
                .isAlcoholDisclaimer()
            assertThat(single { it.brandToken == otherBrand.token.id }.disclaimers).noneSatisfy {
                assertThat(it).isAlcoholDisclaimer()
            }
        }
    }

    @Test
    fun `alcohol sale disclaimer is in full cart disclaimers but not checkout disclaimers`() {
        retailerUser.addToCart(beerProduct, beerProductOption)

        val brandCart = retailerUser.getCart().brandCarts.single()
        assertThat(brandCart.disclaimers.single()).isAlcoholDisclaimer()
        assertThat(brandCart.checkoutDisclaimers).noneSatisfy { assertThat(it).isAlcoholDisclaimer() }
    }

    @Test
    fun `event is recorded when alcohol disclaimer is generated`() {
        retailerUser.addToCart(beerProduct, beerProductOption)
        retailerUser.getCart()

        with(eventRecorder.lastRecordedEvent()!!) {
            assertThat(normalizedPath).isEqualTo("/alcohol-regulation-disclaimer-generated/{RETAILER}")
            assertThat(retailerToken).isEqualTo(retailerUser.retailerToken.id)
        }
    }

    @Test
    fun `event is not recorded when alcohol disclaimer is not generated`() {
        retailerUser.addToCart(coffeeProduct, coffeeProductOption)
        retailerUser.getCart()

        assertThat(eventRecorder.lastRecordedEvent()).isNull()
    }
}
