package com.faire.carts.issues.auto_resolution

import com.faire.address.Country
import com.faire.address.Country.USA
import com.faire.address.GeoConstraints
import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.issues.ForceRefreshCartJob
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.localization.CurrencyLocaleKey
import com.faire.localization.MoneyFormatter
import com.faire.product_based_collections.ProductBasedCollectionEvent
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType.SUBSCRIBED_TO_NOTIFICATIONS
import com.faire.proto.carts.CartItemV2.CartItemUpdate.CartItemUpdateCtaType.SUBSCRIBE_TO_NOTIFICATIONS
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption
import com.faire.restricted_products.TaxonomyRestrictionFixtures
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartApiV2AutoResolvedCartItemsTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Inject
    private lateinit var moneyFormatter: MoneyFormatter

    @Inject
    private lateinit var taxonomyRestrictionFixtures: TaxonomyRestrictionFixtures

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var prepackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand(shipsFromCountry = Country.CAN)

        autoResolutionTaskConfigWriter.createSyncConfig()
    }

    @Test
    @RunJobs
    fun `can fetch a brand cart that had some items removed`() {
        val productTokensInCart = getAndAddProductTokens()
        for (productToken in productTokensInCart.take(2)) {
            testSetupHelper.updateProduct(productToken) { event -> event.copy(lifecycleState = UNPUBLISHED) }
        }

        taskRunner.runTask<AutoResolutionTask>()

        with(retailer.getCart(brandTokens = listOf(brand.token)).brandCarts.single()) {
            assertThat(cartItems).hasSize(1)
            assertThat(cartItems.values.single().productToken).isEqualTo(productTokensInCart.last().id)

            assertThat(removedCartItems).hasSize(2)
            assertThat(removedCartItems.values.map { it.productToken })
                .containsExactlyInAnyOrderElementsOf(productTokensInCart.take(2).map { it.id })
            assertThat(removedCartItems.values.flatMap { it.itemUpdates }.mapToSet { it.message }).containsExactly("No longer available")
            assertThat(removedCartItems.values).allMatch { it.badgeList == null }
        }
    }

    @Test
    @RunJobs
    fun `can fetch a brand cart that had all of its items removed`() {
        val productTokensInCart = getAndAddProductTokens()
        for (productToken in productTokensInCart) {
            testSetupHelper.updateProduct(productToken) { event -> event.copy(lifecycleState = UNPUBLISHED) }
        }

        taskRunner.runTask<AutoResolutionTask>()
        assertAutoRemovedBrandCart(productTokensInCart)
    }

    @Test
    @RunJobs
    fun `can fetch unmodified brand carts with brand carts that had items removed`() {
        val productTokensInCart = getAndAddProductTokens()
        val secondBrand = testSetupHelper.createBrand()
        val secondBrandProductTokensInCart = getAndAddProductTokens(secondBrand)

        testSetupHelper.updateProduct(secondBrandProductTokensInCart.last()) { event -> event.copy(lifecycleState = UNPUBLISHED) }

        taskRunner.runTask<AutoResolutionTask>()

        with(retailer.getCart(brandTokens = listOf(brand.token, secondBrand.token))) {
            val brandCartsByToken = brandCarts.associateBy { it.brandToken }
            assertThat(brandCartsByToken.getValue(brand.token.id).cartItems.values.map { it.productToken })
                .containsExactlyInAnyOrderElementsOf(productTokensInCart.map { it.id })

            assertThat(brandCartsByToken.getValue(secondBrand.token.id).cartItems.values.map { it.productToken })
                .containsExactlyInAnyOrderElementsOf(secondBrandProductTokensInCart.take(2).map { it.id })

            val removedCartItem = brandCartsByToken.getValue(secondBrand.token.id).removedCartItems.values.single()
            assertThat(removedCartItem.productToken).isEqualTo(secondBrandProductTokensInCart.last().id)
            assertThat(removedCartItem.itemUpdates.single().message).isEqualTo("No longer available")
        }
    }

    @Test
    @RunJobs
    fun `can fetch a removed display item`() {
        val originalDisplayMinimum = moneyOf(10_00, USD)
        val productTokens = getAndAddProductTokens {
            setUnitMultiplier(1L)
            setPricesByWholesale(5_00L)
        }
        val displayProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(2_00L)
            .build(brand)
        testSetupHelper.updateProduct(displayProduct.token) { event ->
            event.copy(
                state = Product.State.DELETED,
                lifecycleState = Product.LifecycleState.SOFT_DELETED,
                merchandisingType = Product.MerchandisingType.DISPLAY,
            )
        }

        val displayProductPromo = testSetupHelper.createProductBasedCollectionDisplayPromoEvent(
            displayProductToken = displayProduct.token,
            minOrderAmount = originalDisplayMinimum,
        )
        val productBasedCollection = testSetupHelper.createProductBasedCollection(
            brandToken = brand.token,
            items = productTokens.map { productToken ->
                ProductBasedCollectionEvent.ItemV2(
                    token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id,
                    productToken = productToken.id,
                    ordering = null,
                )
            },
            promos = listOf(displayProductPromo),
        )
        retailer.addToCart(displayProduct)

        with(retailer.getCart(brandTokens = listOf(brand.token))) {
            assertThat(getAllCartItems().map { it.productToken!!.toToken<PRODUCT>() })
                .containsExactlyInAnyOrderElementsOf(productTokens + displayProduct.token)
            assertThat(brandCarts.single().total).isEqualToUSD(17_00L) // $15 + $2
        }

        val newDisplayMinimum = moneyOf(100_00L, USD)
        testSetupHelper.updateProductBasedCollection(
            token = productBasedCollection.token,
            updatedPromos = listOf(displayProductPromo.copy(minOrderAmount = newDisplayMinimum)),
        )

        // We only run this validation when we validate for an order or update the cart.
        retailer.getOrderCartData(retailer.cartToken, listOf(brand.token))

        taskRunner.runTask<AutoResolutionTask>()
        val formattedMinimum = moneyFormatter.formatWithLocale(CurrencyLocaleKey.USA_ENGLISH, newDisplayMinimum)
        with(retailer.getCart(brandTokens = listOf(brand.token))) {
            assertThat(getAllCartItems().map { it.productToken!!.toToken<PRODUCT>() }).containsExactlyInAnyOrderElementsOf(productTokens)

            val removedDisplayItem = brandCarts.single().removedCartItems.values.single()
            assertThat(removedDisplayItem.productToken!!.toToken<PRODUCT>()).isEqualTo(displayProduct.token)

            val update = removedDisplayItem.itemUpdates.single()
            assertThat(update.message).isEqualTo("Display only available when $formattedMinimum or more from the collection is in cart")
            assertThat(update.resolutionType).isEqualTo(ResolutionType.ITEM_REMOVED.toProtoResolutionType())
        }
    }

    @Test
    @RunJobs
    fun `display item is auto-removed when minimum is increased asynchronously`() {
        val productTokens = getAndAddProductTokens {
            setUnitMultiplier(1L)
            setPricesByWholesale(10_00L)
        }
        val displayProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPricesByWholesale(2_00L)
            .build(brand)
        testSetupHelper.updateProduct(displayProduct.token) { event ->
            event.copy(
                state = Product.State.DELETED,
                lifecycleState = Product.LifecycleState.SOFT_DELETED,
                merchandisingType = Product.MerchandisingType.DISPLAY,
            )
        }

        val displayProductPromo = testSetupHelper.createProductBasedCollectionDisplayPromoEvent(
            displayProductToken = displayProduct.token,
            minOrderAmount = moneyOf(20_00L, USD),
        )
        val productBasedCollection = testSetupHelper.createProductBasedCollection(
            brandToken = brand.token,
            items = productTokens.map { productToken ->
                ProductBasedCollectionEvent.ItemV2(
                    token = Token.generate<PRODUCT_BASED_COLLECTION_ITEM>().id,
                    productToken = productToken.id,
                    ordering = null,
                )
            },
            promos = listOf(displayProductPromo),
        )
        retailer.addToCart(displayProduct)

        val increasedMinimum = moneyOf(50_00L, USD)
        testSetupHelper.updateProductBasedCollection(
            token = productBasedCollection.token,
            updatedPromos = listOf(displayProductPromo.copy(minOrderAmount = increasedMinimum)),
        )

        // The display should be auto-removed without needing to call getOrderCartData or update the cart
        taskRunner.runTask<AutoResolutionTask>()
        val formattedMinimum = moneyFormatter.formatWithLocale(CurrencyLocaleKey.USA_ENGLISH, increasedMinimum)
        with(retailer.getCart(brandTokens = listOf(brand.token))) {
            assertThat(getAllCartItems().map { it.productToken!!.toToken<PRODUCT>() })
                .containsExactlyInAnyOrderElementsOf(productTokens)

            val removedDisplayItem = brandCarts.single().removedCartItems.values.single()
            assertThat(removedDisplayItem.productToken!!.toToken<PRODUCT>()).isEqualTo(displayProduct.token)

            val update = removedDisplayItem.itemUpdates.single()
            assertThat(update.message).isEqualTo("Display only available when $formattedMinimum or more from the collection is in cart")
            assertThat(update.resolutionType).isEqualTo(ResolutionType.ITEM_REMOVED.toProtoResolutionType())
        }
    }

    @Test
    @RunJobs
    fun `can get updates for items removed due to category restrictions`() {
        val taxonomyTypeToken = testSetupHelper.createTaxonomyType(name = "Coffee").token
        val productTokens = getAndAddProductTokens { setTaxonomyTypeToken(taxonomyTypeToken) }

        val restriction = taxonomyRestrictionFixtures.createHardTaxonomyRestrictionRule(USA, taxonomyTypeToken)
        taxonomyRestrictionFixtures.uploadTaxonomyRestrictions(restriction)

        val brandCartToken = retailer.getCart(brandTokens = listOf(brand.token)).brandCarts.single().token!!.toToken<BRAND_CART>()
        // TODO (FD-300275): We should calculate this issue synchronously because we have no way to react to an S3 data provider changing.
        //  That is non-trivial because the synchronous issues assume we don't have product data. This is an unnecessary limitation
        //  with producers. Today, the issue is only calculated when the cart is updated, checked out, or this job runs.
        jobPublisher.publish(ForceRefreshCartJob(retailer.cartToken, brandCartToken))

        taskRunner.runTask<AutoResolutionTask>()
        assertRemovedItemStateAcrossRequests {
            assertThat(map { it.productToken!!.toToken<PRODUCT>() }).containsExactlyInAnyOrderElementsOf(productTokens)

            val updates = flatMap { it.itemUpdates }
            assertThat(updates.mapToSet { it.message }).containsExactly("(Coffee) items are not available in your country")
            assertThat(updates.mapToSet { it.resolutionType }).containsExactly(ResolutionType.ITEM_REMOVED.toProtoResolutionType())
        }
    }

    @Test
    @RunJobs
    fun `can get updates and subscription cta for out of stock products`() {
        val extraProduct = productBuilderProvider.get().build(brand)
        val productTokens = getAndAddProductTokens() + extraProduct.token
        val productOptionTokensByProductToken = retailer.addToCart(extraProduct)
            .getAllCartItems()
            .associate { it.productToken!!.toToken<PRODUCT>() to it.productOptionToken!!.toToken<PRODUCT_OPTION>() }

        // Only single option products are eligible
        testSetupHelper.createProductOption(productToken = productTokens.first())
        for (productToken in productTokens) {
            testSetupHelper.updateProduct(productToken) { event -> event.copy(state = SALES_PAUSED) }
        }
        testSetupHelper.publishBackInStockNotificationEvent(
            userToken = retailer.userToken,
            productOptionToken = productOptionTokensByProductToken.getValue(productTokens[1]),
        )
        testSetupHelper.publishBackInStockNotificationEvent(
            userToken = retailer.userToken,
            productOptionToken = productOptionTokensByProductToken.getValue(productTokens[2]),
            completedAt = clock.currentDateTime().minusDays(2),
        )

        val productTokensSortOrder = productTokens.withIndex().associate { it.value to it.index }
        assertRemovedItemStateAcrossRequests {
            assertThat(map { it.productToken!!.toToken<PRODUCT>() }).containsExactlyInAnyOrderElementsOf(productTokens)

            val updates = flatMap { it.itemUpdates }
            assertThat(updates.mapToSet { it.message }).containsExactly("Out of stock")
            assertThat(updates.mapToSet { it.resolutionType }).containsExactly(ResolutionType.ITEM_REMOVED.toProtoResolutionType())

            val ctasInProductTokenOrder = this.asSequence()
                .sortedBy { productTokensSortOrder.getValue(it.productToken!!.toToken()) }
                .map { it.itemUpdates.single() }
                .map { it.cta }
                .toList()
            assertThat(ctasInProductTokenOrder).containsExactly(
                null,
                SUBSCRIBED_TO_NOTIFICATIONS,
                SUBSCRIBE_TO_NOTIFICATIONS,
                SUBSCRIBE_TO_NOTIFICATIONS,
            )
        }
    }

    @Test
    @RunJobs
    fun `can fetch items of all types that were auto removed online`() {
        settingsMutator.writeSingleValue(SKIP_AUTO_RESOLUTION_ON_CART_FETCHES_XP_261211, false)
        val standardProduct = productBuilderProvider.get().build(brand)
        val openSizingProduct = productBuilderProvider.get()
            .setPerStyleMinOrderQuantity(12L)
            .addProductOptionVariant(variationName = "", variationValue = "L")
            .addProductOptionVariant(variationName = "", variationValue = "S")
            .addProductOptionVariant(variationName = "", variationValue = "M")
            .build(brand)
        val prepackProduct = productBuilderProvider.get()
            .setMinOrderQuantity(1L)
            .addProductOptionVariant(variationName = "Size", variationValue = "L")
            .addProductOptionVariant(variationName = "Size", variationValue = "M")
            .build(brand)
        val prepackToken = prepackTestUtils.makePrePackFrom2OptionProduct(
            product = prepackProduct.productEvent,
            productOption1 = prepackProduct.getOption("L"),
            productOption2 = prepackProduct.getOption("M"),
        ).token

        retailer.addToCart(standardProduct)
        retailer.updateCart(
            openSizingProduct.options.map { option ->
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = option.token.id,
                    quantity = 24L,
                )
            },
        )
        retailer.addPrePackToCart(prePackToken = prepackToken)

        val productTokens = listOf(standardProduct.token, openSizingProduct.token, prepackProduct.token)

        for (productToken in productTokens) {
            testSetupHelper.updateProduct(productToken) { it.copy(lifecycleState = UNPUBLISHED) }
        }

        // We're not running the task, so we'll auto-resolve online
        assertThat(jobPublisher.publishedJobsCount<AutoResolutionJob>()).isEqualTo(0)

        val removedCartItems = retailer.getCart(brandTokens = listOf(brand.token)).brandCarts.single().removedCartItems.values
        assertThat(removedCartItems.mapToSet { it.productToken!!.toToken<PRODUCT>() }).containsExactlyInAnyOrderElementsOf(productTokens)
        assertThat(removedCartItems.flatMap { it.itemUpdates }.mapToSet { it.message }).containsExactly("No longer available")
    }

    @Test
    @RunJobs
    fun `can get auto updated tester price`() {
        val testerProduct = productBuilderProvider.get().setTesterPrice(moneyOf(10_00, USD)).build(brand)
        retailer.addToCart(
            product = testerProduct.productEvent,
            productOption = testerProduct.options.single(),
            quantity = 6L,
            includesTester = true,
        )

        testSetupHelper.updateProduct(testerProduct.token) { event ->
            event.copy(
                testerPrices = listOf(
                    ProductEvent.TesterPrice(version = 1L, country = USA, countryGroup = null, testerPrice = moneyOf(15_00L, USD)),
                ),
            )
        }

        taskRunner.runTask<AutoResolutionTask>()

        assertThat(retailer.getCart(brandTokens = listOf(brand.token)).getSingleCartItem().itemUpdates.single().message)
            .isEqualTo("Price of tester changed from $10.00 to $15.00")
    }

    @Test
    @RunJobs
    fun `can auto resolve the same item for the same issue multiple times`() {
        val product = productBuilderProvider.get().setPricesByWholesale(10_00L).build(brand)
        val productOptionToken = product.options.single().token
        retailer.addToCart(product)

        updatePrice(productOptionToken, 15_00L)
        taskRunner.runTask<AutoResolutionTask>()

        assertThat(retailer.getCart(brandTokens = listOf(brand.token)).getSingleCartItem().itemUpdates.single().message)
            .isEqualTo("Price changed from $10.00 to $15.00")

        updatePrice(productOptionToken, 17_00L)
        clock.advance(AutoResolutionSyncConfig.taskRunDelay.plus(Duration.standardMinutes(1L)))
        taskRunner.runTask<AutoResolutionTask>()

        assertThat(retailer.getCart(brandTokens = listOf(brand.token)).getSingleCartItem().itemUpdates.single().message)
            .isEqualTo("Price changed from $10.00 to $17.00")

        updatePrice(productOptionToken, 10_00L)
        clock.advance(AutoResolutionSyncConfig.taskRunDelay.plus(Duration.standardMinutes(1L)))
        taskRunner.runTask<AutoResolutionTask>()

        // A new issue taking us back to the original price leads to the update being removed
        assertThat(retailer.getCart(brandTokens = listOf(brand.token)).getSingleCartItem().itemUpdates).isEmpty()
    }

    @Test
    @RunJobs
    fun `does not send auto-removed items for side cart requests`() {
        val productTokensInCart = getAndAddProductTokens()
        for (productToken in productTokensInCart.take(2)) {
            testSetupHelper.updateProduct(productToken) { event -> event.copy(lifecycleState = UNPUBLISHED) }
        }

        taskRunner.runTask<AutoResolutionTask>()

        with(retailer.getCart(brandTokens = listOf(brand.token), isSideCart = true).brandCarts.single()) {
            assertThat(cartItems).hasSize(1)
            assertThat(cartItems.values.single().productToken).isEqualTo(productTokensInCart.last().id)
            assertThat(removedCartItems).isEmpty()
        }

        with(retailer.getCart(brandTokens = listOf(brand.token), isSideCart = false).brandCarts.single()) {
            assertThat(cartItems).hasSize(1)
            assertThat(cartItems.values.single().productToken).isEqualTo(productTokensInCart.last().id)
            assertThat(removedCartItems).hasSize(2)
        }
    }

    private fun getAndAddProductTokens(
        brandEvent: BrandEvent = brand,
        additionalSetup: ProductBuilder.() -> ProductBuilder = { this },
    ): List<Token<PRODUCT>> {
        val products = List(3) {
            productBuilderProvider.get().additionalSetup().build(brandEvent)
        }
        retailer.addToCart(*products.toTypedArray())

        return products.map { it.token }
    }

    private fun assertRemovedItemStateAcrossRequests(assertData: Collection<CartItemV2>.() -> Unit) {
        // Sending two requests to verify that fetching cart item updates doesn't rely on data only present during online auto-resolution
        repeat(2) {
            retailer.getCart(brandTokens = listOf(brand.token)).brandCarts.single().removedCartItems.values.assertData()
        }
    }

    private fun updatePrice(productOptionToken: Token<PRODUCT_OPTION>, wholesaleCents: Long) {
        testSetupHelper.updateProductOption(productOptionToken) { event ->
            event.copy(
                prices = listOf(
                    ProductOption.Price(
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                        wholesalePrice = moneyOf(wholesaleCents, USD),
                        retailPrice = moneyOf(wholesaleCents * 2, USD),
                    ),
                ),
            )
        }
    }

    private fun assertAutoRemovedBrandCart(expectedProductTokens: List<Token<PRODUCT>>) {
        assertThat(retailer.getBrandCarts().brandCarts).isNotEmpty()
        with(retailer.getCart(brandTokens = listOf(brand.token)).brandCarts.single()) {
            assertThat(cartItems).isEmpty()

            assertThat(removedCartItems).hasSize(3)
            assertThat(removedCartItems.values.map { it.productToken })
                .containsExactlyInAnyOrderElementsOf(expectedProductTokens.map { it.id })
            assertThat(removedCartItems.values.flatMap { it.itemUpdates }.mapToSet { it.message }).containsExactly("No longer available")
        }
    }
}
