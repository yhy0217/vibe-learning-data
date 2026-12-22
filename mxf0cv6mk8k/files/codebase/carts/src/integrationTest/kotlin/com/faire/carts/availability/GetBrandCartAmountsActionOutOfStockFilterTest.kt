package com.faire.carts.availability

import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.actions.GetBrandCartAmountsAction
import com.faire.carts.proto.GetBrandCartAmountsRequest
import com.faire.carts.proto.GetBrandCartAmountsResponse
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.TestSetupProduct
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetBrandCartAmountsActionOutOfStockFilterTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var getBrandCartAmountsAction: GetBrandCartAmountsAction

    @Inject
    private lateinit var outOfStockCartItemTestSetup: OutOfStockCartItemTestSetup

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: TestSetupProduct

    @BeforeEach
    fun setup() {
        val setup = outOfStockCartItemTestSetup.create()
        retailerUser = setup.retailerUser
        brand = setup.brand
        product = setup.product
    }

    @Test
    @RunJobs
    fun `GetBrandCartAmountsAction excludes OOS items when toggle is on`() {
        assertThat(getBrandCartAmounts().cartAmountsByBrand).isEmpty()
    }

    @Test
    @RunJobs
    fun `GetBrandCartAmountsAction excludes deleted items`() {
        testSetupHelper.setProductOptionAvailableQuantity(
            productOptionEvent = product.options.single(),
            availableQuantity = InventoryQuantity.Quantity(product.unitMultiplier),
        )
        testSetupHelper.updateProductOption(token = product.options.single().token) {
            it.copy(lifecycleState = SOFT_DELETED)
        }

        assertThat(getBrandCartAmounts().cartAmountsByBrand).isEmpty()
    }

    private fun getBrandCartAmounts(): GetBrandCartAmountsResponse {
        return retailerUser.inSession {
            getBrandCartAmountsAction.GetBrandCartAmounts(
                GetBrandCartAmountsRequest(
                    token = retailerUser.cartToken.id,
                    currency = CurrencyUnit.USD,
                ),
            )
        }
    }
}
