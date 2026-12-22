package com.faire.carts.availability

import com.faire.brands.BrandEvent
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.carts.UpdateCartRequestV2
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CART_QUANTITY = 5L
private const val OUT_OF_STOCK_QUANTITY = 0L

@Singleton
internal class OutOfStockCartItemTestSetup @Inject constructor(
    private val retailerUserTesterFactory: RetailerUserTester.Factory,
    private val productBuilderProvider: Provider<ProductBuilder>,
    private val testSetupHelper: TestSetupHelper,
) {
    fun create(
        withBrandProfileImage: Boolean = false,
    ): Data {
        val retailerUser = retailerUserTesterFactory.create()
        val brand = if (withBrandProfileImage) {
            testSetupHelper.createBrand(profileImage = testSetupHelper.createImage())
        } else {
            testSetupHelper.createBrand()
        }
        val product = productBuilderProvider.get().build(brand)

        retailerUser.updateCart(
            listOf(
                UpdateCartRequestV2.CartItemForUpdate(
                    productOptionToken = product.options.single().token.id,
                    quantity = CART_QUANTITY,
                ),
            ),
        )

        testSetupHelper.setProductOptionAvailableQuantity(
            product.options.single(),
            InventoryQuantity.Quantity(OUT_OF_STOCK_QUANTITY),
        )

        return Data(
            retailerUser = retailerUser,
            brand = brand,
            product = product,
        )
    }

    internal data class Data(
        val retailerUser: RetailerUserTester,
        val brand: BrandEvent,
        val product: TestSetupProduct,
    )
}
