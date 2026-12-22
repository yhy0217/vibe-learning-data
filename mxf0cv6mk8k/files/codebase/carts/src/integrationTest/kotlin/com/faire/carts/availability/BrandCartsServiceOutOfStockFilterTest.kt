package com.faire.carts.availability

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.productToken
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
internal class BrandCartsServiceOutOfStockFilterTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var outOfStockCartItemTestSetup: OutOfStockCartItemTestSetup

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        val setup = outOfStockCartItemTestSetup.create()
        retailerUser = setup.retailerUser
        brand = setup.brand
    }

    @Test
    @RunJobs
    fun `FetchBrandCartWithItems excludes OOS items when toggle is on`() {
        val brandCart = retailerUser.getBrandCart(brand.token)

        assertThat(brandCart?.items).isEmpty()
    }

    @Test
    @RunJobs
    fun `FetchBrandCartWithItems excludes deleted and out-of-stock items but keeps available items`() {
        val availableProduct = productBuilderProvider.get().build(brand)
        val deletedProduct = productBuilderProvider.get().build(brand)
        retailerUser.addToCart(availableProduct, deletedProduct)
        testSetupHelper.updateProductOption(deletedProduct.options.single().token) {
            it.copy(lifecycleState = SOFT_DELETED)
        }

        val brandCart = retailerUser.getBrandCart(brand.token)!!

        assertThat(brandCart.items.map { it.productToken }).containsExactly(availableProduct.token)
    }
}
