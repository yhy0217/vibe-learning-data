package com.faire.carts.availability

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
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
internal class OpenSizingPartialOutOfStockTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailer: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        retailer = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
    }

    @Test
    fun `open-sizing product remains visible in cart when only the representative option is out of stock`() {
        // Use variationName = "size" so that all options share the same styleName ("") and
        // are grouped into one open-sizing CartItemV2 (options differ only by styleGroupName/size).
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPerStyleMinOrderQuantity(1L)
            .addProductOptionVariant(variationName = "size", variationValue = "S")
            .addProductOptionVariant(variationName = "size", variationValue = "M")
            .addProductOptionVariant(variationName = "size", variationValue = "L")
            .build(brand)

        val quantityPerSize = 5L
        retailer.updateCart(
            product.options.map { option ->
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = option.token.id,
                    quantity = quantityPerSize,
                )
            },
        )

        val initialBrandCart = retailer.getCart(brandTokens = listOf(brand.token)).brandCarts.single()
        assertThat(initialBrandCart.cartItems.values).hasSize(1)
        assertThat(initialBrandCart.cartItems.values.single().productToken).isEqualTo(product.token.id)

        // Drive the first option out of stock; the other two sizes remain in stock.
        testSetupHelper.setProductOptionAvailableQuantity(product.options.first(), InventoryQuantity.Quantity(0))

        val brandCart = retailer.getCart(brandTokens = listOf(brand.token)).brandCarts.single()

        // The product must remain visible in active cartItems — not disappear because one size is OOS.
        assertThat(brandCart.cartItems.values.map { it.productToken })
            .contains(product.token.id)
        assertThat(brandCart.removedCartItems).isEmpty()
    }
}
