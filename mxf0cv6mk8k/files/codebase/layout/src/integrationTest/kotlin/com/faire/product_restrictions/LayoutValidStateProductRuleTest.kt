package com.faire.product_restrictions

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutBrand
import com.faire.restricted_products.rules.ProductRestrictionType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_RESTRICTIONS)
internal class LayoutValidStateProductRuleTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var productRuleUtils: LayoutProductRuleUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    private lateinit var retailerUserTester: RetailerUserTester
    private lateinit var inStockProduct: LayoutProduct
    private lateinit var outOfStockProduct: LayoutProduct
    private lateinit var productBrandsByToken: Map<String, LayoutBrand>

    @BeforeEach
    fun setUp() {
        retailerUserTester = retailerUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        inStockProduct = testSetupHelper.getLayoutProduct(
            testSetupHelper.createProductForBrand(brand.token, state = Product.State.FOR_SALE),
        )

        outOfStockProduct = testSetupHelper.getLayoutProduct(
            testSetupHelper.createProductForBrand(brand.token, state = Product.State.SALES_PAUSED),
        )
        productBrandsByToken = mapOf(brand.token.id to testSetupHelper.getLayoutBrand(brand))
    }

    @Test
    fun `out of stock filter does not filter in stock products`() {
        retailerUserTester.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.STATE,
                listOf(inStockProduct),
                productBrandsByToken = productBrandsByToken,
                expectedProducts = listOf(inStockProduct),
            )
        }
    }

    @Test
    fun `out of stock products are filtered out`() {
        retailerUserTester.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.STATE,
                listOf(inStockProduct, outOfStockProduct),
                productBrandsByToken = productBrandsByToken,
                expectedProducts = listOf(inStockProduct),
            )
        }
    }
}
