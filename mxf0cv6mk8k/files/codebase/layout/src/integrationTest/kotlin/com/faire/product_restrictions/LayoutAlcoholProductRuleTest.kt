package com.faire.product_restrictions

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutBrand
import com.faire.restricted_products.AlcoholSetting
import com.faire.restricted_products.rules.ProductRestrictionType
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_RESTRICTIONS)
internal class LayoutAlcoholProductRuleTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var productRuleUtils: LayoutProductRuleUtils

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    private lateinit var alcoholRestrictedRetailerUser: RetailerUserTester
    private lateinit var alcoholEnabledRetailerUser: RetailerUserTester
    private lateinit var anonymousUserTester: AnonymousUserTester
    private lateinit var products: List<LayoutProduct>
    private lateinit var alcoholProduct: LayoutProduct
    private lateinit var productBrandsByToken: Map<String, LayoutBrand>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES,
            value = setOf(Country.NLD),
        )
        alcoholEnabledRetailerUser = retailerUserTesterFactory.create(country = Country.NLD)
        alcoholRestrictedRetailerUser = retailerUserTesterFactory.create(country = Country.USA)
        anonymousUserTester = anonymousUserTesterFactory.create()

        val brand = testSetupHelper.createBrand()
        // only draft products can have a null taxonomy type
        val productWithoutTaxonomyType = testSetupHelper.getLayoutProduct(
            testSetupHelper.createProductForBrand(
                brand.token,
                lifecycleState = Product.LifecycleState.UNPUBLISHED,
            ),
        )

        assertThat(productWithoutTaxonomyType.taxonomyTypeToken).isNull()

        testSetupHelper.createTaxonomyType("Coffee")
        val coffee = testSetupHelper.getLayoutProduct(
            testSetupHelper.createProductForBrand(
                brand.token,
                categories = listOf("food_drink", "food_drink|beverages", "food_drink|beverages|coffee"),
                taxonomyType = "Coffee",
            ),
        )
        alcoholProduct = testSetupHelper.getLayoutProduct(createAlcoholProduct(brand.token))
        products = listOf(alcoholProduct, coffee, productWithoutTaxonomyType)

        productBrandsByToken = mapOf(brand.token.id to testSetupHelper.getLayoutBrand(brand))
    }

    @Test
    fun `products are filtered from logged out users and alcohol restricted users`() {
        anonymousUserTester.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.ALCOHOL,
                products,
                productBrandsByToken = productBrandsByToken,
                expectedProducts = products - alcoholProduct,
            )
        }
        alcoholEnabledRetailerUser.inSession {
            productRuleUtils.assertRule(
                productRestrictionType = ProductRestrictionType.ALCOHOL,
                products = products,
                productBrandsByToken = productBrandsByToken,
                expectedProducts = products,
            )
        }
        alcoholRestrictedRetailerUser.inSession {
            productRuleUtils.assertRule(
                ProductRestrictionType.ALCOHOL,
                products,
                productBrandsByToken = productBrandsByToken,
                expectedProducts = products - alcoholProduct,
            )
        }
    }

    private fun createAlcoholProduct(
        brandToken: Token<BRAND>,
        madeInCountry: Country? = null,
        preorderable: Boolean = false,
        description: String? = null,
    ): ProductEvent {
        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS,
            value = setOf(testSetupHelper.createTaxonomyType("Red Wine").token),
        )
        return testSetupHelper.createProductForBrand(
            brandToken,
            categories = listOf("food_drink", "food_drink|beverages", "food_drink|beverages|wine"),
            taxonomyType = "Red Wine",
            madeInCountry = madeInCountry,
            preorderable = preorderable,
            description = description,
        )
    }
}
