package com.faire.carts.availability

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartItemUnavailableFilterServiceTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var cartItemUnavailableFilterService: CartItemUnavailableFilterService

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
        product = productBuilderProvider.get().build(brand)

        testSetupHelper.setProductOptionAvailableQuantity(
            product.options.single(),
            InventoryQuantity.Quantity(0),
        )
    }

    @Test
    @RunJobs
    fun `service identifies unavailable product option tokens`() {
        val result = retailerUser.inSession {
            cartItemUnavailableFilterService.getFilter(
                items = listOf(
                    CartItemForAvailabilityCheck(
                        cartItemToken = Token.generate(),
                        productOptionToken = product.options.single().token,
                        productToken = product.token,
                        prepackToken = null,
                    ),
                ),
            )
        }

        assertThat(result.unavailableProductOptionTokens).containsExactly(product.options.single().token)
    }

    @Test
    @RunJobs
    fun `deleted options are always excluded`() {
        testSetupHelper.setProductOptionAvailableQuantity(
            productOptionEvent = product.options.single(),
            availableQuantity = InventoryQuantity.Quantity(product.unitMultiplier),
        )
        testSetupHelper.updateProductOption(token = product.options.single().token) {
            it.copy(lifecycleState = SOFT_DELETED)
        }
        val items = listOf(
            CartItemForAvailabilityCheck(
                cartItemToken = Token.generate(),
                productOptionToken = product.options.single().token,
                productToken = product.token,
                prepackToken = null,
            ),
        )

        val filter = retailerUser.inSession {
            cartItemUnavailableFilterService.getFilter(items = items)
        }

        assertThat(filter.unavailableProductOptionTokens).containsExactly(product.options.single().token)
    }
}
