package com.faire.carts.validators

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.UpdateCartRequestV2
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartQueriesOpenSizingAvailabilityTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var dataLoader: StaleOpenSizingMOQCartItemsBulkValidator.DataLoader

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get()
            .setPerStyleMinOrderQuantity(3L)
            .addProductOptionVariant("size", "7")
            .addProductOptionVariant("size", "8")
            .addProductOptionVariant("size", "9")
            .build(brand)

        retailerUser.updateCart(
            product.options.map { option ->
                UpdateCartRequestV2.CartItemForUpdate(productOptionToken = option.token.id, quantity = 1L)
            },
        )
    }

    @Test
    fun `excludes cart items whose product option is out of stock`() {
        testSetupHelper.setProductOptionAvailableQuantity(product.options[0], InventoryQuantity.fromNullableLong(10L))
        testSetupHelper.setProductOptionAvailableQuantity(product.options[1], InventoryQuantity.fromNullableLong(0L))
        testSetupHelper.setProductOptionAvailableQuantity(product.options[2], InventoryQuantity.fromNullableLong(0L))

        val relatedItems = dataLoader.findAllRelatedOpenSizingItems(
            cartToken = retailerUser.cartToken,
            retailerToken = retailerUser.retailerToken,
            productTokens = listOf(product.token),
        )

        assertThat(relatedItems).hasSize(1)
        assertThat(relatedItems.single().productOptionToken).isEqualTo(product.options[0].token)
    }

    @Test
    fun `returns all cart items when nothing is out of stock`() {
        product.options.forEach {
            testSetupHelper.setProductOptionAvailableQuantity(it, InventoryQuantity.fromNullableLong(10L))
        }

        val relatedItems = dataLoader.findAllRelatedOpenSizingItems(
            cartToken = retailerUser.cartToken,
            retailerToken = retailerUser.retailerToken,
            productTokens = listOf(product.token),
        )

        assertThat(relatedItems).hasSize(3)
    }
}
