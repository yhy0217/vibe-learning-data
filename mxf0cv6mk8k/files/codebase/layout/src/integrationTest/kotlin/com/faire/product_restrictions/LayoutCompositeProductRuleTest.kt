package com.faire.product_restrictions

import com.faire.address.Country
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.LogLevel.WARN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.model.TypedMetric
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.layout.LayoutBrand
import com.faire.restricted_products.AlcoholSetting
import com.faire.settings.SettingsMutator
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_RESTRICTIONS)
internal class LayoutCompositeProductRuleTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productRuleUtils: LayoutProductRuleUtils

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var alcoholRestrictedRetailerUser: RetailerUserTester
    private lateinit var alcoholEnabledRetailerUser: RetailerUserTester
    private lateinit var anonymousUserTester: AnonymousUserTester
    private lateinit var verifiedRetailerUser: RetailerUserTester
    private lateinit var products: List<LayoutProduct>
    private lateinit var productBrandsByToken: Map<String, LayoutBrand>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES,
            value = setOf(Country.NLD),
        )
        val brand = testSetupHelper.createBrand()
        val preorderProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            preorderable = true,
            expectedShipDate = clock.currentDateTime(),
            expectedShipWindowDays = 10,
        )

        val productWithoutTaxonomyType = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            lifecycleState = Product.LifecycleState.UNPUBLISHED,
            state = Product.State.NOT_FOR_SALE,
        )

        testSetupHelper.createTaxonomyType("Coffee")
        val coffee = testSetupHelper.createProductForBrand(
            brand.token,
            categories = listOf("food_drink", "food_drink|beverages", "food_drink|beverages|coffee"),
            taxonomyType = "Coffee",
        )
        val alcoholProduct = createAlcoholProduct(brand.token)
        products = listOf(alcoholProduct, coffee, preorderProduct, productWithoutTaxonomyType)
            .map { testSetupHelper.getLayoutProduct(it) }

        alcoholEnabledRetailerUser = retailerUserTesterFactory.create(country = Country.NLD, identityConfirmed = false)
        alcoholRestrictedRetailerUser = retailerUserTesterFactory.create(country = Country.USA, identityConfirmed = false)
        anonymousUserTester = anonymousUserTesterFactory.create()
        verifiedRetailerUser = retailerUserTesterFactory.create(identityConfirmed = true)
        productBrandsByToken = mapOf(brand.token.id to testSetupHelper.getLayoutBrand(brand))
    }

    @Test
    fun `products are filtered from logged out users and alcohol restricted users`() {
        anonymousUserTester.inSession {
            productRuleUtils.assertRules(products, productBrandsByToken, expectedNumVisibleProducts = 1)
        }
        alcoholEnabledRetailerUser.inSession {
            productRuleUtils.assertRules(
                products,
                productBrandsByToken,
                expectedNumVisibleProducts = 2,
            )
        }
        alcoholRestrictedRetailerUser.inSession {
            productRuleUtils.assertRules(
                products,
                productBrandsByToken,
                expectedNumVisibleProducts = 1,
            )
        }
        verifiedRetailerUser.inSession {
            productRuleUtils.assertRules(products, productBrandsByToken, expectedNumVisibleProducts = 2)
        }
    }

    @Test
    @WithLogLevel(WARN)
    fun `if filtering reduces count below threshold then logging occurs`() {
        alcoholRestrictedRetailerUser.inSession {
            productRuleUtils.assertRules(products, productBrandsByToken, expectedNumVisibleProducts = 1, minNumberOfProductsInclusive = 2)
            assertThat(
                TestWarningAppender.takeLastMessageContaining("after removing restricted products"),
            ).isEqualTo(
                "Fewer than 2 product(s) displayed for test after removing restricted products.",
            )
        }
    }

    @Test
    fun `metrics are recorded for product filter`() {
        assertRestrictedProductRuleMetric {
            anonymousUserTester.inSession {
                productRuleUtils.assertRules(products, productBrandsByToken, expectedNumVisibleProducts = 1)
            }
        }
        assertRestrictedProductRuleMetric {
            alcoholEnabledRetailerUser.inSession {
                productRuleUtils.assertRules(products, productBrandsByToken, expectedNumVisibleProducts = 2)
            }
        }
        assertRestrictedProductRuleMetric {
            alcoholRestrictedRetailerUser.inSession {
                productRuleUtils.assertRules(products, productBrandsByToken, expectedNumVisibleProducts = 1)
            }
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

    private fun assertRestrictedProductRuleMetric(block: () -> Unit) {
        metricsClient.resetMetrics()
        block()
        assertThat(
            metricsClient.getMetricsByTypeAndIdentifier(
                type = TypedMetric.MetricType.DISTRIBUTION,
                name = "com.faire.restricted_products.RestrictedProductRule::restricted_product_rule",
            )!!.metric.value,
        ).isNotNull().isGreaterThan(0.0)
    }
}
