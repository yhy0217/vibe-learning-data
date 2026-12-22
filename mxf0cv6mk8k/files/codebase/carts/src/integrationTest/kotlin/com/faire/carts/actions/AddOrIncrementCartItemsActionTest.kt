package com.faire.carts.actions

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.carts.PrePackTestUtils
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.UserAddedCartItemEvent
import com.faire.carts.getAllCartItems
import com.faire.carts.getSingleCartItem
import com.faire.carts.getSingleRemovedCartItem
import com.faire.carts.persistence.DbBrandCartTable
import com.faire.carts.persistence.DbItemCustomizationTable
import com.faire.carts.persistence.ProductCustomizationContentHashQueries
import com.faire.carts.proto.AddOrIncrementCartItemsRequest.IncrementItem
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.ITEM_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.FakeInternalImageServiceApi
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.CartItemV2
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.data.CartItemIssue
import com.faire.proto.data.ItemCustomization
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.retailers.internal_service.InternalImage
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class AddOrIncrementCartItemsActionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var prePackTestUtils: PrePackTestUtils

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var internalImageServiceApi: FakeInternalImageServiceApi

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand1: BrandEvent
    private lateinit var brand1Products: List<ProductEvent>
    private lateinit var brand1ProductOptions: List<ProductOptionEvent>
    private lateinit var brand2: BrandEvent
    private lateinit var brand2Product: ProductEvent
    private lateinit var brand2ProductOption: ProductOptionEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        // this could be potentially be extracted into a test scenario
        brand1 = testSetupHelper.createBrand(firstOrderMinimumAmountCents = 100_00L)
        brand1Products = listOf(
            testSetupHelper.publishProduct(brandToken = brand1.token),
            testSetupHelper.publishProduct(brandToken = brand1.token),
        )
        brand1ProductOptions = listOf(
            testSetupHelper.createProductOption(productToken = brand1Products[0].token),
            testSetupHelper.createProductOption(productToken = brand1Products[1].token),
        )

        brand2 = testSetupHelper.createBrand()
        brand2Product = testSetupHelper.publishProduct(brandToken = brand2.token)
        brand2ProductOption = testSetupHelper.createProductOption(productToken = brand2Product.token)
    }

    @Test
    fun `can add and increment items`() {
        val result = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = brand1Products[0].token.id,
                    productOptionToken = brand1ProductOptions[0].token.id,
                    quantityIncrease = 1,
                ),
            ),
        )
        with(result.updateCartResponse!!.getSingleCartItem()) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(productToken).isEqualTo(brand1Products[0].token.id)
            assertThat(productOptionToken).isEqualTo(brand1ProductOptions[0].token.id)
            assertThat(quantity).isEqualTo(1)
        }

        val result2 = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = brand1Products[0].token.id,
                    productOptionToken = brand1ProductOptions[0].token.id,
                    quantityIncrease = 1,
                ),
            ),
        )
        with(result2.updateCartResponse!!.getSingleCartItem()) {
            assertThat(brandToken).isEqualTo(brand1.token.id)
            assertThat(productToken).isEqualTo(brand1Products[0].token.id)
            assertThat(productOptionToken).isEqualTo(brand1ProductOptions[0].token.id)
            assertThat(quantity).isEqualTo(2)
        }
    }

    @Test
    fun `can add and increment customized items`() {
        val customization = ProductCustomization(
            instructions = "Name here",
            minOrderQuantity = 1L,
            required = true,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )

        val customizeableProduct = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .addProductCustomization(customization)
            .build(brand1)

        val customizeableProductOptionToken = customizeableProduct.options.single().token.id
        val productCustomization = customizeableProduct.customizations.single()

        val customizationData = IncrementItem.CustomizationData(
            productCustomizationToken = productCustomization.token.id,
            type = productCustomization.type,
            value_ = "Alice",
        )

        val result = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = customizeableProduct.token.id,
                    productOptionToken = customizeableProductOptionToken,
                    quantityIncrease = 1,
                    customizationData = listOf(customizationData),
                ),
            ),
        )
        with(result.updateCartResponse!!.getSingleCartItem()) {
            assertThat(productOptionToken).isEqualTo(customizeableProductOptionToken)
            assertThat(quantity).isEqualTo(1)
            val cartItemCustomization = customizations.single()
            assertThat(cartItemCustomization.productCustomizationToken).isEqualTo(productCustomization.token.id)
            assertThat(cartItemCustomization.type).isEqualTo(CustomizationType.TEXT)
            assertThat(cartItemCustomization.value_).isEqualTo("Alice")
        }

        // increment existing customization
        val result2 = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = customizeableProduct.token.id,
                    productOptionToken = customizeableProductOptionToken,
                    quantityIncrease = 1,
                    customizationData = listOf(customizationData),
                ),
            ),
        )
        with(result2.updateCartResponse!!.getSingleCartItem()) {
            assertThat(productOptionToken).isEqualTo(customizeableProductOptionToken)
            assertThat(quantity).isEqualTo(2)
            val cartItemCustomization = customizations.single()
            assertThat(cartItemCustomization.productCustomizationToken).isEqualTo(productCustomization.token.id)
            assertThat(cartItemCustomization.type).isEqualTo(CustomizationType.TEXT)
            assertThat(cartItemCustomization.value_).isEqualTo("Alice")
        }

        // add new customization
        val result3 = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = customizeableProduct.token.id,
                    productOptionToken = customizeableProductOptionToken,
                    quantityIncrease = 10,
                    // test setting ItemToken - this should be completely ignored and productCustomizationToken used
                    // to determine the customization.
                    customizationData = listOf(customizationData.copy(value_ = "Bob")),
                ),
            ),
        )
        with(result3.updateCartResponse!!) {
            val items = this.getAllCartItems()
            assertThat(items).hasSize(2)

            val aliceItem = items.single { item -> item.customizations.single().value_ == "Alice" }
            assertThat(aliceItem.productOptionToken).isEqualTo(customizeableProductOptionToken)
            assertThat(aliceItem.quantity).isEqualTo(2)
            assertThat(aliceItem.productOptionToken).isEqualTo(customizeableProductOptionToken)
            assertThat(aliceItem.customizations.single().productCustomizationToken)
                .isEqualTo(productCustomization.token.id)
            assertThat(aliceItem.customizations.single().type).isEqualTo(CustomizationType.TEXT)

            val bobItem = items.single { item -> item.customizations.single().value_ == "Bob" }
            assertThat(bobItem.productOptionToken).isEqualTo(customizeableProductOptionToken)
            assertThat(bobItem.quantity).isEqualTo(10)
            assertThat(bobItem.productOptionToken).isEqualTo(customizeableProductOptionToken)
            assertThat(bobItem.customizations.single().productCustomizationToken)
                .isEqualTo(productCustomization.token.id)
            assertThat(bobItem.customizations.single().type).isEqualTo(CustomizationType.TEXT)
        }
    }

    @Test
    fun `accepts an IMAGE customization whose file the retailer uploaded`() {
        val imageCustomizedProduct = buildImageCustomizedProduct()
        val fileToken = seedImage(ownerUserToken = retailerUser.userToken)

        val result = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(imageCustomizationIncrementItem(imageCustomizedProduct, fileToken)),
        )

        with(result.updateCartResponse!!.getSingleCartItem().customizations.single()) {
            assertThat(type).isEqualTo(CustomizationType.IMAGE)
            assertThat(this.fileToken).isEqualTo(fileToken.id)
        }
    }

    @Test
    fun `keeps accepting a file already on the cart after its owner changes`() {
        val imageCustomizedProduct = buildImageCustomizedProduct()
        val fileToken = seedImage(ownerUserToken = retailerUser.userToken)
        retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(imageCustomizationIncrementItem(imageCustomizedProduct, fileToken)),
        )
        internalImageServiceApi.images[fileToken] = internalImageServiceApi.images.getValue(fileToken)
            .copy(ownerUserToken = retailerUserTesterFactory.create().userToken.id)

        val result = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(imageCustomizationIncrementItem(imageCustomizedProduct, fileToken)),
        )

        assertThat(result.updateCartResponse!!.getSingleCartItem().quantity).isEqualTo(2)
    }

    @Test
    fun `does not look up the owner of a file already on the line when incrementing it`() {
        val imageCustomizedProduct = buildImageCustomizedProduct()
        val fileToken = seedImage(ownerUserToken = retailerUser.userToken)
        retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(imageCustomizationIncrementItem(imageCustomizedProduct, fileToken)),
        )
        val callCountAfterAdd = internalImageServiceApi.getInternalImagesCallCount

        val result = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(imageCustomizationIncrementItem(imageCustomizedProduct, fileToken)),
        )

        assertThat(result.updateCartResponse!!.getSingleCartItem().quantity).isEqualTo(2)
        assertThat(internalImageServiceApi.getInternalImagesCallCount).isEqualTo(callCountAfterAdd)
    }

    @Test
    fun `rejects an IMAGE customization whose file another retailer uploaded`() {
        val imageCustomizedProduct = buildImageCustomizedProduct()
        val otherRetailerUser = retailerUserTesterFactory.create()
        val fileToken = seedImage(ownerUserToken = otherRetailerUser.userToken)

        assertThatThrownBy {
            retailerUser.addOrIncrementCartItems(
                cartToken = retailerUser.cartToken,
                items = listOf(imageCustomizationIncrementItem(imageCustomizedProduct, fileToken)),
            )
        }.isBadRequest()
    }

    @Test
    @RunJobs
    fun `after update processing is triggered`() {
        val updateCartResponse = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = brand1Products[0].token.id,
                    productOptionToken = brand1ProductOptions[0].token.id,
                    quantityIncrease = 10,
                ),
            ),
        ).updateCartResponse!!

        with(updateCartResponse) {
            // default price is 10_00 * 10 quantity = 100, so minimum is reached
            assertThat(updatedBrandData.single { it.brandToken == brand1.token.id }.justReachedMinimum).isTrue()
        }

        // brandcart is properly updated
        transactor.callPrimaryReadOnly { session ->
            val dbBrandCart = session.createYawnCriteria(DbBrandCartTable) { brandCart ->
                val carts = join(brandCart.cart)
                addEq(carts.token, updateCartResponse.token!!.toToken<CART>())
                addEq(brandCart.brandToken, brand1.token)
            }.uniqueResult()!!

            with(dbBrandCart) {
                assertThat(hasPositiveQuantityItem).isTrue()
                assertThat(lastItemAddedAt).isNotNull()
            }
        }

        assertThat(eventBus.takeEvents<UserAddedCartItemEvent>().single().retailerToken)
            .isEqualTo(retailerUser.retailerToken)
    }

    @Test
    fun `prepack item is added correctly`() {
        val (product, productOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand1.token,
            variations = listOf(
                ProductVariation("Size", "S", type = ProductVariationType.SIZE),
                ProductVariation("Size", "M", type = ProductVariationType.SIZE),
                ProductVariation("Size", "L", type = ProductVariationType.SIZE),
            ),
        )
        val productCollectionEvent = prePackTestUtils.makePrePackFrom2OptionProduct(
            product,
            productOptions[0],
            productOptions[1],
        )

        val nonPrepackItemOptionToken = productOptions[2].token.id

        val incrementItemsResponse = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = brand1Products[0].token.id,
                    productCollectionToken = productCollectionEvent.token.id,
                    quantityIncrease = 10,
                ),
                // non prepack item
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = brand1Products[0].token.id,
                    productOptionToken = nonPrepackItemOptionToken,
                    quantityIncrease = 10,
                ),
            ),
        ).updateCartResponse!!

        val cartItems = incrementItemsResponse.getAllCartItems()
        // 1 prepack 1 non prepack
        assertThat(cartItems).hasSize(2)
        // prepack is sucessfully added
        with(cartItems.single { it.productCollectionToken == productCollectionEvent.token.id }) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productCollectionToken).isEqualTo(productCollectionEvent.token.id)
            assertThat(productOptionToken).isEqualTo(productCollectionEvent.token.id)
            assertThat(name).isEqualTo(product.name)
            assertThat(type).isEqualTo(CartItemV2.Type.PREPACK)
            assertThat(styleGroupName).isEqualTo("Prepack 2–2; S–M")
            assertThat(quantity).isEqualTo(10)
            assertThat(displayQuantity).isEqualTo(10)
        }
        // regular item is sucessfully added
        with(cartItems.single { it.productOptionToken == nonPrepackItemOptionToken }) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productCollectionToken).isNull()
            assertThat(name).isEqualTo(product.name)
            assertThat(quantity).isEqualTo(10)
        }

        // can incrememnt prepack when it's already in cart
        val addOrderToCartResult2 = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = brand1Products[0].token.id,
                    productCollectionToken = productCollectionEvent.token.id,
                    quantityIncrease = 10,
                ),
            ),
        )
        val cartItems2 = addOrderToCartResult2.updateCartResponse!!.getAllCartItems()
        assertThat(cartItems).hasSize(2)

        // prepack is incremented
        with(cartItems2.single { it.productCollectionToken == productCollectionEvent.token.id }) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productCollectionToken).isEqualTo(productCollectionEvent.token.id)
            assertThat(productOptionToken).isEqualTo(productCollectionEvent.token.id)
            assertThat(name).isEqualTo(product.name)
            assertThat(type).isEqualTo(CartItemV2.Type.PREPACK)
            assertThat(styleGroupName).isEqualTo("Prepack 2–2; S–M")
            assertThat(quantity).isEqualTo(20)
            assertThat(displayQuantity).isEqualTo(20)
        }

        // regular item not modified
        with(cartItems2.single { it.productOptionToken == nonPrepackItemOptionToken }) {
            assertThat(productToken).isEqualTo(product.token.id)
            assertThat(productCollectionToken).isNull()
            assertThat(name).isEqualTo(product.name)
            assertThat(quantity).isEqualTo(10)
        }
    }

    @Test
    fun `add prepack no longer available fails`() {
        val (product, productOptions) = prePackTestUtils.makeProductWithVariations(
            brandToken = brand1.token,
            variations = listOf(
                ProductVariation("Size", "S", type = ProductVariationType.SIZE),
                ProductVariation("Size", "L", type = ProductVariationType.SIZE),
            ),
        )
        val productCollectionEvent = prePackTestUtils.makePrePackFrom2OptionProduct(
            product,
            productOptions[0],
            productOptions[1],
        )

        // delete prepack
        testSetupHelper.updateProductCollection(productCollectionEvent.token) { event ->
            event.copy(state = ProductCollection.State.DELETED)
        }

        assertThatThrownBy {
            retailerUser.addOrIncrementCartItems(
                cartToken = retailerUser.cartToken,
                items = listOf(
                    IncrementItem(
                        brandToken = brand1.token.id,
                        productToken = brand1Products[0].token.id,
                        productCollectionToken = productCollectionEvent.token.id,
                        quantityIncrease = 10,
                    ),
                ),
            )
        }.isBadRequest()
    }

    @Test
    @RunJobs
    fun `items with issues are automatically resolved when incrementing`() {
        retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = brand1Products[0].token.id,
                    productOptionToken = brand1ProductOptions[0].token.id,
                    quantityIncrease = 2,
                ),
            ),
        )

        testSetupHelper.setProductOptionAvailableQuantity(brand1ProductOptions[0], InventoryQuantity.Quantity(0))

        assertThat(
            retailerUser.getCart(brandTokens = listOf(brand1.token)).getSingleRemovedCartItem().itemUpdates.map {
                it.reason
            },
        )
            .containsExactly(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)

        val result = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = brand1Products[0].token.id,
                    productOptionToken = brand1ProductOptions[0].token.id,
                    quantityIncrease = 2,
                ),
            ),
        )

        val removedCartItems = result.updateCartResponse!!.brandCarts.single().removedCartItems.values
        assertThat(removedCartItems.single().itemUpdates.map { it.reason })
            .containsExactly(CartItemIssue.Reason.PRODUCT_OUT_OF_STOCK)
    }

    @Test
    fun `re-adding a removed line with the same answers records the question current fingerprint`() {
        val removedLine = addAnswerThenEditQuestionAndRemoveLine()

        val reAddResult = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = removedLine.productToken.id,
                    productOptionToken = removedLine.productOptionToken,
                    quantityIncrease = 1,
                    customizationData = listOf(removedLine.customizationData),
                ),
            ),
        )

        val reAddedItem = reAddResult.updateCartResponse!!.getSingleCartItem()
        assertThat(reAddedItem.quantity).isEqualTo(1)
        assertThat(reAddedItem.customizations.single().token).isEqualTo(removedLine.itemCustomizationToken)
        assertThat(recordedContentHash(removedLine.itemCustomizationToken)).isEqualTo("v1:hash2")
    }

    @Test
    fun `restoring a removed line by quantity alone keeps the answer old fingerprint`() {
        val removedLine = addAnswerThenEditQuestionAndRemoveLine()

        retailerUser.updateCart(UpdateCartRequestV2(items = listOf(removedLine.cartItemForUpdate(quantity = 1))))

        assertThat(recordedContentHash(removedLine.itemCustomizationToken)).isEqualTo("v1:hash1")
    }

    private data class RemovedAnsweredLine(
        val productToken: Token<PRODUCT>,
        val productOptionToken: String,
        val cartItemToken: String,
        val itemCustomizationToken: String,
        val productCustomization: ProductEvent.Customization,
        val customizationData: IncrementItem.CustomizationData,
    ) {
        fun cartItemForUpdate(quantity: Long): UpdateCartRequestV2.CartItemForUpdate =
            UpdateCartRequestV2.CartItemForUpdate(
                token = cartItemToken,
                productOptionToken = productOptionToken,
                quantity = quantity,
                customizations = listOf(
                    ItemCustomization(
                        token = itemCustomizationToken,
                        productCustomizationToken = productCustomization.token.id,
                        type = productCustomization.type,
                        value_ = customizationData.value_,
                    ),
                ),
            )
    }

    private fun addAnswerThenEditQuestionAndRemoveLine(): RemovedAnsweredLine {
        val customization = ProductCustomization(
            minOrderQuantity = 1L,
            required = true,
            retailerInputMaxChars = 50L,
            type = CustomizationType.TEXT,
        )

        val customizeableProduct = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .addProductCustomization(customization)
            .contentHash("v1:hash1")
            .build(brand1)

        val customizeableProductOptionToken = customizeableProduct.options.single().token.id
        val productCustomization = customizeableProduct.customizations.single()
        assertThat(productCustomization.contentHash).isEqualTo("v1:hash1")

        val customizationData = IncrementItem.CustomizationData(
            productCustomizationToken = productCustomization.token.id,
            type = productCustomization.type,
            value_ = "Alice",
        )

        val result = retailerUser.addOrIncrementCartItems(
            cartToken = retailerUser.cartToken,
            items = listOf(
                IncrementItem(
                    brandToken = brand1.token.id,
                    productToken = customizeableProduct.token.id,
                    productOptionToken = customizeableProductOptionToken,
                    quantityIncrease = 1,
                    customizationData = listOf(customizationData),
                ),
            ),
        )

        val cartItem = result.updateCartResponse!!.getSingleCartItem()
        val cartItemCustomization = cartItem.customizations.single()
        assertThat(cartItemCustomization.value_).isEqualTo("Alice")
        val itemCustomizationToken = cartItemCustomization.token!!
        assertThat(recordedContentHash(itemCustomizationToken)).isEqualTo("v1:hash1")

        testSetupHelper.updateProduct(customizeableProduct.token) { product ->
            product.copy(customizations = product.customizations.map { it.copy(contentHash = "v1:hash2") })
        }

        transactor.callReplicaReadOnly { session ->
            val currentContentHashes = ProductCustomizationContentHashQueries
                .findContentHashesByProductCustomizationToken(session, listOf(productCustomization.token))
            assertThat(currentContentHashes[productCustomization.token]).isEqualTo("v1:hash2")
        }

        val removedLine = RemovedAnsweredLine(
            productToken = customizeableProduct.token,
            productOptionToken = customizeableProductOptionToken,
            cartItemToken = cartItem.token!!,
            itemCustomizationToken = itemCustomizationToken,
            productCustomization = productCustomization,
            customizationData = customizationData,
        )
        retailerUser.updateCart(UpdateCartRequestV2(items = listOf(removedLine.cartItemForUpdate(quantity = 0))))
        return removedLine
    }

    private fun recordedContentHash(itemCustomizationToken: String): String? {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnCriteria(DbItemCustomizationTable) { customizations ->
                addEq(customizations.token, itemCustomizationToken.toToken<ITEM_CUSTOMIZATION>())
            }.uniqueResult()!!.productCustomizationContentHash
        }
    }

    private fun buildImageCustomizedProduct(): TestSetupProduct {
        val customization = ProductCustomization(
            instructions = "Upload your logo",
            minOrderQuantity = 1L,
            required = true,
            type = CustomizationType.IMAGE,
        )
        return productBuilderProvider.get()
            .setUnitMultiplier(1)
            .addProductCustomization(customization)
            .build(brand1)
    }

    private fun seedImage(ownerUserToken: Token<USER>): Token<IMAGE> {
        val fileToken = Token.generate<IMAGE>()
        internalImageServiceApi.images[fileToken] = InternalImage(
            token = fileToken.id,
            version = 0,
            url = "https://cdn.faire.com/images/${fileToken.id}.png",
            ownerUserToken = ownerUserToken.id,
        )
        return fileToken
    }

    private fun imageCustomizationIncrementItem(product: TestSetupProduct, fileToken: Token<IMAGE>): IncrementItem {
        val productCustomization = product.customizations.single()
        return IncrementItem(
            brandToken = brand1.token.id,
            productToken = product.token.id,
            productOptionToken = product.options.single().token.id,
            quantityIncrease = 1,
            customizationData = listOf(
                IncrementItem.CustomizationData(
                    productCustomizationToken = productCustomization.token.id,
                    type = CustomizationType.IMAGE,
                    value_ = "",
                    fileToken = fileToken.id,
                ),
            ),
        )
    }
}
