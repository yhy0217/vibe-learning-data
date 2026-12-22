package com.faire.shipments.cost_prediction

import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.proto.admin.ReviewQueue
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.risk.RiskSetting
import com.faire.risk.RuleResultKinesisRecorder
import com.faire.risk.RuleTester
import com.faire.risk.getModelConfigurations
import com.faire.settings.Settings
import com.faire.shipments.SimplifiedShippingCostModels
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class CartsCartShippingCostPredictionTest {
    @MiskTestModule
    private val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingCostTester: CartsShippingCostTester

    @Inject
    private lateinit var cartShippingEstimateService: CartShippingEstimateService

    @Inject
    private lateinit var ruleResultsKinesisRecorder: RuleResultKinesisRecorder

    @Inject
    private lateinit var ruleTester: RuleTester

    @Inject
    private lateinit var settings: Settings

    private lateinit var retailerUser: RetailerUserTester

    private lateinit var product: TestSetupProduct
    private lateinit var preorderProduct: TestSetupProduct
    private lateinit var brand: BrandEvent
    private lateinit var product2: TestSetupProduct
    private lateinit var brand2: BrandEvent

    @BeforeEach
    fun setup() {
        val taxonomyType = testSetupHelper.createTaxonomyType("Test Taxonomy Type")

        brand = testSetupHelper.createBrand()
        product = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(100_00)
            .setTaxonomyTypeToken(taxonomyType.token)
            .build(brand)
        preorderProduct = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(100_00)
            .setTaxonomyTypeToken(taxonomyType.token)
            .makePreorderable(
                expectedShipDate = clock.currentDateTime().plusDays(1),
                expectedShipWindowDays = 7,
            )
            .build(brand)

        brand2 = testSetupHelper.createBrand()
        product2 = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(100_00)
            .setTaxonomyTypeToken(taxonomyType.token)
            .build(brand2)

        shippingCostTester.setupShippingCosts(listOf(brand.token.id, brand2.token.id), listOf(Country.USA))
    }

    @Test
    fun `response matches when the simplified model is utilized`() {
        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 3000.0,
        )
        retailerUser = retailerUserTesterFactory.create().setRetailerShippingAddress(USA_ADDRESS)

        retailerUser.addToCart(product)
        val estimate = getShippingCostEstimate(
            userToken = retailerUser.userToken,
            cartToken = retailerUser.cartToken,
            brandToken = brand.token,
            retailerToken = retailerUser.retailerToken,
        )
        assertThat(estimate?.expectedCost?.amountCents).isEqualTo(30_00)
    }

    @Test
    @RunJobs
    fun `upFunnel input features and predictions match the downFunnel ones for simplified model`() {
        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 3000.0,
        )
        retailerUser = retailerUserTesterFactory.create().setRetailerShippingAddress(USA_ADDRESS)

        retailerUser.addToCart(product)
        val estimate = getShippingCostEstimate(
            userToken = retailerUser.userToken,
            cartToken = retailerUser.cartToken,
            brandToken = brand.token,
            retailerToken = retailerUser.retailerToken,
        )
        assertThat(estimate?.expectedCost?.amountCents).isEqualTo(30_00)
        ruleResultsKinesisRecorder.flush()
        val upfunnelRuleResults = ruleTester.resultsInQueue(ReviewQueue.UPFUNNEL_SIMPLIFIED_SHIPPING_COST_QUEUE)

        val exclusions = CartsShippingCostTester.nonModelFeatureRuleResults + shippingCostModelFilenamePrefixesForExclusions()
        val upFunnelFeaturePairs = upfunnelRuleResults.filter { it.featureName !in exclusions }
            .mapToSet { Pair(it.featureName, it.featureValue) }

        // todo(felipe.oliveira): add a better test to validate estimate prediction
        assertThat(upFunnelFeaturePairs).isNotEmpty()
    }

    private fun getShippingCostEstimate(
        userToken: Token<TokenType.USER>,
        cartToken: Token<TokenType.CART>,
        brandToken: Token<TokenType.BRAND>,
        retailerToken: Token<TokenType.RETAILER>,
    ): ShippingCostEstimate? {
        return retailerUser.inSession {
            cartShippingEstimateService.getShippingEstimate(
                userToken = userToken,
                cartToken = cartToken,
                brandToken = brandToken,
                retailerToken = retailerToken,
                shippingAddressToken = null,
                shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
                retailerCurrency = CurrencyUnit.USD,
            ).brandShippingWindowToCostResult.values.firstOrNull()?.estimatedCost
        }
    }

    private fun shippingCostModelFilenamePrefixesForExclusions(): List<String> {
        return listOf(
            RiskSetting.GLOBAL_SHIPPING_COST_MODELS,
            RiskSetting.UPFUNNEL_SIMPLIFIED_SHIPPING_COST_MODELS,
            RiskSetting.BRAND_ORDER_SHIPPING_COST_MODELS,
            RiskSetting.EASY_POST_SHIPPING_MODELS,
            RiskSetting.EASY_POST_ASYNC_SHIPPING_MODELS,
        ).flatMap { settings.getModelConfigurations(it) }
            .mapNotNull { it.xgBoostModelConfig?.modelFilenamePrefix }
    }
}
