package com.faire.carts.actions

import com.faire.address.Country
import com.faire.brand.promos.BrandPromoCollectionEvent
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.api.isCartsException
import com.faire.carts.exceptions.CartServiceException.Type.DISPLAY_PRODUCT_IS_INVALID_WHEN_ADDED_TO_CART
import com.faire.carts.exceptions.CartServiceException.Type.TOO_MANY_DISPLAY_PRODUCTS_IN_BRAND_CART
import com.faire.carts.getAllCartItems
import com.faire.carts.getAllCartItemsWithIssues
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.retailers.toCartItemForUpdate
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToEUR
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.LocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateResolutionType
import com.faire.proto.carts.UpdateCartResponseV2
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CartItemIssue.Reason.DISPLAY_PRODUCT_NOT_AVAILABLE
import com.faire.proto.data.CartItemIssue.Reason.DISPLAY_PRODUCT_UNDER_MINIMUM
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Order
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.languages.Language
import com.faire.tasks.TestTaskRunner
import com.faire.test.LogLevel
import com.faire.test.RunJobs
import com.faire.test.WithLogLevel
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsFreeDisplayCartValidationTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var moneyFormatter: MoneyFormatter

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    private lateinit var retailerUserTester: RetailerUserTester

    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandEvent: BrandEvent

    private lateinit var collectionProduct1: TestSetupProduct
    private lateinit var collectionProduct2: TestSetupProduct
    private lateinit var otherProduct: TestSetupProduct

    private lateinit var displayProduct: TestSetupProduct
    private lateinit var productBasedCollection: ProductBasedCollectionEvent

    @BeforeEach
    fun setup() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        brandEvent = testSetupHelper.createBrand()
        brandToken = brandEvent.token

        collectionProduct1 = createDefaultProduct(brandEvent)
        collectionProduct2 = createDefaultProduct(brandEvent)
        otherProduct = createDefaultProduct(brandEvent)
        displayProduct = createDisplayProduct(brandEvent)

        val bpcPromoEvent = testSetupHelper.createProductBasedCollectionDisplayPromoEvent(
            displayProductToken = displayProduct.token,
            minOrderAmount = moneyOf(100_00L, USD),
        )

        productBasedCollection = testSetupHelper.createProductBasedCollection(
            brandToken = brandToken,
            items = listOf(
                collectionProduct1.toProductBasedCollectionItem(),
                collectionProduct2.toProductBasedCollectionItem(),
            ),
            promos = listOf(bpcPromoEvent),
        )

        retailerUserTester = retailerUserTesterFactory.create()
    }

    @Test
    @RunJobs
    fun `free display product quantity cannot exceed one`() {
        // Add $200 to cart
        var response = retailerUserTester.addToCart(collectionProduct1, collectionProduct2, cases = 10L)
        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(2)
            assertThat(this.total).isEqualTo(moneyOf(200_00L, USD))
        }

        // Add one free display to cart
        response = retailerUserTester.addToCart(displayProduct, cases = 1L)
        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(3)
            assertThat(this.total).isEqualTo(moneyOf(205_00L, USD)) // Free display isn't free yet
        }

        // Cannot update quantity to 2
        val displayCartItem = response.getAllCartItems().single { it.type == CartItemV2.Type.DISPLAY }
        var updatedDisplayCartItem = displayCartItem.copy(quantity = 2L)

        assertThatThrownBy {
            retailerUserTester.updateCart(updatedDisplayCartItem)
        }.isCartsException(type = TOO_MANY_DISPLAY_PRODUCTS_IN_BRAND_CART, assertLocalizationKeyExists = true)

        // Can remove from cart
        updatedDisplayCartItem = displayCartItem.copy(quantity = 0L)

        response = retailerUserTester.updateCart(updatedDisplayCartItem)
        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(2)
            assertThat(this.total).isEqualTo(moneyOf(200_00L, USD))
        }

        // Cannot add directly to cart with quantity 2
        updatedDisplayCartItem = displayCartItem.copy(quantity = 2L)

        assertThatThrownBy {
            retailerUserTester.addToCart(displayProduct, cases = 2L)
        }.isCartsException(type = TOO_MANY_DISPLAY_PRODUCTS_IN_BRAND_CART, assertLocalizationKeyExists = true)
    }

    @Test
    @RunJobs
    fun `distinct free displays from the same brand are preserved and an individual display cannot exceed quantity one`() {
        val secondDisplayProduct = createDisplayProductWithCollection(
            brandEvent = brandEvent,
            collectionProducts = listOf(collectionProduct2),
        )

        // The same paid product qualifies both display collections.
        retailerUserTester.addToCart(collectionProduct2, cases = 10L)
        retailerUserTester.addToCart(displayProduct)
        val responseAfterAddingDisplays = retailerUserTester.addToCart(secondDisplayProduct)

        assertThat(
            responseAfterAddingDisplays.getAllCartItems()
                .filter { it.type == CartItemV2.Type.DISPLAY }
                .map { it.productToken },
        ).containsExactlyInAnyOrder(displayProduct.token.id, secondDisplayProduct.token.id)

        // Updating another item in the brand cart must not collapse either display.
        val collectionProductCartItem = responseAfterAddingDisplays.getCartItemForProduct(collectionProduct2)
        val responseAfterPaidItemUpdate =
            retailerUserTester.updateCart(collectionProductCartItem.copy(quantity = 11L))
        assertThat(
            responseAfterPaidItemUpdate.getAllCartItems()
                .filter { it.type == CartItemV2.Type.DISPLAY }
                .map { it.productToken },
        ).containsExactlyInAnyOrder(displayProduct.token.id, secondDisplayProduct.token.id)

        val secondDisplayCartItem = responseAfterPaidItemUpdate.getCartItemForProduct(secondDisplayProduct)
        assertThatThrownBy {
            retailerUserTester.updateCart(secondDisplayCartItem.copy(quantity = 2L))
        }.isCartsException(type = TOO_MANY_DISPLAY_PRODUCTS_IN_BRAND_CART, assertLocalizationKeyExists = true)
    }

    @Test
    @RunJobs
    fun `each same-brand display has an independent qualification and issue lifecycle`() {
        val secondDisplayProduct = createDisplayProductWithCollection(
            brandEvent = brandEvent,
            collectionProducts = listOf(collectionProduct2),
        )

        retailerUserTester.addToCart(collectionProduct1, collectionProduct2, cases = 10L)
        retailerUserTester.addToCart(displayProduct)
        val responseAfterAddingDisplays = retailerUserTester.addToCart(secondDisplayProduct)

        assertThat(responseAfterAddingDisplays.getAllCartItemsWithIssues()).isEmpty()
        assertThat(
            responseAfterAddingDisplays.getAllCartItems()
                .filter { it.type == CartItemV2.Type.DISPLAY }
                .map { it.productToken },
        ).containsExactlyInAnyOrder(displayProduct.token.id, secondDisplayProduct.token.id)

        // Only the second display falls below its collection minimum. The first remains qualified by product 1.
        val collectionProduct2CartItem = responseAfterAddingDisplays.getCartItemForProduct(collectionProduct2)
        retailerUserTester.updateCart(collectionProduct2CartItem.copy(quantity = 0L))
        taskRunner.runTask<AutoResolutionTask>()
        val cartAfterRemovingCollectionProduct = retailerUserTester.getCart()

        assertThat(cartAfterRemovingCollectionProduct.getAllCartItemsWithIssues()).isEmpty()
        assertThat(
            cartAfterRemovingCollectionProduct.getAllCartItems()
                .filter { it.type == CartItemV2.Type.DISPLAY }
                .map { it.productToken },
        ).containsExactly(displayProduct.token.id)
        with(
            cartAfterRemovingCollectionProduct.brandCarts.single().removedCartItems.values
                .single { it.productToken == secondDisplayProduct.token.id },
        ) {
            assertThat(itemUpdates.single().reason).isEqualTo(DISPLAY_PRODUCT_UNDER_MINIMUM)
        }
    }

    @Test
    @RunJobs
    fun `can add a display from a second brand to cart`() {
        val brandEvent2 = testSetupHelper.createBrand()
        val brandToken2 = brandEvent2.token

        val brand2CollectionProduct = createDefaultProduct(brandEvent2)
        val brand2DisplayProduct = createDisplayProduct(brandEvent2)

        val bpcPromo2Event = testSetupHelper.createProductBasedCollectionDisplayPromoEvent(
            displayProductToken = brand2DisplayProduct.token,
            minOrderAmount = moneyOf(100_00L, USD),
        )

        testSetupHelper.createProductBasedCollection(
            brandToken = brandToken2,
            items = listOf(brand2CollectionProduct.toProductBasedCollectionItem()),
            promos = listOf(bpcPromo2Event),
        )

        // Add display from first brand to cart
        retailerUserTester.addToCart(collectionProduct1, collectionProduct2, cases = 10L)
        var response = retailerUserTester.addToCart(displayProduct, cases = 1L)
        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(3)
            assertThat(this.total).isEqualTo(moneyOf(205_00L, USD)) // Free display isn't free yet
        }

        // Add display from second brand to cart (Only the changed cart is returned)
        retailerUserTester.addToCart(brand2CollectionProduct, cases = 20L)
        response = retailerUserTester.addToCart(brand2DisplayProduct)

        assertThat(response.brandCarts).hasSize(1)
        with(response.brandCarts.single { it.brandToken!! == brandToken2.id }) {
            assertThat(this.cartItems).hasSize(2)
            assertThat(this.total).isEqualTo(moneyOf(205_00L, USD)) // Free display isn't free yet
        }

        // Fetch both brand carts
        val cartResponse = retailerUserTester.getCart(brandTokens = listOf(brandToken, brandToken2))

        assertThat(cartResponse.brandCarts).hasSize(2)
        with(cartResponse.brandCarts.single { it.brandToken!! == brandToken.id }) {
            assertThat(this.cartItems).hasSize(3)
            assertThat(this.total).isEqualTo(moneyOf(205_00L, USD)) // Free display isn't free yet
        }

        with(cartResponse.brandCarts.single { it.brandToken!! == brandToken2.id }) {
            assertThat(this.cartItems).hasSize(2)
            assertThat(this.total).isEqualTo(moneyOf(205_00L, USD)) // Free display isn't free yet
        }
    }

    @Test
    @RunJobs
    fun `display products do not trigger the DeactivatedItemCartItemValidator`() {
        // Add $200 to cart
        var response = retailerUserTester.addToCart(collectionProduct1, collectionProduct2, cases = 10L)
        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(2)
            assertThat(this.total).isEqualToUSD(200_00L)
        }

        // Add one free display to cart
        response = retailerUserTester.addToCart(displayProduct, cases = 1L)
        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(3)
            assertThat(this.total).isEqualToUSD(205_00L) // Free display isn't free yet
        }

        val validationResponse = retailerUserTester.validateCartItemsForOrder(
            cartToken = response.token!!,
            itemTokens = response.getAllCartItems().map { it.token!! },
        )

        assertThat(validationResponse.failureReason).isNull()
        assertThat(validationResponse.failedBrandTokens).isEmpty()
    }

    @Test
    @RunJobs
    fun `can hit display minimum and add display in same request`() {
        assertThat(retailerUserTester.getCart().brandCarts).isEmpty()

        // Add $140 to cart with the display
        val response = retailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1, collectionProduct2),
            casesProductsToAddToCart = 7L,
        )

        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(3)
            assertThat(this.total).isEqualToUSD(145_00L) // $10 * 7 + $10 * 7 + $5 (Free display isn't free yet)
        }
    }

    @Test
    @RunJobs
    fun `cannot add free display to cart below minimum`() {
        // Add $40 to cart, which is below the $100 minimum
        var response = retailerUserTester.addToCart(collectionProduct1, cases = 7L)
        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(1)
            assertThat(this.total).isEqualToUSD(70_00L) // $10 * 7
        }

        assertThatThrownBy {
            retailerUserTester.addToCart(displayProduct)
        }.isCartsException(type = DISPLAY_PRODUCT_IS_INVALID_WHEN_ADDED_TO_CART, assertLocalizationKeyExists = true)

        // Non-collection products do not count towards minimum
        response = retailerUserTester.addToCart(otherProduct, cases = 10L)
        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(2)
            assertThat(this.total).isEqualToUSD(170_00L)
        }

        assertThatThrownBy {
            retailerUserTester.addToCart(displayProduct)
        }.isCartsException(type = DISPLAY_PRODUCT_IS_INVALID_WHEN_ADDED_TO_CART, assertLocalizationKeyExists = true)

        // Update cart to be above minimum, then lower it again in the same request as the product being added to cart
        response = retailerUserTester.addToCart(collectionProduct2, cases = 9L)
        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(3)
            assertThat(this.total).isEqualToUSD(260_00L)
        }

        val cartItems = response.getAllCartItems()
        val cartItemForCollectionProduct1 = cartItems.single { it.productToken!! == collectionProduct1.token.id }
        val cartItemForCollectionProduct2 = cartItems.single { it.productToken!! == collectionProduct2.token.id }

        assertThatThrownBy {
            retailerUserTester.updateCart(
                // Lowered to a total of $90
                cartItemsForUpdate = listOf(
                    displayProduct.toCartItemForUpdate(quantity = 1L),
                    cartItemForCollectionProduct1.copy(quantity = 4L).toCartItemForUpdate(),
                    cartItemForCollectionProduct2.copy(quantity = 5L).toCartItemForUpdate(),
                ),
            )
        }.isCartsException(type = DISPLAY_PRODUCT_IS_INVALID_WHEN_ADDED_TO_CART, assertLocalizationKeyExists = true)
    }

    @Test
    @RunJobs
    fun `removing display product from cart clears its cart issue`() {
        // Add $120 to cart (hitting $100 minimum) and free cart item
        val response = retailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1, collectionProduct2),
            casesProductsToAddToCart = 6L,
        )

        with(response.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(3)
            assertThat(this.total).isEqualToUSD(125_00L) // Free display isn't free yet
        }

        // Remove product 2 from cart, falling below the minimum and generating a cart item issue
        val cartItemForCollectionProduct2 = response.getCartItemForProduct(collectionProduct2)
        retailerUserTester.updateCart(cartItemForCollectionProduct2.copy(quantity = 0L))
        taskRunner.runTask<AutoResolutionTask>()
        val cart = retailerUserTester.getCart()
        with(cart.brandCarts.single()) {
            assertThat(this.cartItems).hasSize(1)
            assertThat(this.total).isEqualToUSD(60_00L)
        }

        assertThat(
            cart.brandCarts.single().removedCartItems.values.single {
                it.productToken == displayProduct.token.id
            }.itemUpdates.single().reason,
        ).isEqualTo(DISPLAY_PRODUCT_UNDER_MINIMUM)

        // Display is auto-removed (resolution recorded on removed line); active cart lines have no display update
        assertThat(cart.getAllCartItems().flatMap { it.itemUpdates }).noneMatch { it.reason == DISPLAY_PRODUCT_UNDER_MINIMUM }
    }

    @Test
    @RunJobs
    fun `display is auto-removed when the PBC promo is deactivated`() {
        // Add $150 to cart (hitting $100 minimum) and free cart item
        var response = retailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1),
            casesProductsToAddToCart = 15L,
        )

        assertThat(response.getAllCartItemsWithIssues()).isEmpty()

        // Brand deactivates the PBC promo
        productBasedCollection = testSetupHelper.updateProductBasedCollection(
            token = productBasedCollection.token,
            updatedPromos = listOf(
                productBasedCollection.promos.single().copy(isActive = false),
            ),
        )

        // Display is auto-removed asynchronously via @RecomputeCartItemIssuesOnUpdate
        taskRunner.runTask<AutoResolutionTask>()
        val cart = retailerUserTester.getCart(brandTokens = listOf(brandToken))
        assertThat(cart.getAllCartItemsWithIssues()).isEmpty()
        val itemUpdate = cart.brandCarts.single().removedCartItems.values
            .single { it.productToken == displayProduct.token.id }
            .itemUpdates.single()
        assertThat(itemUpdate.reason).isEqualTo(DISPLAY_PRODUCT_NOT_AVAILABLE)
        assertThat(itemUpdate.resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)

        // Display stays removed when retailer adds another product to cart
        response = retailerUserTester.addToCart(collectionProduct1)

        assertThat(response.getAllCartItemsWithIssues()).isEmpty()
        val itemUpdateAfterAddToCart = response.brandCarts.single().removedCartItems.values
            .single { it.productToken == displayProduct.token.id }
            .itemUpdates.single()
        assertThat(itemUpdateAfterAddToCart.reason).isEqualTo(DISPLAY_PRODUCT_NOT_AVAILABLE)
        assertThat(itemUpdateAfterAddToCart.resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)

        assertPbcReplicationLagWarning(expectedCount = 0)
    }

    @Test
    @RunJobs
    fun `display is auto-removed when the retailer tries to checkout with deactivated PBC`() {
        // Add $120 to cart (hitting $100 minimum) and free cart item
        val response = retailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1, collectionProduct2),
            casesProductsToAddToCart = 6L,
        )

        assertThat(response.getAllCartItemsWithIssues()).isEmpty()

        // Brand deactivates the PBC promo
        productBasedCollection = testSetupHelper.updateProductBasedCollection(
            token = productBasedCollection.token,
            updatedPromos = listOf(
                productBasedCollection.promos.single().copy(isActive = false),
            ),
        )

        // Display is auto-removed asynchronously via @RecomputeCartItemIssuesOnUpdate
        taskRunner.runTask<AutoResolutionTask>()
        val cart = retailerUserTester.getCart(brandTokens = listOf(brandToken))
        assertThat(cart.getAllCartItemsWithIssues()).isEmpty()
        val itemUpdate = cart.brandCarts.single().removedCartItems.values
            .single { it.productToken == displayProduct.token.id }
            .itemUpdates.single()
        assertThat(itemUpdate.reason).isEqualTo(DISPLAY_PRODUCT_NOT_AVAILABLE)
        assertThat(itemUpdate.resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)

        // Checkout succeeds since the display was already auto-removed
        val orderValidationResponse = retailerUserTester.validateCartItemsForOrder(
            cartToken = retailerUserTester.cartToken.id,
            itemTokens = cart.getAllCartItems().map { it.token!! },
        )

        assertThat(orderValidationResponse.failureReason).isNull()

        assertPbcReplicationLagWarning(expectedCount = 0)
    }

    @Test
    @RunJobs
    fun `display is auto-removed when the retailer updates the cart after the PBC promo is un-published`() {
        // Add $150 to cart (hitting $100 minimum) and free cart item
        val response = retailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1),
            casesProductsToAddToCart = 15L,
        )

        assertThat(response.getAllCartItemsWithIssues()).isEmpty()

        // Brand un-publishes the PBC
        productBasedCollection = testSetupHelper.updateProductBasedCollection(
            token = productBasedCollection.token,
            updatedState = ProductBasedCollectionState.ARCHIVED,
        )

        // No auto-removal yet because cart hasn't been updated
        val cart = retailerUserTester.getCart(brandTokens = listOf(brandToken))
        assertThat(cart.getAllCartItemsWithIssues()).isEmpty()
        assertThat(cart.brandCarts.single().removedCartItems).isEmpty()

        // Display is auto-removed when retailer adds another product to cart
        retailerUserTester.addToCart(collectionProduct1)
        taskRunner.runTask<AutoResolutionTask>()
        val cartAfterAddToCart = retailerUserTester.getCart(brandTokens = listOf(brandToken))

        assertThat(cartAfterAddToCart.getAllCartItemsWithIssues()).isEmpty()
        val itemUpdate = cartAfterAddToCart.brandCarts.single().removedCartItems.values
            .single { it.productToken == displayProduct.token.id }
            .itemUpdates.single()
        assertThat(itemUpdate.reason).isEqualTo(DISPLAY_PRODUCT_NOT_AVAILABLE)
        assertThat(itemUpdate.resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)
        assertThat(itemUpdate.message).isEqualTo("Display no longer available")

        assertPbcReplicationLagWarning(expectedCount = 0)
    }

    @Test
    @RunJobs
    fun `display is auto-removed when the retailer tries to checkout with un-published PBC`() {
        // Add $120 to cart (hitting $100 minimum) and free cart item
        val response = retailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1, collectionProduct2),
            casesProductsToAddToCart = 6L,
        )

        assertThat(response.getAllCartItemsWithIssues()).isEmpty()

        // Brand un-publishes the PBC
        productBasedCollection = testSetupHelper.updateProductBasedCollection(
            token = productBasedCollection.token,
            updatedState = ProductBasedCollectionState.ARCHIVED,
        )

        // No auto-removal yet because cart hasn't been updated
        val cart = retailerUserTester.getCart(brandTokens = listOf(brandToken))
        assertThat(cart.getAllCartItemsWithIssues()).isEmpty()
        assertThat(cart.brandCarts.single().removedCartItems).isEmpty()

        // Display is auto-removed when we go to checkout
        val orderValidationResponse = retailerUserTester.validateCartItemsForOrder(
            cartToken = retailerUserTester.cartToken.id,
            itemTokens = response.getAllCartItems().map { it.token!! },
        )

        assertThat(orderValidationResponse.failureReason).isNotNull()
        assertThat(orderValidationResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)

        taskRunner.runTask<AutoResolutionTask>()
        val cartAfterValidation = retailerUserTester.getCart(brandTokens = listOf(brandToken))
        assertThat(cartAfterValidation.getAllCartItemsWithIssues()).isEmpty()
        val itemUpdate = cartAfterValidation.brandCarts.single().removedCartItems.values
            .single { it.productToken == displayProduct.token.id }
            .itemUpdates.single()
        assertThat(itemUpdate.reason).isEqualTo(DISPLAY_PRODUCT_NOT_AVAILABLE)
        assertThat(itemUpdate.resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)

        assertPbcReplicationLagWarning(expectedCount = 0)
    }

    @Test
    @RunJobs
    @WithLogLevel(LogLevel.WARN)
    fun `a cart item issue is generated if no the PBC cannot be found on the cart service due to replication lag`() {
        // Brand creates a display product, but the PBC hasn't been replicated yet!
        val brandEvent2 = testSetupHelper.createBrand()
        val brand2DisplayProduct = createDisplayProduct(brandEvent2)

        // Retailer cannot add to cart because we can't validate the minimum
        assertThatThrownBy {
            retailerUserTester.addToCart(brand2DisplayProduct)
        }.isCartsException(type = DISPLAY_PRODUCT_IS_INVALID_WHEN_ADDED_TO_CART, assertLocalizationKeyExists = true)

        assertPbcReplicationLagWarning(expectedCount = 1)
    }

    @Test
    @RunJobs
    fun `DISPLAY_PRODUCT_UNDER_MINIMUM auto-removes display for a french retailer`() {
        val frenchRetailerUserTester = retailerUserTesterFactory.create(
            country = Country.FRA,
            localeKey = LocaleKey(Country.FRA, Language.FRA),
        )

        val response = frenchRetailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1, collectionProduct2),
            casesProductsToAddToCart = 6L,
        )

        val cartItems = response.getAllCartItems()
        val cartItemForCollectionProduct2 = cartItems.single { it.productToken!! == collectionProduct2.token.id }

        frenchRetailerUserTester.updateCart(cartItemForCollectionProduct2.copy(quantity = 0L))
        taskRunner.runTask<AutoResolutionTask>()
        val cart = frenchRetailerUserTester.getCart()
        assertThat(cart.getAllCartItemsWithIssues()).isEmpty()

        val itemUpdate = cart.brandCarts.single().removedCartItems.values
            .single { it.productToken == displayProduct.token.id }
            .itemUpdates.single()
        assertThat(itemUpdate.reason).isEqualTo(DISPLAY_PRODUCT_UNDER_MINIMUM)
        assertThat(itemUpdate.resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)
        assertThat(itemUpdate.message).isEqualTo(
            stringTranslator.get(
                LocaleKey.FRENCH,
                "cart_redesign.item_issue.display_under_minimum",
                moneyFormatter.formatWithLocale(
                    currencyLocaleKey = CurrencyLocaleKey(Country.FRA, Language.FRA),
                    money = moneyOf(80_00L, CurrencyUnit.EUR),
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `DISPLAY_PRODUCT_NOT_AVAILABLE auto-removes display for a french retailer`() {
        val frenchRetailerUserTester = retailerUserTesterFactory.create(
            country = Country.FRA,
            localeKey = LocaleKey(Country.FRA, Language.FRA),
        )

        // Add 96€ to cart (hitting 80€ minimum) and free cart item
        val response = frenchRetailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1, collectionProduct2),
            casesProductsToAddToCart = 6L,
        )

        // 96€ from items + 4€ from display (Display isn't free on the cart service)
        assertThat(response.brandCarts.single().total).isEqualToEUR(100_00L)

        assertThat(response.getAllCartItemsWithIssues()).isEmpty()

        // Brand un-publishes the PBC
        productBasedCollection = testSetupHelper.updateProductBasedCollection(
            token = productBasedCollection.token,
            updatedState = ProductBasedCollectionState.ARCHIVED,
        )

        // Display is auto-removed when trying to checkout
        frenchRetailerUserTester.validateCartItemsForOrder(
            cartToken = frenchRetailerUserTester.cartToken.id,
            itemTokens = response.getAllCartItems().map { it.token!! },
        )

        taskRunner.runTask<AutoResolutionTask>()
        val cart = frenchRetailerUserTester.getCart(brandTokens = listOf(brandToken))
        assertThat(cart.getAllCartItemsWithIssues()).isEmpty()
        val itemUpdate = cart.brandCarts.single().removedCartItems.values
            .single { it.productToken == displayProduct.token.id }
            .itemUpdates.single()
        assertThat(itemUpdate.reason).isEqualTo(DISPLAY_PRODUCT_NOT_AVAILABLE)
        assertThat(itemUpdate.resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)
        assertThat(itemUpdate.message)
            .isEqualTo(stringTranslator.get(LocaleKey.FRENCH, "cart_redesign.item_issue.display_no_longer_available"))
    }

    @Test
    @RunJobs
    fun `free display minimum is calculated after product-level discounts, but before catalog-level discount`() {
        createProductLevelPromotion(
            brandToken = brandToken,
            products = listOf(collectionProduct2),
            bpsDiscount = 40_00L,
        )

        // Add $96 to cart, which is below the $100 minimum
        //   > collectionProduct1: $60 ($10 * 6)
        //   > collectionProduct2: $36 ($10 * 6, but discounted to $6 * 6)
        var response = retailerUserTester.addToCart(collectionProduct1, collectionProduct2, cases = 6L)

        assertThatThrownBy {
            retailerUserTester.addToCart(displayProduct)
        }.isCartsException(type = DISPLAY_PRODUCT_IS_INVALID_WHEN_ADDED_TO_CART, assertLocalizationKeyExists = true)

        // Update cart to $102 total:
        //   > collectionProduct1: $60 ($10 * 6)
        //   > collectionProduct2: $42 ($10 * 7, but discounted to $6 * 7)
        val collectionProduct2CartItem = response.getCartItemForProduct(collectionProduct2)
        retailerUserTester.updateCart(collectionProduct2CartItem.copy(quantity = 7L))

        response = retailerUserTester.addToCart(displayProduct)
        assertThat(response.getAllCartItems()).hasSize(3)

        val cartItemWithIssue = response.getAllCartItemsWithIssues().singleOrNull()
        assertThat(cartItemWithIssue).isNull()

        // Start a catalog level promotion that discounts everything by 20%
        createCatalogLevelPromotion(brandToken = brandToken, bpsDiscount = 20_00L)

        val validationResponse = retailerUserTester.validateCartItemsForOrder(
            cartToken = response.token!!,
            itemTokens = response.getAllCartItems().map { it.token!! },
        )

        assertThat(validationResponse.failureReason).isNull()
        assertThat(validationResponse.failedBrandTokens).isEmpty()
    }

    @Test
    @RunJobs
    fun `display is auto-removed if a product-level discount starts after the display is added`() {
        val bpcEvent = createProductLevelPromotion(
            brandToken = brandToken,
            products = listOf(collectionProduct2),
            bpsDiscount = 40_00L,
            startAt = clock.currentDateTime().plusDays(2),
        )

        // Add $120 with collection
        val response = retailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1, collectionProduct2),
            casesProductsToAddToCart = 6L,
        )

        assertThat(response.getAllCartItemsWithIssues()).isEmpty()

        // Promotion is active several days later
        clock.advance(3, TimeUnit.DAYS)
        testSetupHelper.updateBrandPromoCollection(token = bpcEvent.token) {
            bpcEvent.copy(state = BrandPromoCollection.State.ACTIVE)
        }

        // Display is auto-removed at checkout validation because the discount drops the total below the minimum
        var validationResponse = retailerUserTester.validateCartItemsForOrder(
            cartToken = response.token!!,
            itemTokens = response.getAllCartItems().map { it.token!! },
        )

        assertThat(validationResponse.failureReason).isNotNull()
        assertThat(validationResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)

        taskRunner.runTask<AutoResolutionTask>()
        val cart = retailerUserTester.getCart(brandTokens = listOf(brandToken))
        assertThat(cart.getAllCartItemsWithIssues()).isEmpty()
        val itemUpdate = cart.brandCarts.single().removedCartItems.values
            .single { it.productToken == displayProduct.token.id }
            .itemUpdates.single()
        assertThat(itemUpdate.reason).isEqualTo(DISPLAY_PRODUCT_UNDER_MINIMUM)
        assertThat(itemUpdate.resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)

        // Promotion expires 30 days later. But the PLP isn't counted as soon as we pass the `expiresAt` time,
        // even before the `EXPIRED` event arrives
        clock.advance(30, TimeUnit.DAYS)

        // Re-add the display now that the promotion has expired and the minimum is met again
        val responseAfterReAdd = retailerUserTester.addToCart(displayProduct)
        assertThat(responseAfterReAdd.getAllCartItems()).hasSize(3)

        validationResponse = retailerUserTester.validateCartItemsForOrder(
            cartToken = response.token!!,
            itemTokens = responseAfterReAdd.getAllCartItems().map { it.token!! },
        )

        assertThat(validationResponse.failureReason).isNull()
        assertThat(validationResponse.failedBrandTokens).isEmpty()

        testSetupHelper.updateBrandPromoCollection(token = bpcEvent.token) {
            bpcEvent.copy(state = BrandPromoCollection.State.EXPIRED)
        }

        // Still no issue once the promotion is EXPIRED
        validationResponse = retailerUserTester.validateCartItemsForOrder(
            cartToken = response.token!!,
            itemTokens = responseAfterReAdd.getAllCartItems().map { it.token!! },
        )

        assertThat(validationResponse.failureReason).isNull()
        assertThat(validationResponse.failedBrandTokens).isEmpty()
    }

    @Test
    @RunJobs
    fun `free display minimum is calculated after product-level discounts - international`() {
        createProductLevelPromotion(
            brandToken = brandToken,
            products = listOf(collectionProduct1, collectionProduct2),
            bpsDiscount = 40_00L,
        )

        val frenchRetailerUserTester = retailerUserTesterFactory.create(
            country = Country.FRA,
            localeKey = LocaleKey(Country.FRA, Language.FRA),
        )

        // Add 76.8€ to cart, which is below the 80€ minimum
        //   > collectionProduct1: 38.4€ (8€ * 8, but discounted to 4.8€ * 8)
        //   > collectionProduct2: 38.4€ (8€ * 8, but discounted to 4.8€ * 8)
        frenchRetailerUserTester.addToCart(collectionProduct1, collectionProduct2, cases = 8L)

        assertThatThrownBy {
            frenchRetailerUserTester.addToCart(displayProduct)
        }.isCartsException(type = DISPLAY_PRODUCT_IS_INVALID_WHEN_ADDED_TO_CART, assertLocalizationKeyExists = true)
    }

    @Test
    @RunJobs
    fun `free display minimum ignores ineligible product level promotions`() {
        // Promotion is only eligible for EU retailers
        createProductLevelPromotion(
            brandToken = brandToken,
            products = listOf(collectionProduct1, collectionProduct2),
            bpsDiscount = 40_00L,
            countryGroups = setOf(CountryGroup.EUROPEAN_UNION),
        )

        val frenchRetailerUserTester = retailerUserTesterFactory.create(
            country = Country.FRA,
            localeKey = LocaleKey(Country.FRA, Language.FRA),
        )

        // Add 76.8€ to cart, which is below the 80€ minimum
        //   > collectionProduct1: 38.4€ (8€ * 8, but discounted to 4.8€ * 8)
        //   > collectionProduct2: 38.4€ (8€ * 8, but discounted to 4.8€ * 8)
        frenchRetailerUserTester.addToCart(collectionProduct1, collectionProduct2, cases = 8L)

        assertThatThrownBy {
            frenchRetailerUserTester.addToCart(displayProduct)
        }.isCartsException(type = DISPLAY_PRODUCT_IS_INVALID_WHEN_ADDED_TO_CART, assertLocalizationKeyExists = true)

        // Ineligible retailer hits minimum by adding the same amount to cart
        val usRetailerUserTester = retailerUserTester

        // Add $120 to cart, which is above the $100 minimum.
        // But if this retailer was eligible for the promotion, their subtotal would be $120 * 0.6 = $72 (below the minimum)
        usRetailerUserTester.addToCart(collectionProduct1, collectionProduct2, cases = 8L)

        val response = usRetailerUserTester.addToCart(displayProduct)
        assertThat(response.getAllCartItems()).hasSize(3)
    }

    @Test
    @RunJobs
    fun `zero quantity free display cart item is ignored by validation`() {
        assertThat(retailerUserTester.getCart().brandCarts).isEmpty()

        // Add $140 to cart with the display
        var response = retailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1, collectionProduct2),
            casesProductsToAddToCart = 7L,
        )

        assertThat(response.getAllCartItems()).hasSize(3)

        // Remove display from cart
        val displayCartItem = response.getCartItemForProduct(displayProduct)
        response = retailerUserTester.updateCart(displayCartItem.copy(quantity = 0L))

        assertThat(response.getAllCartItems()).hasSize(2)

        // Brand deactivated the first BPC and creates a second BPC with a different free display
        testSetupHelper.updateProductBasedCollection(
            token = productBasedCollection.token,
            updatedPromos = listOf(
                productBasedCollection.promos.single().copy(isActive = false),
            ),
        )

        val displayProduct2 = createDisplayProduct(brandEvent)

        testSetupHelper.createProductBasedCollection(
            brandToken = brandToken,
            items = listOf(
                collectionProduct2.toProductBasedCollectionItem(),
                otherProduct.toProductBasedCollectionItem(),
            ),
            promos = listOf(
                testSetupHelper.createProductBasedCollectionDisplayPromoEvent(
                    displayProductToken = displayProduct2.token,
                    minOrderAmount = moneyOf(100_00L, USD),
                ),
            ),
        )

        // Retailer hits minimum for second BPC
        response = retailerUserTester.addToCart(otherProduct, cases = 7)

        assertThat(response.getAllCartItems()).hasSize(3)

        // Add display from second BPC to cart
        response = retailerUserTester.addToCart(displayProduct2)
        assertThat(response.getAllCartItems()).hasSize(4)

        val cartItemWithIssue = response.getAllCartItemsWithIssues().singleOrNull()
        assertThat(cartItemWithIssue).isNull()
    }

    private fun createDefaultProduct(brandEvent: BrandEvent): TestSetupProduct {
        return productBuilderProvider.get()
            .setPricesByWholesale(wholesalePriceUsdCents = 10_00L)
            .setUnitMultiplier(1L)
            .build(brandEvent)
    }

    private fun createDisplayProduct(brandEvent: BrandEvent): TestSetupProduct {
        val newDisplayProduct = productBuilderProvider.get()
            .setPricesByWholesale(wholesalePriceUsdCents = 5_00L)
            .setUnitMultiplier(1L)
            .build(brandEvent)

        val updatedEvent = testSetupHelper.updateProduct(token = newDisplayProduct.token) { event ->
            event.copy(
                state = Product.State.DELETED,
                lifecycleState = Product.LifecycleState.SOFT_DELETED,
                merchandisingType = Product.MerchandisingType.DISPLAY,
            )
        }

        return TestSetupProduct(
            productEvent = updatedEvent,
            options = newDisplayProduct.options,
        )
    }

    private fun createDisplayProductWithCollection(
        brandEvent: BrandEvent,
        collectionProducts: List<TestSetupProduct>,
    ): TestSetupProduct {
        val newDisplayProduct = createDisplayProduct(brandEvent)
        val promo = testSetupHelper.createProductBasedCollectionDisplayPromoEvent(
            displayProductToken = newDisplayProduct.token,
            minOrderAmount = moneyOf(100_00L, USD),
        )
        testSetupHelper.createProductBasedCollection(
            brandToken = brandEvent.token,
            items = collectionProducts.map { it.toProductBasedCollectionItem() },
            promos = listOf(promo),
        )
        return newDisplayProduct
    }

    @Test
    @RunJobs
    fun `only items from updated brands have issues refreshed`() {
        // Add $150 to cart (hitting $100 minimum) and free cart item from first brand
        retailerUserTester.addToCartWithDisplay(
            displayProduct = displayProduct,
            productsToAddToCart = listOf(collectionProduct1),
            casesProductsToAddToCart = 15L,
        )

        // create another brand with free display item
        val anotherBrandEvent = testSetupHelper.createBrand()
        val anotherBrandToken = brandEvent.token

        val anotherCollectionProduct1 = createDefaultProduct(anotherBrandEvent)
        val anotherCollectionProduct2 = createDefaultProduct(anotherBrandEvent)
        val anotherDisplayProduct = createDisplayProduct(anotherBrandEvent)

        val bpcPromoEvent = testSetupHelper.createProductBasedCollectionDisplayPromoEvent(
            displayProductToken = anotherDisplayProduct.token,
            minOrderAmount = moneyOf(100_00L, USD),
        )

        val anotherProductBasedCollection = testSetupHelper.createProductBasedCollection(
            brandToken = anotherBrandToken,
            items = listOf(
                anotherCollectionProduct1.toProductBasedCollectionItem(),
                anotherCollectionProduct2.toProductBasedCollectionItem(),
            ),
            promos = listOf(bpcPromoEvent),
        )

        // Add $150 to cart (hitting $100 minimum) and free cart item from another brand
        retailerUserTester.addToCartWithDisplay(
            displayProduct = anotherDisplayProduct,
            productsToAddToCart = listOf(anotherCollectionProduct1),
            casesProductsToAddToCart = 15L,
        )

        // Brand deactivates the PBC promo
        productBasedCollection = testSetupHelper.updateProductBasedCollection(
            token = productBasedCollection.token,
            updatedPromos = listOf(
                productBasedCollection.promos.single().copy(isActive = false),
            ),
        )

        // another brand deactivates the PBC promo
        testSetupHelper.updateProductBasedCollection(
            token = anotherProductBasedCollection.token,
            updatedPromos = listOf(
                anotherProductBasedCollection.promos.single().copy(isActive = false),
            ),
        )

        // Display is auto-removed when retailer adds another product to cart
        retailerUserTester.addToCart(collectionProduct1)
        taskRunner.runTask<AutoResolutionTask>()
        val cart = retailerUserTester.getCart(brandTokens = listOf(brandToken))

        // only display from first brand is auto-removed (only that brand cart was updated)
        assertThat(cart.getAllCartItemsWithIssues()).isEmpty()
        val removedDisplay = cart.brandCarts.single().removedCartItems.values
            .singleOrNull { it.productToken == displayProduct.token.id }
        assertThat(removedDisplay).isNotNull()
        with(removedDisplay!!.itemUpdates.single()) {
            assertThat(reason).isEqualTo(DISPLAY_PRODUCT_NOT_AVAILABLE)
            assertThat(resolutionType).isEqualTo(CartItemUpdateResolutionType.ITEM_REMOVED)
        }
    }

    private fun assertPbcReplicationLagWarning(expectedCount: Int) {
        val warnings = TestWarningAppender.takeLastMessagesContaining(substring = "No PBC found for display product")
        assertThat(warnings).hasSize(expectedCount)
    }

    private fun createProductLevelPromotion(
        brandToken: Token<BRAND>,
        products: List<TestSetupProduct>,
        bpsDiscount: Long,
        startAt: DateTime = clock.currentDateTime(),
        countryGroups: Set<CountryGroup> = setOf(),
    ): BrandPromoCollectionEvent {
        val childPromos = products.map { product ->
            testSetupHelper.createBrandPromo(
                productToken = product.token,
                discountBps = bpsDiscount,
                countryGroups = countryGroups,
            )
        }

        val brandPromoCollectionEvent = testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            type = BrandPromoCollection.Type.PRODUCT,
            code = "PLP_Test",
            childPromos = childPromos,
            startAt = startAt,
            endAt = startAt.plusDays(30),
        )

        // To avoid testing border condition
        clock.advance(1, TimeUnit.MINUTES)

        return brandPromoCollectionEvent
    }

    private fun createCatalogLevelPromotion(
        brandToken: Token<BRAND>,
        bpsDiscount: Long,
    ) {
        // Real promotions have to have a minimum of at least the brand minimum, but that's not relevant here.
        val childPromos = listOf(
            testSetupHelper.createBrandPromo(
                minimumAmount = moneyOf(1_00, USD),
                discountBps = bpsDiscount,
            ),
        )

        testSetupHelper.createBrandPromoCollection(
            brandToken = brandToken,
            type = BrandPromoCollection.Type.TIERED,
            code = "CATALOG_Test",
            childPromos = childPromos,
        )

        // To avoid testing border condition
        clock.advance(1, TimeUnit.MINUTES)
    }
}

private fun RetailerUserTester.addToCartWithDisplay(
    displayProduct: TestSetupProduct,
    productsToAddToCart: List<TestSetupProduct>,
    casesProductsToAddToCart: Long = 1L,
): UpdateCartResponseV2 {
    val cartItemsForUpdate = (productsToAddToCart + displayProduct).map { product ->
        val quantity = if (product == displayProduct) 1L else product.unitMultiplier * casesProductsToAddToCart
        product.toCartItemForUpdate(quantity)
    }

    return this.updateCart(cartItemsForUpdate)
}

private fun UpdateCartResponseV2.getCartItemForProduct(product: TestSetupProduct): CartItemV2 {
    return this.getAllCartItems().single { it.productToken!!.toToken<PRODUCT>() == product.token }
}
