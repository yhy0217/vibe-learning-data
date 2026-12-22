package com.faire.carts.actions

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.getAllCartItemIssues
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.getSingleRemovedCartItem
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.proto.ValidateCartItemsForOrderRequest
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.BrandBuilder
import com.faire.carts.test.ProductBuilder
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.proto.carts.BrandCartV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.Order
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class ValidateCartItemsForOrderActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var validateCartItemsForOrderAction: ValidateCartItemsForOrderAction

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Test
    fun `cart items for order - order succeeds`() {
        val brand1 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)
        val brand2 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 50_00L)

        val product1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        val productOption1 = testSetupHelper.createProductOption(product1.token)

        val product2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val productOption2 = testSetupHelper.createProductOption(product2.token)

        val retailerUser = retailerUserTesterFactory.create()

        retailerUser.addToCart(product1, productOption1, 6)
        retailerUser.addToCart(product2, productOption2, 6)
        val cartResponse = retailerUser.getCart(brandTokens = listOf(brand1.token, brand2.token))
        assertThat(cartResponse.brandCarts[0].state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        assertThat(cartResponse.brandCarts[1].state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken1 = cartResponse.brandCarts[0].cartItems.keys.first()
        val cartItemToken2 = cartResponse.brandCarts[1].cartItems.keys.first()

        val validateCartItemsForOrderResponse = retailerUser.validateCartItemsForOrder(
            retailerUser.cartToken.id,
            listOf(cartItemToken1, cartItemToken2),
        )

        assertThat(validateCartItemsForOrderResponse.failureReason).isNull()

        val cartItems = retailerUser.getCart(brandTokens = listOf(brand1.token, brand2.token)).getAllCartItems()
        assertThat(cartItems.flatMap { it.issues }).isEmpty()
    }

    @Test
    @RunJobs
    fun `min order quantity is not matched - order fails`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)

        val product = testSetupHelper.publishProduct(brandToken = brand.token, minOrderQuantity = 2L)
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(product, productOption, 4)
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        testSetupHelper.updateProduct(product.token) { it.copy(minOrderQuantity = 9L) }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(retailerUser.cartToken.id, listOf(cartItemToken))

        assertThat(validateOrderResponse.failureReason!!)
            .isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)

        taskRunner.runTask<AutoResolutionTask>()
        val cartItem = retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleCartItem()
        assertThat(cartItem.itemUpdates.single().reason).isEqualTo(CartItemIssue.Reason.INVALID_MOQ)
    }

    @Test
    @RunJobs
    fun `required customization not fulfilled - order fails`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            perStyleMinOrderQuantity = 6L,
            customizations = listOf(
                ProductEvent.Customization(
                    token = Token.generate(),
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 6L,
                    active = true,
                    additionalCharges = listOf(),
                ),
            ),
        )
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(product, productOption, 8L)
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        val customization = ProductEvent.Customization(
            token = Token.generate(),
            type = CustomizationType.TEXT,
            required = true,
            minOrderQuantity = 6L,
            active = true,
            additionalCharges = listOf(),
        )
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(customizations = listOf(customization))
        }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            cartToken = retailerUser.cartToken.id,
            itemTokens = listOf(cartItemToken),
            brandTokens = listOf(brand.token),
        )

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)

        taskRunner.runTask<AutoResolutionTask>()
        val removedCartItem = retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleRemovedCartItem()
        assertThat(removedCartItem.itemUpdates.single().reason).isEqualTo(CartItemIssue.Reason.MISSING_CUSTOMIZATION)
    }

    @Test
    @RunJobs
    fun `per style moq higher than selected - order fails`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            perStyleMinOrderQuantity = 6L,
            minOrderQuantity = 6L,
        )
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(product, productOption, 8L)
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        testSetupHelper.updateProduct(product.token) { it.copy(perStyleMinOrderQuantity = 12L) }
        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            cartToken = retailerUser.cartToken.id,
            itemTokens = listOf(cartItemToken),
            brandTokens = listOf(brand.token),
        )

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)

        taskRunner.runTask<AutoResolutionTask>()
        val removedCartItem = retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleRemovedCartItem()
        assertThat(removedCartItem.itemUpdates.single().reason).isEqualTo(CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING)
    }

    @Test
    @RunJobs
    fun `order below moq not allowed on mobile - order fails`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            minOrderQuantity = 6L,
        )
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(product, productOption, 8L)
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(minOrderQuantity = 12L)
        }

        actionScopedRequestInformationProvider.asMobileClient {
            val validateCartItemsForOrderResponse = retailerUser.validateCartItemsForOrder(
                retailerUser.cartToken.id,
                listOf(cartItemToken),
            )

            assertThat(validateCartItemsForOrderResponse.failureReason!!)
                .isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
            assertThat(validateCartItemsForOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)

            taskRunner.runTask<AutoResolutionTask>()
            val cartItem = retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleCartItem()
            assertThat(cartItem.itemUpdates.single().reason).isEqualTo(CartItemIssue.Reason.INVALID_MOQ)
        }
    }

    @Test
    fun `inactive brand - order fails`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(product, productOption, 8L)
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        testSetupHelper.updateBrand(brand.token) { it.copy(active = false) }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(retailerUser.cartToken.id, listOf(cartItemToken))

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
    }

    @Test
    @RunJobs
    fun `tester price changed - order fails`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val testerPrice = ProductEvent.TesterPrice(
            version = 1L,
            country = Country.USA,
            countryGroup = null,
            testerPrice = moneyOf(5_00L, CurrencyUnit.USD),
        )
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            testerPrices = listOf(
                testerPrice,
            ),
        )
        val productOption = testSetupHelper.createProductOption(
            product.token,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
                    retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
                ),
            ),
        )

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(
            product = product,
            productOption = productOption,
            quantity = 6L,
            includesTester = true,
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(testerPrices = listOf(testerPrice.copy(testerPrice = moneyOf(2_00L, CurrencyUnit.USD))))
        }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            cartToken = retailerUser.cartToken.id,
            itemTokens = listOf(cartItemToken),
            brandTokens = listOf(brand.token),
        )

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
        assertThat(validateOrderResponse.failureMessageKey).isEqualTo("order_failure.stale_item_prices")

        taskRunner.runTask<AutoResolutionTask>()
        val cartItem = retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleCartItem()
        assertThat(cartItem.itemUpdates.single().reason).isEqualTo(CartItemIssue.Reason.TESTER_WITH_STALE_PRICE)
    }

    @Test
    @RunJobs
    fun `quantity below unit multiplier - order fails`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            unitMultiplier = 1L,
        )
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(
            product = product,
            productOption = productOption,
            quantity = 5L,
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        // Change unit multiplier to 6 after adding to cart, making quantity 5 invalid
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(unitMultiplier = 6L)
        }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            cartToken = retailerUser.cartToken.id,
            itemTokens = listOf(cartItemToken),
            brandTokens = listOf(brand.token),
        )

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
        assertThat(validateOrderResponse.failureMessageKey).isNull()

        taskRunner.runTask<AutoResolutionTask>()
        val cartItem = retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleCartItem()
        assertThat(cartItem.itemUpdates.map { it.reason }).contains(CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER)
    }

    @Test
    @RunJobs
    fun `quantity above but not a unit multiplier - order fails`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            unitMultiplier = 1L,
        )
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(
            product = product,
            productOption = productOption,
            quantity = 7L,
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        // Change unit multiplier to 6 after adding to cart, making quantity 7 invalid
        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(unitMultiplier = 6L)
        }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            cartToken = retailerUser.cartToken.id,
            itemTokens = listOf(cartItemToken),
            brandTokens = listOf(brand.token),
        )

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
        assertThat(validateOrderResponse.failureMessageKey).isNull()

        taskRunner.runTask<AutoResolutionTask>()
        val cartItem = retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleCartItem()
        assertThat(cartItem.itemUpdates.map { it.reason }).contains(CartItemIssue.Reason.INVALID_UNIT_MULTIPLIER)
    }

    @Test
    fun `explicitly requested soft-deleted product option fails validation`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(
            product = product,
            productOption = productOption,
            quantity = 6L,
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.SOFT_DELETED)
        }

        val orderResponse = retailerUser.inSession {
            validateCartItemsForOrderAction.ValidateCartItemsForOrder(
                request = ValidateCartItemsForOrderRequest(
                    token = retailerUser.cartToken.id,
                    itemTokens = listOf(cartItemToken),
                ),
            )
        }

        assertThat(orderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(orderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
    }

    @Test
    fun `inactive product - order fails`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(
            product = product,
            productOption = productOption,
            quantity = 6L,
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        testSetupHelper.updateProduct(product.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(retailerUser.cartToken.id, listOf(cartItemToken))

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
    }

    @Test
    fun `retailer in blocked region - order fails`() {
        val brand = testSetupHelper.createBrand(
            firstOrderMinimumAmountCents = 500L,
            restrictedGeoConstraints = listOf(GeoConstraint(country = Country.GBR.iso3166alpha3)),
        )
        val product = testSetupHelper.publishProduct(brandToken = brand.token)
        val productOption = testSetupHelper.createProductOption(product.token)

        val retailerUser = retailerUserTesterFactory.create(country = Country.USA)
        val updateCartResponse = retailerUser.addToCart(
            product = product,
            productOption = productOption,
            quantity = 6L,
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        retailerUser.setRetailerAddress(AddressFixtures.UK_ADDRESS)

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(retailerUser.cartToken.id, listOf(cartItemToken))

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
    }

    @Test
    fun `non-required customization moq takes precedence over product moq - order succeeds`() {
        val brand = brandBuilderProvider.get().setFirstOrderMinimumAmountCents(0L).build()
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(10L)
            .addProductOptionVariant("size", "small")
            .addProductOptionVariant("size", "large")
            .setPrices(
                listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(40_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    ),
                ),
            )
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 8L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(5, CurrencyUnit.USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        val productCustomization = product.customizations.single()

        val retailerUser = retailerUserTesterFactory.create()
        val itemCustomization = listOf(
            ItemCustomization(
                productCustomizationToken = productCustomization.token.id,
                type = productCustomization.type,
                value_ = "Custom customization",
            ),
        )
        val updateCartResponse = retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.first().token.id,
                    customizations = itemCustomization,
                    quantity = 4L,
                ),
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.last().token.id,
                    customizations = itemCustomization,
                    quantity = 4L,
                ),
            ),
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)

        val cartItem = updateCartResponse.getSingleCartItem()
        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            cartToken = retailerUser.cartToken.id,
            itemTokens = listOf(cartItem.token!!) + cartItem.associatedCartItemTokens,
        )

        assertThat(validateOrderResponse.failureReason).isNull()
    }

    @Test
    @RunJobs
    fun `required customization uses product per-style moq - stale item surfaces recoverable issue`() {
        autoResolutionTaskConfigWriter.createSyncConfig()
        val brand = brandBuilderProvider.get().setFirstOrderMinimumAmountCents(0L).build()
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(6L)
            .addProductOptionVariant("size", "small")
            .addProductOptionVariant("size", "large")
            .setPrices(
                listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(40_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    ),
                ),
            )
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    required = true,
                    minOrderQuantity = 0L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(5, CurrencyUnit.USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        val productCustomization = product.customizations.single()

        val retailerUser = retailerUserTesterFactory.create()
        val itemCustomization = ItemCustomization(
            productCustomizationToken = productCustomization.token.id,
            type = productCustomization.type,
            value_ = "Custom customization",
        )
        val updateCartResponse = retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.first().token.id,
                    customizations = listOf(itemCustomization),
                    quantity = 8L,
                ),
            ),
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)

        testSetupHelper.updateProduct(product.token) { it.copy(perStyleMinOrderQuantity = 12L) }

        val cartItem = updateCartResponse.getSingleCartItem()
        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            cartToken = retailerUser.cartToken.id,
            itemTokens = listOf(cartItem.token!!) + cartItem.associatedCartItemTokens,
            brandTokens = listOf(brand.token),
        )

        assertThat(validateOrderResponse.failureReason).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)

        taskRunner.runTask<AutoResolutionTask>()
        val removedCartItem = retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleRemovedCartItem()
        assertThat(removedCartItem.itemUpdates.single().reason).isEqualTo(CartItemIssue.Reason.INVALID_MOQ_OPEN_SIZING)
    }

    @Test
    fun `required customization meeting product per-style moq - order succeeds`() {
        val brand = brandBuilderProvider.get().setFirstOrderMinimumAmountCents(0L).build()
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(10L)
            .addProductOptionVariant("size", "small")
            .addProductOptionVariant("size", "large")
            .setPrices(
                listOf(
                    ProductOption.Price(
                        wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
                        retailPrice = moneyOf(40_00L, CurrencyUnit.USD),
                        geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                    ),
                ),
            )
            .addProductCustomization(
                ProductCustomization(
                    type = CustomizationType.TEXT,
                    required = true,
                    minOrderQuantity = 0L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(
                            geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                            additionalCharge = moneyOf(5, CurrencyUnit.USD),
                        ),
                    ),
                ),
            )
            .build(brand)
        val productCustomization = product.customizations.single()

        val retailerUser = retailerUserTesterFactory.create()
        val itemCustomization = ItemCustomization(
            productCustomizationToken = productCustomization.token.id,
            type = productCustomization.type,
            value_ = "Custom customization",
        )
        val updateCartResponse = retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.first().token.id,
                    customizations = listOf(itemCustomization),
                    quantity = 10L,
                ),
            ),
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)

        val cartItem = updateCartResponse.getSingleCartItem()
        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            cartToken = retailerUser.cartToken.id,
            itemTokens = listOf(cartItem.token!!) + cartItem.associatedCartItemTokens,
        )

        assertThat(validateOrderResponse.failureReason).isNull()
    }

    @Test
    fun `custom product with active brand - order succeeds`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            merchandisingType = Product.MerchandisingType.CUSTOM,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
            state = Product.State.DELETED,
        )
        // Set custom flag to true so the product can be added to cart despite being deleted
        val updatedProduct = testSetupHelper.updateProduct(product.token) { event ->
            event.copy(custom = true)
        }
        val productOption = testSetupHelper.createProductOption(updatedProduct.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(
            product = product,
            productOption = productOption,
            quantity = 6L,
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(retailerUser.cartToken.id, listOf(cartItemToken))

        // Custom products should not fail validation even when in SOFT_DELETED state
        assertThat(validateOrderResponse.failureReason).isNull()
        assertThat(validateOrderResponse.failedBrandTokens).isEmpty()

        val cartItem = retailerUser.getCart(brandTokens = listOf(brand.token)).getSingleCartItem()
        assertThat(cartItem.issues).isEmpty()
    }

    @Test
    fun `custom product with inactive brand - order fails`() {
        val brand = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 500L)
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            merchandisingType = Product.MerchandisingType.CUSTOM,
            lifecycleState = Product.LifecycleState.SOFT_DELETED,
            state = Product.State.DELETED,
        )
        // Set custom flag to true so the product can be added to cart despite being deleted
        val updatedProduct = testSetupHelper.updateProduct(product.token) { event ->
            event.copy(custom = true)
        }
        val productOption = testSetupHelper.createProductOption(updatedProduct.token)

        val retailerUser = retailerUserTesterFactory.create()
        val updateCartResponse = retailerUser.addToCart(
            product = product,
            productOption = productOption,
            quantity = 6L,
        )
        assertThat(updateCartResponse.brandCarts.single().state).isEqualTo(BrandCartV2.State.READY_FOR_CHECKOUT)
        val cartItemToken = updateCartResponse.brandCarts.single().cartItems.keys.first()

        // Deactivate the brand
        testSetupHelper.updateBrand(brand.token) { it.copy(active = false) }

        val validateOrderResponse = retailerUser.validateCartItemsForOrder(retailerUser.cartToken.id, listOf(cartItemToken))

        assertThat(validateOrderResponse.failureReason!!).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse.failedBrandTokens.single()).isEqualTo(brand.token.id)
    }

    @Test
    @RunJobs
    fun `order fails if retailer tries to immediately checkout a stale brand cart`() {
        val retailerUser = retailerUserTesterFactory.create()

        val brand1 = testSetupHelper.createBrand()
        val p1 = testSetupHelper.publishProduct(brandToken = brand1.token)
        val p1po1 = testSetupHelper.createProductOption(productToken = p1.token)

        val brand2 = testSetupHelper.createBrand()
        val p2 = testSetupHelper.publishProduct(brandToken = brand2.token)
        val p2po1 = testSetupHelper.createProductOption(productToken = p2.token)

        val cartItemToken1 = retailerUser.addToCart(p1, p1po1).getSingleCartItem().token!!
        val cartItemToken2 = retailerUser.addToCart(p2, p2po1).getSingleCartItem().token!!

        assertThat(retailerUser.getCart(brandTokens = listOf(brand1.token, brand2.token)).getAllCartItemIssues()).isEmpty()
        clock.advanceMonths(6)

        // Move product to draft state with unit multiplier set to 0
        testSetupHelper.updateProduct(p2.token) { event ->
            event.copy(lifecycleState = Product.LifecycleState.DRAFT, unitMultiplier = 0L)
        }

        // issues have not been recalculated
        assertThat(retailerUser.getCart(brandTokens = listOf(brand1.token, brand2.token)).getAllCartItemIssues()).isEmpty()

        // order does not fail since brand1 has not issues
        val validateOrderResponse = retailerUser.validateCartItemsForOrder(
            cartToken = retailerUser.cartToken.id,
            itemTokens = listOf(cartItemToken1),
            brandTokens = listOf(brand1.token),
        )
        assertThat(validateOrderResponse.failureReason).isNull()
        assertThat(validateOrderResponse.failedBrandTokens).isEmpty()

        // order fails since we force refresh issues for brand2
        val validateOrderResponse2 = retailerUser.validateCartItemsForOrder(
            cartToken = retailerUser.cartToken.id,
            itemTokens = listOf(cartItemToken2),
            brandTokens = listOf(brand2.token),
        )
        assertThat(validateOrderResponse2.failureReason).isEqualTo(Order.FailureReason.CART_CONTAINS_STALE_ITEMS)
        assertThat(validateOrderResponse2.failedBrandTokens).containsExactly(brand2.token.id)
    }
}
