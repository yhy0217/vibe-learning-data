package com.faire.product_restrictions

import com.faire.brand.createShopPreferences
import com.faire.brand.updateShopPreferences
import com.faire.brands.BrandEvent
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AdminUserTester
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.restricted_products.rules.ProductRestrictionType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_RESTRICTIONS)
internal class LayoutPreorderProductRuleTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var productRuleUtils: LayoutProductRuleUtils

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brand: BrandEvent
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var verifiedRetailerUser: RetailerUserTester
    private lateinit var anonymousUserTester: AnonymousUserTester
    private lateinit var adminUser: AdminUserTester
    private lateinit var products: List<LayoutProduct>
    private lateinit var preorderableLayoutProduct: LayoutProduct
    private lateinit var productBrandsByToken: Map<String, LayoutBrand>

    @BeforeEach
    fun setUp() {
        brand = testSetupHelper.createBrand()
        retailerUser = retailerUserTesterFactory.create(identityConfirmed = false)
        anonymousUserTester = anonymousUserTesterFactory.create()
        verifiedRetailerUser = retailerUserTesterFactory.create(identityConfirmed = true)
        adminUser = adminUserTesterFactory.create()

        val preorderableProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            preorderable = true,
            expectedShipDate = clock.currentDateTime(),
            expectedShipWindowDays = 10,
        )
        preorderableLayoutProduct = testSetupHelper.getLayoutProduct(preorderableProduct)

        products = listOf(
            testSetupHelper.createProductForBrand(brand.token),
            preorderableProduct,
        ).map { testSetupHelper.getLayoutProduct(it) }

        serviceEventFixture.createShopPreferences(brand.token, hidePreorderableProducts = true)
        productBrandsByToken = mapOf(brand.token.id to testSetupHelper.getLayoutBrand(brand))
    }

    @Test
    fun `if brand does not hide preorders, every retailer can see them`() {
        serviceEventFixture.updateShopPreferences(brand.token, hidePreorderableProducts = false)

        anonymousUserTester.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.PREORDER,
                products,
                productBrandsByToken,
                expectedProducts = products,
            )
        }
        retailerUser.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.PREORDER,
                products,
                productBrandsByToken,
                expectedProducts = products,
            )
        }
        verifiedRetailerUser.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.PREORDER,
                products,
                productBrandsByToken,
                expectedProducts = products,
            )
        }
    }

    @Test
    fun `if brand does hide preorders, only verified retailers or crm retailers can see them`() {
        anonymousUserTester.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.PREORDER,
                products,
                productBrandsByToken,
                expectedProducts = products - preorderableLayoutProduct,
            )
        }
        retailerUser.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.PREORDER,
                products,
                productBrandsByToken,
                expectedProducts = products - preorderableLayoutProduct,
            )
        }
        verifiedRetailerUser.inSession {
            productRuleUtils.assertRule(ProductRestrictionType.PREORDER, products, productBrandsByToken, expectedProducts = products)
        }

        // crm retailer
        val crmRetailer = retailerUserTesterFactory.create()
        testSetupHelper.createBrandCustomer(brand.token, retailerToken = crmRetailer.token)

        crmRetailer.inSession {
            productRuleUtils.assertRule(ProductRestrictionType.PREORDER, products, productBrandsByToken, expectedProducts = products)
        }
    }

    @Test
    fun `if brand does hide preorders, admins can still see the products`() {
        val otherRetailer = retailerUserTesterFactory.create()
        adminUser.impersonateRetailer(otherRetailer).inSession {
            productRuleUtils.assertRule(ProductRestrictionType.PREORDER, products, productBrandsByToken, expectedProducts = products)
        }
    }
}
