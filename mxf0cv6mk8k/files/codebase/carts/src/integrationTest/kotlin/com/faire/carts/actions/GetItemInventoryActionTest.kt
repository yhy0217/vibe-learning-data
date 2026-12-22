package com.faire.carts.actions

import com.faire.address.Country
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.api.isNotFound
import com.faire.api.isUnauthorized
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.issues.auto_resolution.AutoResolutionTask
import com.faire.carts.issues.auto_resolution.TestAutoResolutionTaskConfigWriter
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.retailers.toCartItemForUpdate
import com.faire.carts.singleAddedItemToken
import com.faire.catalogs.prepack.ProductCollectionEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.VariationFields
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.ItemInventoryResponse
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetItemInventoryActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var autoResolutionTaskConfigWriter: TestAutoResolutionTaskConfigWriter

    @Test
    fun `cart access is checked properly`() {
        val retailerUserTester1 = retailerUserTesterFactory.create()
        val retailerUserTester2 = retailerUserTesterFactory.create()
        val cartToken2 = retailerUserTester2.cartToken

        assertThatThrownBy {
            retailerUserTester1.getItemInventory("c_does_not_exist".toToken())
        }.isNotFound()

        assertThatThrownBy {
            retailerUserTester1.getItemInventory(cartToken2)
        }.isUnauthorized()
    }

    @Test
    fun `retailers can fetch inventory items and product cart items for a single product`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val testerPrice = moneyOf(1_00, CurrencyUnit.USD)
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            testerPrices = listOf(
                ProductEvent.TesterPrice(
                    version = 0,
                    country = Country.USA,
                    countryGroup = null,
                    testerPrice = testerPrice,
                ),
            ),
            customizations = listOf(
                ProductEvent.Customization(
                    token = Token.generate(),
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 1L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(0, CurrencyUnit.USD)),
                    ),
                    active = true,
                ),
            ),
        )

        val productOption1 = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields("", "small"),
            ),
        )
        val productOption2 = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields("", "large"),
            ),
        )

        val cartToken = retailerUserTester.cartToken
        with(retailerUserTester.getItemInventory(cartToken)) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(cartItemTokenToInventoryItem).isEmpty()
            assertThat(totalBrandsInCartFormatted).isEqualTo("0")
        }

        // Add a single product
        val cartItemToken1 = retailerUserTester.addToCart(
            product,
            productOption1,
            product.unitMultiplier,
            includesTester = false,
        ).singleAddedItemToken().id

        with(retailerUserTester.getItemInventory(cartToken)) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(cartItemTokenToInventoryItem).containsOnlyKeys(cartItemToken1)
            assertThat(totalBrandsInCartFormatted).isEqualTo("1")

            val inventoryItem = cartItemTokenToInventoryItem.getValue(cartItemToken1)
            assertThat(inventoryItem.productToken).isEqualTo(product.token.id)
            assertThat(inventoryItem.productOptionToken).isEqualTo(productOption1.token.id)
            assertThat(inventoryItem.customizations).isEmpty()
            assertThat(inventoryItem.includesTester).isFalse()
            assertThat(inventoryItem.quantity).isEqualTo(product.unitMultiplier)
            assertThat(inventoryItem.aggregateQuantity).isEqualTo(product.unitMultiplier)
        }

        // Update product to have tester.
        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = listOf(
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = cartItemToken1,
                        includesTester = true,
                        testerPrice = moneyOf(testerPrice.amountCents!!, CurrencyUnit.USD),
                        quantity = product.unitMultiplier,
                    ),
                ),
            ),
        )

        with(retailerUserTester.getItemInventory(cartToken)) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(cartItemTokenToInventoryItem).containsOnlyKeys(cartItemToken1)
            assertThat(totalBrandsInCartFormatted).isEqualTo("1")

            val inventoryItem = cartItemTokenToInventoryItem.getValue(cartItemToken1)
            assertThat(inventoryItem.productToken).isEqualTo(product.token.id)
            assertThat(inventoryItem.productOptionToken).isEqualTo(productOption1.token.id)
            assertThat(inventoryItem.customizations).isEmpty()
            assertThat(inventoryItem.includesTester).isTrue()
            assertThat(inventoryItem.quantity).isEqualTo(product.unitMultiplier)
            assertThat(inventoryItem.aggregateQuantity).isEqualTo(product.unitMultiplier)
        }

        // Add customized version of the product
        val cartItemToken2 = retailerUserTester.addToCart(
            product,
            productOption2,
            product.unitMultiplier,
            customizations = listOf(
                ItemCustomization(
                    productCustomizationToken = product.customizations.single().token.id,
                    type = CustomizationType.TEXT,
                    value_ = "Cart Customization",
                    additionalCharge = moneyOf(5_00L, CurrencyUnit.USD),
                ),
            ),
            includesTester = false,
        ).singleAddedItemToken().id

        with(retailerUserTester.getItemInventory(cartToken)) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(cartItemTokenToInventoryItem)
                .containsOnlyKeys(cartItemToken1, cartItemToken2)
            assertThat(totalBrandsInCartFormatted).isEqualTo("1")

            val inventoryItem1 = cartItemTokenToInventoryItem.getValue(cartItemToken1)
            assertThat(inventoryItem1.productToken).isEqualTo(product.token.id)
            assertThat(inventoryItem1.productOptionToken).isEqualTo(productOption1.token.id)
            assertThat(inventoryItem1.customizations).isEmpty()
            assertThat(inventoryItem1.includesTester).isTrue()
            assertThat(inventoryItem1.quantity).isEqualTo(product.unitMultiplier)
            assertThat(inventoryItem1.aggregateQuantity).isEqualTo(product.unitMultiplier)

            val inventoryItem2 = cartItemTokenToInventoryItem.getValue(cartItemToken2)
            assertThat(inventoryItem2.productToken).isEqualTo(product.token.id)
            assertThat(inventoryItem2.productOptionToken).isEqualTo(productOption2.token.id)
            assertThat(inventoryItem2.customizations.single().type).isEqualTo(CustomizationType.TEXT)
            assertThat(inventoryItem2.includesTester).isFalse()
            assertThat(inventoryItem2.quantity).isEqualTo(product.unitMultiplier)
            assertThat(inventoryItem2.aggregateQuantity).isEqualTo(product.unitMultiplier)
        }
    }

    @Test
    fun `retailers can fetch item inventory and product cart items for a prepack product`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val (product, productOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "small", type = ProductVariationType.SIZE),
                ProductVariation("size", "large", type = ProductVariationType.SIZE),
            ),
        )

        val prepack = prePackTestUtils.makePrePackFrom2OptionProduct(product, productOptions[0], productOptions[1])
        retailerUserTester.addPrePackToCart(prepack.token)

        val cartToken = retailerUserTester.cartToken
        with(retailerUserTester.getItemInventory(cartToken)) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(totalBrandsInCartFormatted).isEqualTo("1")

            val inventoryItem = cartItemTokenToInventoryItem.toList().single().second
            assertThat(inventoryItem.productToken).isEqualTo(product.token.id)
            assertThat(inventoryItem.productOptionToken).isEqualTo(prepack.token.id)
            assertThat(inventoryItem.customizations).isEmpty()
            assertThat(inventoryItem.includesTester).isFalse()
            assertThat(inventoryItem.quantity).isEqualTo(1)
            assertThat(inventoryItem.aggregateQuantity).isEqualTo(4)
        }

        with(retailerUserTester.getCart(cartToken)) {
            assertThat(brandCarts).hasSize(1)
            assertThat(brandCarts.single().cartItems.values.single().type).isEqualTo(CartItemV2.Type.PREPACK)
        }
    }

    @Test
    fun `retailers can fetch item inventory for prepack with single deleted prepack item`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val (product, productOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand.token,
            variations = listOf(
                ProductVariation("size", "small", type = ProductVariationType.SIZE),
            ),
        )

        val productOption = productOptions.single()
        val prepackItemToken = Token.generate<TokenType.PREPACK_ITEM>()
        val prepack = testSetupHelper.createProductCollection(
            token = Token.generate(),
            brandToken = brand.token,
            description = "1; small",
            prepackItems = listOf(
                ProductCollectionEvent.Item(
                    token = prepackItemToken,
                    productOptionToken = productOption.token,
                    productToken = product.token,
                    quantity = 2L,
                ),
            ),
        )
        testSetupHelper.updateProductOption(productOption.token) { it.copy(soldInPrePacks = true) }

        retailerUserTester.addPrePackToCart(prepack.token)

        // Delete the single prepack item product option
        testSetupHelper.updateProductOption(productOption.token) { event ->
            event.copy(lifecycleState = SOFT_DELETED)
        }

        val cartToken = retailerUserTester.cartToken

        // Verify the response is still returned correctly after the product option is deleted
        with(retailerUserTester.getItemInventory(cartToken)) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(totalBrandsInCartFormatted).isEqualTo("1")
            assertThat(cartItemTokenToInventoryItem).hasSize(1)

            val inventoryItem = cartItemTokenToInventoryItem.toList().single().second
            assertThat(inventoryItem.productToken).isEqualTo(product.token.id)
            assertThat(inventoryItem.productOptionToken).isEqualTo(prepack.token.id)
            // When the product option from the prepack item is deleted, the quantity calculation falls back to dividing by 1
            assertThat(inventoryItem.quantity).isEqualTo(2)
            assertThat(inventoryItem.aggregateQuantity).isEqualTo(2)
        }
    }

    @Test
    fun `retailers can fetch item inventory and product cart items for an open-sizing product`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val testerPrice = moneyOf(1_00, CurrencyUnit.USD)
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
            perStyleMinOrderQuantity = 12L,
            testerPrices = listOf(
                ProductEvent.TesterPrice(
                    version = 0,
                    country = Country.USA,
                    countryGroup = null,
                    testerPrice = testerPrice,
                ),
            ),
            customizations = listOf(
                ProductEvent.Customization(
                    token = Token.generate(),
                    type = CustomizationType.TEXT,
                    required = false,
                    minOrderQuantity = 16L,
                    additionalCharges = listOf(
                        ProductCustomizationAdditionalCharge(USA_GEOCONSTRAINT, moneyOf(0, CurrencyUnit.USD)),
                    ),
                    active = true,
                ),
            ),
        )
        val productOption1 = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields("", "small"),
            ),
            hasTesters = true,
        )
        val productOption2 = testSetupHelper.createProductOption(
            productToken = product.token,
            variationFieldsByLocale = mapOf(
                LocaleKey.ENGLISH to VariationFields("", "large"),
            ),
            hasTesters = true,
        )

        // Add a single open-sizing product
        retailerUserTester.addToCart(
            product,
            productOption1,
            quantity = 12L,
        )
        retailerUserTester.addToCart(
            product,
            productOption2,
            quantity = 14L,
        )

        val cartToken = retailerUserTester.cartToken
        val cart = retailerUserTester.getCart(cartToken)
        with(cart) {
            for (cartItem in brandCarts.single().cartItems.values) {
                assertThat(cartItem.type).isEqualTo(CartItemV2.Type.OPEN_SIZING)
            }
        }

        val cartItemTokens = cart.brandCarts.single().cartItems.keys.map { it.toToken<CART_ITEM>() }
        var inventoryResponse = retailerUserTester.getItemInventory(cartToken)
        validateOpenSizingInventoryItems(cartToken, inventoryResponse)

        // Update open-sizing product with customization. The line's identity has to come with the customizations:
        // naming the line by token alone means "leave its customizations as they are".
        for (cartItem in cart.brandCarts.single().cartItems.values) {
            retailerUserTester.updateCart(
                UpdateCartRequestV2(
                    items = listOf(
                        cartItem.toCartItemForUpdate().copy(
                            quantity = 18L,
                            customizations = listOf(
                                ItemCustomization(
                                    productCustomizationToken = product.customizations.single().token.id,
                                    type = CustomizationType.TEXT,
                                    value_ = "open sizing customization",
                                    additionalCharge = moneyOf(5_00, CurrencyUnit.USD),
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }
        inventoryResponse = retailerUserTester.getItemInventory(cartToken)
        validateOpenSizingInventoryItems(cartToken, inventoryResponse)

        // Update customized cart items with tester
        retailerUserTester.updateCart(
            UpdateCartRequestV2(
                items = cartItemTokens.map { token ->
                    UpdateCartRequestV2.CartItemForUpdate(
                        token = token.id,
                        includesTester = true,
                        quantity = 18L,
                    )
                },
            ),
        )

        inventoryResponse = retailerUserTester.getItemInventory(cartToken)
        validateOpenSizingInventoryItems(cartToken, inventoryResponse)
    }

    @Test
    fun `fetching item inventory by providing brand tokens filters inventory items by brand tokens properly`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brand3 = testSetupHelper.createBrand()
        val brand4 = testSetupHelper.createBrand()
        val brand1Product = testSetupHelper.publishProduct(
            brandToken = brand1.token,
        )
        val brand2Product = testSetupHelper.publishProduct(
            brandToken = brand2.token,
        )
        val brand3Product = testSetupHelper.publishProduct(
            brandToken = brand3.token,
        )

        val brand1ProductOption = testSetupHelper.createProductOption(brand1Product.token)
        val brand2ProductOption = testSetupHelper.createProductOption(brand2Product.token)
        val brand3ProductOption = testSetupHelper.createProductOption(brand3Product.token)

        val cartToken = retailerUserTester.cartToken

        val cartItemToken1 = retailerUserTester.addToCart(brand1Product, brand1ProductOption)
            .singleAddedItemToken().id
        val cartItemToken2 = retailerUserTester.addToCart(brand2Product, brand2ProductOption)
            .singleAddedItemToken().id
        val cartItemToken3 = retailerUserTester.addToCart(brand3Product, brand3ProductOption)
            .singleAddedItemToken().id

        with(retailerUserTester.getItemInventory(cartToken)) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(cartItemTokenToInventoryItem).containsOnlyKeys(cartItemToken1, cartItemToken2, cartItemToken3)
            assertThat(totalBrandsInCartFormatted).isEqualTo("3")
        }

        with(retailerUserTester.getItemInventory(cartToken, listOf(brand1.token, brand2.token))) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(cartItemTokenToInventoryItem).containsOnlyKeys(cartItemToken1, cartItemToken2)
            assertThat(totalBrandsInCartFormatted).isEqualTo("3")
        }

        with(retailerUserTester.getItemInventory(cartToken, listOf(brand4.token))) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(cartItemTokenToInventoryItem).isEmpty()
            assertThat(totalBrandsInCartFormatted).isEqualTo("3")
        }

        // We should only consider brand carts and items that have positive quantity
        retailerUserTester.removeFromCart(cartItemToken1.toToken())
        with(retailerUserTester.getItemInventory(cartToken)) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(cartItemTokenToInventoryItem).containsOnlyKeys(cartItemToken2, cartItemToken3)
            assertThat(totalBrandsInCartFormatted).isEqualTo("2")
        }
    }

    @Test
    @RunJobs
    fun `total brand carts in cart considers auto removed brand carts`() {
        val retailerUserTester = retailerUserTesterFactory.create()
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.publishProduct(
            brandToken = brand.token,
        )
        val productOption = testSetupHelper.createProductOption(product.token)
        val cartToken = retailerUserTester.cartToken

        retailerUserTester.addToCart(product, productOption)

        testSetupHelper.updateProduct(product.token) { event -> event.copy(lifecycleState = UNPUBLISHED) }

        autoResolutionTaskConfigWriter.createSyncConfig()
        taskRunner.runTask<AutoResolutionTask>()

        with(retailerUserTester.getItemInventory(cartToken)) {
            assertThat(this.cartToken).isEqualTo(cartToken.id)
            assertThat(cartItemTokenToInventoryItem).isEmpty()
            assertThat(totalBrandsInCartFormatted).isEqualTo("1")
        }
    }

    private fun validateOpenSizingInventoryItems(
        cartToken: Token<CART>,
        inventoryResponse: ItemInventoryResponse,
    ) {
        val expectedInventoryItems = transactor.callPrimaryReadOnly { session ->
            val dbCartItems = session.createYawnCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.cartToken, cartToken)
                addEq(cartItems.hasPositiveQuantity, true)
            }
                .list()

            dbCartItems.associate { dbCartItem ->
                dbCartItem.token to ItemInventoryResponse.InventoryItem(
                    productToken = dbCartItem.productToken.id,
                    productOptionToken = dbCartItem.productOptionToken.id,
                    customizations = dbCartItem.customizations.map { wireAdapter.toWire(it) },
                    includesTester = dbCartItem.includesTester,
                    quantity = dbCartItem.quantity,
                    aggregateQuantity = dbCartItem.quantity,
                )
            }
        }

        assertThat(inventoryResponse.cartToken).isEqualTo(cartToken.id)
        assertThat(inventoryResponse.cartItemTokenToInventoryItem)
            .containsOnlyKeys(expectedInventoryItems.keys.map { it.id })

        for (inventoryItem in inventoryResponse.cartItemTokenToInventoryItem) {
            val expectedCartItem = expectedInventoryItems.getValue(inventoryItem.key.toToken())
            assertThat(inventoryItem.value.productToken).isEqualTo(expectedCartItem.productToken)
            assertThat(inventoryItem.value.productOptionToken).isEqualTo(expectedCartItem.productOptionToken)
            assertThat(inventoryItem.value.customizations.map { it.token })
                .isEqualTo(expectedCartItem.customizations.map { it.token })
            assertThat(inventoryItem.value.includesTester).isEqualTo(expectedCartItem.includesTester)
            assertThat(inventoryItem.value.quantity).isEqualTo(expectedCartItem.quantity)
            assertThat(inventoryItem.value.aggregateQuantity).isEqualTo(expectedCartItem.aggregateQuantity)
        }
    }
}
