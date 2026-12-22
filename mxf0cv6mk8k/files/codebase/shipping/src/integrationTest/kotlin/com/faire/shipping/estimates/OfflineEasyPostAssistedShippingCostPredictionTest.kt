package com.faire.shipping.estimates

import com.faire.address.AddressFixtures.CANADA_ADDRESS
import com.faire.address.AddressFixtures.USA_ADDRESS
import com.faire.address.Country
import com.faire.common.ResourceReader
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.admin.ReviewQueue
import com.faire.proto.admin.RuleResult
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Address
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.risk.RuleResultKinesisRecorder
import com.faire.risk.RuleRunner
import com.faire.risk.RuleTester
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRuleParameter
import com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules.OfflineModelEasyPostRatesRule
import com.faire.shipping.estimates.actions.GetShippingEstimatesRPCAction
import com.faire.shipping.proto.ShippingProductOptionInfo
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.offset
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import kotlin.math.cbrt
import org.joda.money.CurrencyUnit as JodaCurrencyUnit

/**
 * Tests for the offline EasyPost-assisted shipping cost prediction path (OfflineModelEasyPostRatesRule).
 * Uses EASYPOST_GUARANTEED_FULL so the async job is published next to the online EasyPost call.
 * Assertions read ASYNC_RUN_ID results so they still cover OfflineModelEasyPostRatesRule only.
 */
@TagProductArea(ProductArea.SHIPPING)
@Disabled("Async scored models are empty after checkout serves v5")
@MiskTest(startService = true)
internal class OfflineEasyPostAssistedShippingCostPredictionTest {
    @MiskTestModule
    private val module = TestShippingCostEstimationModule()

    @Inject
    private lateinit var action: GetShippingEstimatesRPCAction

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var shippingCostTester: ShippingCostTester

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var ruleResultsKinesisRecorder: RuleResultKinesisRecorder

    @Inject
    private lateinit var easyPostRatesFixtures: EasyPostRatesFixtures

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var ruleTester: RuleTester

    @Inject
    private lateinit var offlineModelEasyPostRatesRule: OfflineModelEasyPostRatesRule

    @Inject
    private lateinit var fixture: ShippingEstimateRequestFixture

    private lateinit var product: ShippingProductOptionInfo
    private lateinit var brand: EstimateBrand
    private lateinit var retailer: EstimateRetailer

    private fun diagnostic(baseName: String): String =
        ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName(baseName)

    @BeforeEach
    fun setup() {
        brand = fixture.createBrand(originAddress = CANADA_ADDRESS)
        product = fixture.createProductOption(brand)
        retailer = fixture.createRetailer(USA_ADDRESS)
        shippingCostTester.setupShippingCosts(brand.token, listOf(Country.USA))

        settingsMutator.writeSingleValue(
            setting = ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            value = gson.fromJson(ResourceReader.read("swf/carrier_accounts.json")),
        )
    }

    @Test
    fun `rule results are properly recorded`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedShippingCostValue = 132.0,
            mockEasyPost = false,
        )

        repeat(2) {
            easyPostRatesFixtures.mockSingleEasyPostResponse(
                retailer = retailer,
                brand = brand,
                rates = listOf(
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "FedEx",
                        service = "Ground",
                        rate = moneyOf(1_00L, CurrencyUnit.USD),
                        listRate = moneyOf(2_00L, CurrencyUnit.USD),
                        retailRate = moneyOf(3_00L, CurrencyUnit.USD),
                        deliveryDays = 10,
                    ),
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "USPS",
                        service = "Priority",
                        rate = moneyOf(100_00L, CurrencyUnit.USD),
                        listRate = moneyOf(200_00L, CurrencyUnit.USD),
                        retailRate = moneyOf(300_00L, CurrencyUnit.USD),
                        deliveryDays = 1,
                    ),
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "FedEx",
                        service = "SomeRandomService",
                        rate = moneyOf(0L, CurrencyUnit.USD),
                        listRate = moneyOf(0L, CurrencyUnit.USD),
                        retailRate = moneyOf(400_00L, CurrencyUnit.USD),
                        deliveryDays = 32_000,
                    ),
                ),
            )
        }

        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // Per-carrier-service rate features emitted for every rate — including SomeRandomService (1f: individual
        // rates for all carriers returned by EP must be logged, not just a hardcoded subset)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}faire_usps_priority_rate", 100_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}faire_fedex_ground_rate", 1_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}faire_fedex_somerandomservice_rate", 0_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}list_usps_priority_rate", 200_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}list_fedex_ground_rate", 2_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}list_fedex_somerandomservice_rate", 0_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}retail_usps_priority_rate", 300_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}retail_fedex_ground_rate", 3_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}retail_fedex_somerandomservice_rate", 400_00.0)
        ruleTester.assertValue(
            ruleResults,
            "${ShippingCostTester.ASYNC_MODEL_PREFIX}adjusted_usps_priority_rate",
            100_00.0,
        ) // USPS has no discount
        ruleTester.assertValue(
            ruleResults,
            "${ShippingCostTester.ASYNC_MODEL_PREFIX}adjusted_fedex_ground_rate",
            1_50.0,
        ) // 50% discount on FedEx
        ruleTester.assertValue(
            ruleResults,
            "${ShippingCostTester.ASYNC_MODEL_PREFIX}adjusted_fedex_somerandomservice_rate",
            0_00.0,
        )

        // Min/max across all returned rates includes SomeRandomService
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}faire_min_rate", 0_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}faire_max_rate", 100_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}list_min_rate", 0_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}list_max_rate", 200_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}retail_min_rate", 3_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}retail_max_rate", 400_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}adjusted_min_rate", 0_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}adjusted_max_rate", 100_00.0)

        // Delivery times across all services
        ruleTester.assertValue(ruleResults, "min_delivery_duration_days", 1.0)
        ruleTester.assertValue(ruleResults, "max_delivery_duration_days", 32_000.0)

        // Regression guard: selected_carriers_* features must not exist (removed in Phase 1e)
        assertThat(ruleResults).noneMatch { it.featureName?.contains("selected_carriers") == true }
    }

    @Test
    fun `handling fees are properly added when feature is live`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            mockEasyPost = false,
        )

        repeat(2) {
            easyPostRatesFixtures.mockSingleEasyPostResponse(
                retailer = retailer,
                brand = brand,
                rates = listOf(
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "USPS",
                        service = "Priority",
                        rate = moneyOf(100_00L, CurrencyUnit.USD),
                        listRate = moneyOf(200_00L, CurrencyUnit.USD),
                        retailRate = moneyOf(300_00L, CurrencyUnit.USD),
                        deliveryDays = 1,
                    ),
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "FedEx",
                        service = "Ground",
                        rate = moneyOf(1_00L, CurrencyUnit.USD),
                        listRate = moneyOf(2_00L, CurrencyUnit.USD),
                        retailRate = moneyOf(3_00L, CurrencyUnit.USD),
                        deliveryDays = 10,
                    ),
                ),
            )
        }
        val handlingFees = 100.0
        shippingCostTester.insertFeatures(
            // add after product features are added
            shippingCostTester.brandFeatures(
                brand.token,
                mapOf(Pair("brand_past_10_swf_bos_avg_handling_fees", handlingFees)),
            ),
        )
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.assertValue(
            ruleResults,
            "${ShippingCostTester.ASYNC_MODEL_PREFIX}adjusted_min_rate_plus_handling_fees",
            1_50.0 + handlingFees,
        )
    }

    @Test
    fun `handling fees are properly added when feature is not live`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            mockEasyPost = false,
        )

        repeat(2) {
            easyPostRatesFixtures.mockSingleEasyPostResponse(
                retailer = retailer,
                brand = brand,
                rates = listOf(
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "USPS",
                        service = "Priority",
                        rate = moneyOf(10_00L, CurrencyUnit.USD),
                        listRate = moneyOf(20_00L, CurrencyUnit.USD),
                        retailRate = moneyOf(30_00L, CurrencyUnit.USD),
                        deliveryDays = 1,
                    ),
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "FedEx",
                        service = "Ground",
                        rate = moneyOf(1_00L, CurrencyUnit.USD),
                        listRate = moneyOf(2_00L, CurrencyUnit.USD),
                        retailRate = moneyOf(3_00L, CurrencyUnit.USD),
                        deliveryDays = 10,
                    ),
                ),
            )
        }

        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.assertValue(
            ruleResults,
            "${ShippingCostTester.ASYNC_MODEL_PREFIX}adjusted_min_rate_plus_handling_fees",
            null,
        )
    }

    @Test
    fun `v3 configuration correctly generates parcels with single parcel`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 15.5,
            predictedVolumeValue = 1050.0,
            predictedParcelsValue = 1.1,
            easyPostMockCount = 2,
        )

        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // Verify weight, volume, and parcel predictions
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_prediction_lb"), 15.5)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("volume_prediction_cubic_inches"), 1050.0)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("parcel_prediction"), 1.0) // rounding takes place

        // Verify per-parcel metrics
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_per_parcel_lb"), 15.5)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("dimension_per_parcel_inches"), cbrt(1050.0))
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("number_of_parcels"), 1.0)

        // Verify that no rules failed (only V3 is configured)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(0)
    }

    @Test
    fun `v3 configuration correctly generates parcels with multiple parcels`() {
        // predictedParcelsValue 2.2 rounds to 2 parcels, requiring 2 shipments in the EP mock
        // so that the rate intersection across all shipments is non-empty
        repeat(2) {
            easyPostRatesFixtures.mockSingleEasyPostResponse(
                retailer = retailer,
                brand = brand,
                rates = listOf(
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "USPS",
                        service = "Priority",
                        rate = moneyOf(10_00L, CurrencyUnit.USD),
                        deliveryDays = 1,
                    ),
                ),
                numberOfShipments = 2,
            )
        }
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 15.5,
            predictedVolumeValue = 1050.0,
            predictedParcelsValue = 2.2,
            mockEasyPost = false,
        )

        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // Verify predictions with rounding
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_prediction_lb"), 15.5)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("volume_prediction_cubic_inches"), 1050.0)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("parcel_prediction"), 2.0) // rounding takes place

        // Verify per-parcel metrics are divided correctly
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_per_parcel_lb"), 7.75)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("dimension_per_parcel_inches"), cbrt(525.0))
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("number_of_parcels"), 2.0) // rounding takes place

        // Verify that no rules failed (only V3 is configured)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(0)
    }

    @Test
    fun `v3 configuration applies weight guardrail correctly`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 0.01,
            predictedVolumeValue = 1050.0,
            predictedParcelsValue = 1.1,
            easyPostMockCount = 2,
        )

        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_prediction_lb"), 0.25) // hit the cap
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("volume_prediction_cubic_inches"), 1050.0)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("parcel_prediction"), 1.0) // rounding takes place
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_per_parcel_lb"), 0.25)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("dimension_per_parcel_inches"), cbrt(1050.0))
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("number_of_parcels"), 1.0) // rounding takes place

        // Verify that no rules failed (only V3 is configured)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(0)
    }

    @Test
    fun `v3 configuration applies volume guardrail correctly`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 15.5,
            predictedVolumeValue = 100.5,
            predictedParcelsValue = 1.1,
            easyPostMockCount = 2,
        )

        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_prediction_lb"), 15.5)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("volume_prediction_cubic_inches"), 144.0) // hit the cap
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("parcel_prediction"), 1.0) // rounding takes place
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_per_parcel_lb"), 15.5)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("dimension_per_parcel_inches"), cbrt(144.0))
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("number_of_parcels"), 1.0) // rounding takes place

        // Verify that no rules failed (only V3 is configured)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(0)
    }

    @Test
    fun `v3 configuration applies parcel count guardrail correctly`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 15.5,
            predictedVolumeValue = 1050.0,
            predictedParcelsValue = 0.3,
            easyPostMockCount = 2,
        )

        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_prediction_lb"), 15.5)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("volume_prediction_cubic_inches"), 1050.0)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("parcel_prediction"), 1.0) // was mapped to 1
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_per_parcel_lb"), 15.5)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("dimension_per_parcel_inches"), cbrt(1050.0))
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("number_of_parcels"), 1.0) // was mapped to 1

        // Verify that no rules failed (only V3 is configured)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(0)
    }

    @Test
    fun `v3 configuration applies max parcel weight guardrail correctly`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 200.0, // Will exceed MAX_ACCEPTABLE_PARCEL_WEIGHT_LB (149.99)
            predictedVolumeValue = 1050.0,
            predictedParcelsValue = 1.0,
            easyPostMockCount = 2,
        )
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // Per-parcel weight should be capped at maximum
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_per_parcel_lb"), 149.99)

        // Verify that no rules failed (only V3 is configured)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(0)
    }

    @Test
    fun `rule fails gracefully when origin is missing`() {
        val ruleResults = offlineModelEasyPostRatesRule.evaluate(
            parameter = ratesAssistedRuleParameter(
                destination = USA_ADDRESS,
                origin = null,
            ),
        )

        // Verify that only one rule failed
        ruleTester.assertValue(ruleResults, "origin_is_missing", 1.0)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(1)
    }

    @Test
    fun `async logs empty parcels for the async packing version`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 15.5,
            predictedVolumeValue = 1050.0,
            predictedParcelsValue = 1.0,
            easyPostMockCount = 2,
        )
        shippingCostTester.predictValueForSpecificModel(
            ShippingCostTester.ASYNC_EASYPOST_PACKING.brandOrderModelSet.parcelsModel.modelFilenamePrefix,
            null,
        )

        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.assertValue(
            ruleResults,
            diagnostic("parcels_are_empty"),
            1.0,
        )
        assertThat(ruleResults).noneMatch { it.featureName?.startsWith(ShippingCostTester.ASYNC_MODEL_PREFIX) == true }
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(1)
    }

    @Test
    fun `rule fails gracefully when product-level v3 features are missing`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 10.0,
            predictedVolumeValue = 200.0,
            predictedParcelsValue = 1.1,
            easyPostMockCount = 2,
        )
        shippingCostTester.deleteFeatureStoreData() // remove product-level v3 features
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // Verify that v3 rules failed and diagnostics are emitted (offline mode uses only V3)
        ruleTester.assertValue(ruleResults, "product_weight_prediction_missing_v3", 1.0)
        ruleTester.assertValue(ruleResults, "product_volume_prediction_missing_v3", 1.0)
        ruleTester.assertValue(ruleResults, "pct_items_with_missing_product_weight_v3", 1.0)
        ruleTester.assertValue(ruleResults, "pct_items_with_missing_product_volume_v3", 1.0)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(2)
    }

    @Test
    fun `rule emits unweighted missing percentages when some product features are missing`() {
        val productWithWeightAndDimensions = product
        val productWithWeightOnly = fixture.createProductOption(brand, quantity = 3L)
        val productWithMissingFeatureEntry = fixture.createProductOption(brand, quantity = 2L)

        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(
                productWithWeightAndDimensions,
                productWithWeightOnly,
                productWithMissingFeatureEntry,
            ),
            predictedWeightValue = 10.0,
            predictedVolumeValue = 200.0,
            predictedParcelsValue = 1.1,
            easyPostMockCount = 2,
        )
        // Overwrite feature-store rows to force mixed missingness:
        // - productWithWeightAndDimensions has both features
        // - productWithWeightOnly is missing dims
        // - productWithMissingFeatureEntry has no feature-store row
        shippingCostTester.deleteFeatureStoreData()
        shippingCostTester.insertFeatures(
            shippingCostTester.productOptionFeatures(
                productWithWeightAndDimensions,
                mapOf(
                    ShippingCostTester.PRODUCT_OPTION_WEIGHT_MODEL_V3 to 10.0,
                    ShippingCostTester.PRODUCT_OPTION_VOLUME_MODEL_V3 to 125.0,
                ),
            ),
            shippingCostTester.productOptionFeatures(
                productWithWeightOnly,
                mapOf(
                    ShippingCostTester.PRODUCT_OPTION_WEIGHT_MODEL_V3 to 11.0,
                ),
            ),
        )

        estimate(
            products = listOf(productWithWeightAndDimensions, productWithWeightOnly, productWithMissingFeatureEntry),
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // 3 distinct product options: 1 has both, 1 missing dims only, 1 missing all (no feature-store row).
        // Unweighted: weight missing = 1/3, dims missing = 2/3.
        ruleTester.assertValue(ruleResults, "product_weight_prediction_missing_v3", 1.0)
        ruleTester.assertValue(ruleResults, "product_volume_prediction_missing_v3", 1.0)
        assertThat(featureValue(ruleResults, "pct_items_with_missing_product_weight_v3"))
            .isCloseTo(0.3333333333, offset(0.0001))
        assertThat(featureValue(ruleResults, "pct_items_with_missing_product_volume_v3"))
            .isCloseTo(0.6666666666, offset(0.0001))
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(2)
    }

    @Test
    fun `rule fails gracefully when destination is missing`() {
        val ruleResults = offlineModelEasyPostRatesRule.evaluate(
            parameter = ratesAssistedRuleParameter(
                destination = null,
                origin = CANADA_ADDRESS,
            ),
        )

        ruleTester.assertValue(ruleResults, "destination_is_missing", 1.0)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(1)
    }

    @Test
    fun `rule records product feature failures before carriers missing`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 10.0,
            predictedVolumeValue = 200.0,
            predictedParcelsValue = 1.1,
            easyPostMockCount = 2,
        )
        shippingCostTester.deleteFeatureStoreData() // forces product feature missing path
        settingsMutator.writeSingleValue(
            setting = ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            value = listOf(),
        )
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.assertValue(ruleResults, "product_weight_prediction_missing_v3", 1.0)
        ruleTester.assertValue(ruleResults, "product_volume_prediction_missing_v3", 1.0)
        assertThat(ruleResults).noneMatch { it.featureName == "easypost_carriers_are_missing" }
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(2)
    }

    @Test
    fun `rule fails gracefully when only weight prediction is missing`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 10.0,
            predictedVolumeValue = 200.0,
            predictedParcelsValue = 1.1,
            easyPostMockCount = 2,
        )
        // Override with only volume features — weight V3 feature is absent, making the weight aggregate null
        shippingCostTester.deleteFeatureStoreData()
        shippingCostTester.insertFeatures(
            shippingCostTester.productOptionFeatures(
                product,
                mapOf(ShippingCostTester.PRODUCT_OPTION_VOLUME_MODEL_V3 to 125.0),
            ),
        )
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.assertValue(ruleResults, "product_weight_prediction_missing_v3", 1.0)
        assertThat(ruleResults).noneMatch { it.featureName == "product_volume_prediction_missing_v3" }
        ruleTester.assertValue(ruleResults, "pct_items_with_missing_product_weight_v3", 1.0)
        ruleTester.assertValue(ruleResults, "pct_items_with_missing_product_volume_v3", 0.0)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(1)
    }

    @Test
    fun `rule fails gracefully when only volume prediction is missing`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 10.0,
            predictedVolumeValue = 200.0,
            predictedParcelsValue = 1.1,
            easyPostMockCount = 2,
        )
        // Override with only weight features — volume V3 feature is absent, making the dimension aggregate null
        shippingCostTester.deleteFeatureStoreData()
        shippingCostTester.insertFeatures(
            shippingCostTester.productOptionFeatures(
                product,
                mapOf(ShippingCostTester.PRODUCT_OPTION_WEIGHT_MODEL_V3 to 10.0),
            ),
        )
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.assertValue(ruleResults, "product_volume_prediction_missing_v3", 1.0)
        assertThat(ruleResults).noneMatch { it.featureName == "product_weight_prediction_missing_v3" }
        ruleTester.assertValue(ruleResults, "pct_items_with_missing_product_weight_v3", 0.0)
        ruleTester.assertValue(ruleResults, "pct_items_with_missing_product_volume_v3", 1.0)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(1)
    }

    @Test
    fun `rule successfully calls EasyPost with valid v3 predictions`() {
        repeat(2) {
            easyPostRatesFixtures.mockSingleEasyPostResponse(
                retailer = retailer,
                brand = brand,
                rates = listOf(
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "USPS",
                        service = "Priority",
                        rate = moneyOf(100_00L, CurrencyUnit.USD),
                        listRate = moneyOf(200_00L, CurrencyUnit.USD),
                        retailRate = moneyOf(300_00L, CurrencyUnit.USD),
                        deliveryDays = 1,
                    ),
                ),
            )
        }
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 15.5,
            predictedVolumeValue = 1050.0,
            predictedParcelsValue = 1.1,
            mockEasyPost = false,
        )
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // Should have successfully called EasyPost (no failure flag)
        assertThat(ruleResults).noneMatch { it.featureName == "easy_post_call_failed" }

        // Should have rate information
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.ASYNC_MODEL_PREFIX}faire_usps_priority_rate", 100_00.0)

        // Verify that no rules failed (only V3 is configured)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(0)
    }

    @Test
    fun `rule records failure when EasyPost call fails`() {
        // Mock EasyPost to fail
        repeat(2) { easyPostRatesFixtures.enqueueEasyPostFailure() }
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            mockEasyPost = false,
        )
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // Should record EasyPost failure (only one failure - from V3 config)
        ruleTester.assertValue(ruleResults, "easy_post_call_failed", 1.0)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(1)
    }

    @Test
    fun `rule fails gracefully when no EasyPost carriers are configured`() {
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 15.5,
            predictedVolumeValue = 1050.0,
            predictedParcelsValue = 1.1,
            easyPostMockCount = 2,
        )
        // Clear carrier accounts so no carriers are available
        settingsMutator.writeSingleValue(
            setting = ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            value = listOf(),
        )
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // Verify that the carrier missing rule failed
        ruleTester.assertValue(ruleResults, "easypost_carriers_are_missing", 1.0)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(1)

        // Verify that no v4-prefixed (EasyPost-based) rate information was produced since carriers were not available
        // Verify no prefixed EasyPost rate results were produced
        assertThat(ruleResults).noneMatch { it.featureName?.startsWith(ShippingCostTester.ASYNC_MODEL_PREFIX) == true }
    }

    @Test
    fun `rule fails gracefully when EasyPost returns empty rates`() {
        repeat(2) {
            easyPostRatesFixtures.mockSingleEasyPostResponse(
                retailer = retailer,
                brand = brand,
                rates = listOf(),
            )
        }
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 15.5,
            predictedVolumeValue = 1050.0,
            predictedParcelsValue = 1.1,
            mockEasyPost = false,
        )
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // Verify the empty rates fail rule was triggered
        ruleTester.assertValue(ruleResults, "easypost_rates_are_empty", 1.0)
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(1)

        // Verify no prefixed EasyPost rate results were produced
        assertThat(ruleResults).noneMatch { it.featureName?.startsWith(ShippingCostTester.ASYNC_MODEL_PREFIX) == true }
    }

    @Test
    fun `offline mode evaluates model configuration`() {
        // predictedParcelsValue 3.0 rounds to 3 parcels, requiring 3 shipments in the EP mock
        // so that the rate intersection across all shipments is non-empty
        repeat(2) {
            easyPostRatesFixtures.mockSingleEasyPostResponse(
                retailer = retailer,
                brand = brand,
                rates = listOf(
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "USPS",
                        service = "Priority",
                        rate = moneyOf(10_00L, CurrencyUnit.USD),
                        deliveryDays = 1,
                    ),
                ),
                numberOfShipments = 3,
            )
        }
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brand,
            products = listOf(product),
            predictedWeightValue = 20.0,
            predictedVolumeValue = 1500.0,
            predictedParcelsValue = 3.0,
            mockEasyPost = false,
        )
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ASYNC_RUN_ID }

        // Verify only V3 results are present (offline mode uses only V3)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("weight_prediction_lb"), 20.0)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("volume_prediction_cubic_inches"), 1500.0)
        ruleTester.assertValue(ruleResults, ShippingCostTester.ASYNC_EASYPOST_PACKING.diagnosticFeatureName("parcel_prediction"), 3.0)

        // Verify no V2 results are present
        assertThat(ruleResults).noneMatch { it.featureName == "weight_prediction_lb_v2" }
        assertThat(ruleResults).noneMatch { it.featureName == "volume_prediction_cubic_inches_v2" }
        assertThat(ruleResults).noneMatch { it.featureName == "parcel_prediction_v2" }

        // check that there are no failures in RuleResults
        val totalFailures = ruleResults.count { it.decision == RuleResult.Decision.FAIL }
        assertThat(totalFailures).isEqualTo(0)
    }

    private fun estimate(
        shippingEstimatePolicy: ShippingEstimatePolicy,
        products: List<ShippingProductOptionInfo> = listOf(product),
    ) {
        action.GetShippingEstimates(
            fixture.request(
                retailer = retailer,
                brands = listOf(brand),
                inferenceUnits = listOf(fixture.inferenceUnit(brand, products)),
                shippingEstimatePolicy = shippingEstimatePolicy,
            ),
        )
    }

    private fun featureValue(ruleResults: List<RuleResult>, featureName: String): Double {
        return ruleResults.firstOrNull { it.featureName == featureName }?.featureValue
            ?: throw AssertionError("Missing feature: $featureName")
    }

    private fun ratesAssistedRuleParameter(
        destination: Address?,
        origin: Address?,
    ): RatesAssistedShippingCostPredictionRuleParameter {
        return RatesAssistedShippingCostPredictionRuleParameter(
            parentToken = "parent_token",
            token = "token",
            retailerToken = retailer.token,
            predictionTime = clock.currentDateTime(),
            baseShippingCostRuleResults = listOf(),
            origin = origin,
            destination = destination,
            productOptionShippingInfoList = listOf(),
            brandToken = brand.token,
            productOptionFeatures = mapOf(),
            brandCurrency = JodaCurrencyUnit.USD,
            isInternal = false,
        )
    }
}
