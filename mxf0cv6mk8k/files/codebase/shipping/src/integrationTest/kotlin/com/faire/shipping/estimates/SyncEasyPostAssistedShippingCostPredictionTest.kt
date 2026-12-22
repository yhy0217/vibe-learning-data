package com.faire.shipping.estimates

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.common.ResourceReader
import com.faire.common.fromJson
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToGBP
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.money.FakeConversionRateRetriever
import com.faire.proto.admin.ReviewQueue
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.EstimatedShippingCostSource
import com.faire.proto.data.ShippingCostEstimate
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.machine_learning.XGBoostModelConfig
import com.faire.risk.RuleResultKinesisRecorder
import com.faire.risk.RuleRunner
import com.faire.risk.RuleTester
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.CoreShipmentSetting
import com.faire.shipments.CoreShipmentSetting.ENABLE_ASYNC_EASYPOST_JOB
import com.faire.shipments.CoreShipmentSetting.MAX_INFERENCE_UNITS_FOR_SYNC_EASYPOST_ASSISTED_ESTIMATES
import com.faire.shipments.SimplifiedShippingCostModels
import com.faire.shipments.VirtualPackerShippingCostModelArtifacts
import com.faire.shipments.VirtualPackerShippingCostModels
import com.faire.shipments.cost_prediction.ShippingEstimatePolicyExtensions
import com.faire.shipping.estimates.actions.GetShippingEstimatesRPCAction
import com.faire.shipping.proto.GetShippingEstimatesRequestResponse
import com.faire.shipping.proto.ShippingInferenceUnitItems
import com.faire.shipping.proto.ShippingProductOptionInfo
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.Action
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.GBP
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.Optional

private const val MIN_SHIPPING_COST_CENTS = 5_00L
private const val EASY_POST_ASSISTED_SHIPPING_COST_CENTS = 27_00L

@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class SyncEasyPostAssistedShippingCostPredictionTest {
    @MiskTestModule
    private val module = TestShippingCostEstimationModule()

    @Inject
    private lateinit var action: GetShippingEstimatesRPCAction

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var ruleResultsKinesisRecorder: RuleResultKinesisRecorder

    @Inject
    private lateinit var ruleTester: RuleTester

    @Inject
    private lateinit var shippingCostTester: ShippingCostTester

    @Inject
    private lateinit var easyPostRatesFixtures: EasyPostRatesFixtures

    @Inject
    private lateinit var conversionRateRetriever: FakeConversionRateRetriever

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var fixture: ShippingEstimateRequestFixture

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var product: ShippingProductOptionInfo
    private lateinit var brand: EstimateBrand
    private lateinit var retailer: EstimateRetailer

    @BeforeEach
    fun setup() {
        brand = fixture.createBrand()
        product = fixture.createProductOption(brand)
        retailer = fixture.createRetailer(AddressFixtures.USA_ADDRESS)
        shippingCostTester.setupShippingCosts(brand.token, listOf(Country.USA))
        settingsMutator.writeSingleValue(
            setting = ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            value = gson.fromJson(ResourceReader.read("swf/carrier_accounts.json")),
        )
        settingsMutator.writeSingleValue(
            setting = CoreShipmentSetting.MIN_SHIPPING_COST_PREDICTION_CENTS,
            value = MIN_SHIPPING_COST_CENTS,
        )
        settingsMutator.writeSingleValue(ENABLE_ASYNC_EASYPOST_JOB, true)
    }

    @Test
    fun `preload policies don't call EP synchronously when estimate would otherwise be easypost`() {
        brand = fixture.withOriginAddress(brand, AddressFixtures.USA_ADDRESS_CHICAGO)

        for (shippingEstimatePolicy in ShippingEstimatePolicyExtensions.PRELOAD_SHIPPING_POLICIES) {
            val response = estimate(
                shippingEstimatePolicy = shippingEstimatePolicy,
            )
            jobPublisher.processAndClearJobs()

            ruleResultsKinesisRecorder.flush()
            val initialResultsInQueue = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            assertThat(initialResultsInQueue).noneMatch { it.runId == RuleRunner.ONLINE_RUN_ID }
            assertThat(initialResultsInQueue).noneMatch { it.runId == RuleRunner.ASYNC_RUN_ID }

            // Ensures the estimate is deferred. The monolith maps this onto the line item's isLoading flag, which is
            // what mobile apps use to determine if they need to blur the line item
            assertThat(response.estimatedCostFor(brand).isDeferred).isTrue()
        }

        val globalShippingResults = ruleTester.resultsInQueue(ReviewQueue.GLOBAL_SHIPPING_COST_QUEUE)
        ruleTester.assertValue(globalShippingResults, "use_slow_easypost_prediction", 0.0)
        ruleTester.assertValue(globalShippingResults, "frontend_requested_switcher", 0.0)
    }

    @Test
    fun `rule results are run when appropriate shipping policy is passed in`() {
        brand = fixture.withOriginAddress(brand, AddressFixtures.USA_ADDRESS_CHICAGO)

        val initialResponse = estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()
        assertThat(initialResponse.estimatedCostFor(brand).expectedCost).isNotNull()

        ruleResultsKinesisRecorder.flush()
        val initialResultsInQueue = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
        assertThat(initialResultsInQueue).anyMatch { it.runId == RuleRunner.ONLINE_RUN_ID }
        assertThat(initialResultsInQueue).noneMatch { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.clearResults()

        val subsequentResponse = estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_PRELOAD,
        )
        jobPublisher.processAndClearJobs()
        assertThat(subsequentResponse.estimatedCostFor(brand).expectedCost).isNotNull()

        ruleResultsKinesisRecorder.flush()
        val subsequentResultsInQueue = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
        assertThat(subsequentResultsInQueue).noneMatch { it.runId == RuleRunner.ONLINE_RUN_ID }
        assertThat(subsequentResultsInQueue).noneMatch { it.runId == RuleRunner.ASYNC_RUN_ID }

        ruleTester.clearResults()

        val subsequentResponse2 = estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        assertThat(subsequentResponse2.estimatedCostFor(brand).expectedCost).isNotNull()

        ruleResultsKinesisRecorder.flush()
        val subsequentResultsInQueue2 = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
        assertThat(subsequentResultsInQueue2).anyMatch { it.runId == RuleRunner.ONLINE_RUN_ID }
        assertThat(subsequentResultsInQueue2).noneMatch { it.runId == RuleRunner.ASYNC_RUN_ID }
    }

    @Test
    fun `rule results are properly recorded`() {
        val modelEstimate = 1720.0
        val predictedWeightLb = 10.0
        val predictedVolumeInch3 = 200.0
        val predictedParcels = 1.0
        brand = fixture.withOriginAddress(brand, AddressFixtures.CANADA_ADDRESS)
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            predictedWeightValue = predictedWeightLb,
            predictedVolumeValue = predictedVolumeInch3,
            predictedParcelsValue = predictedParcels,
            predictedShippingCostValue = modelEstimate,
            brand = brand,
            products = listOf(product),
        )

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

        // Request a new estimate, confirm results are aligned with expectations
        val response = estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ONLINE_RUN_ID }

        with(response.estimatedCostFor(brand)) {
            assertThat(expectedCost).isEqualToUSD(modelEstimate.toLong())
            assertThat(source).isEqualTo(EstimatedShippingCostSource.EASY_POST_ASSISTED_MODEL_GENERATED)
        }

        // All rates
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}faire_usps_priority_rate", 10_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}faire_fedex_ground_rate", 1_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}list_usps_priority_rate", 20_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}list_fedex_ground_rate", 2_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}retail_usps_priority_rate", 30_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}retail_fedex_ground_rate", 3_00.0)
        ruleTester.assertValue(
            ruleResults,
            "${ShippingCostTester.MODEL_PREFIX}adjusted_usps_priority_rate",
            10_00.0,
        ) // USPS has no discount
        ruleTester.assertValue(
            ruleResults,
            "${ShippingCostTester.MODEL_PREFIX}adjusted_fedex_ground_rate",
            1_50.0,
        ) // 50% discount on usps

        // Min/max across category
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}faire_min_rate", 1_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}faire_max_rate", 10_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}list_min_rate", 2_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}list_max_rate", 20_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}retail_min_rate", 3_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}retail_max_rate", 30_00.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}adjusted_min_rate", 1_50.0)
        ruleTester.assertValue(ruleResults, "${ShippingCostTester.MODEL_PREFIX}adjusted_max_rate", 10_00.0)

        // Delivery times
        ruleTester.assertValue(ruleResults, "min_delivery_duration_days", 1.0)
        ruleTester.assertValue(ruleResults, "max_delivery_duration_days", 10.0)

        val globalShippingResults = ruleTester.resultsInQueue(ReviewQueue.GLOBAL_SHIPPING_COST_QUEUE)
        ruleTester.assertValue(globalShippingResults, "num_shipping_windows_in_cart", 1.0)
        ruleTester.assertValue(globalShippingResults, "num_brands_in_cart", 1.0)
        ruleTester.assertValue(globalShippingResults, "use_slow_easypost_prediction", 1.0)
        ruleTester.assertValue(globalShippingResults, "frontend_requested_switcher", 1.0)
        ruleTester.assertValue(globalShippingResults, "production_virtual_packer_predicted_usd_cents", modelEstimate)
        ruleTester.assertValue(globalShippingResults, "production_bo_weight_predicted_lb", predictedWeightLb)
        ruleTester.assertValue(globalShippingResults, "production_bo_volume_predicted_inch3", predictedVolumeInch3)
        ruleTester.assertValue(globalShippingResults, "production_bo_parcels_predicted", predictedParcels)
    }

    @Test
    fun `fsl-only virtual packer prefix with served packing is scored but checkout still uses live`() {
        val liveEstimate = 1720.0
        val fslOnlyPrefix = "virtual_packer_shipping_cost_retrain_fsl_only_fixture"
        val fslOnlyEstimate = 3333.0
        brand = fixture.withOriginAddress(brand, AddressFixtures.CANADA_ADDRESS)
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            predictedShippingCostValue = liveEstimate,
            brand = brand,
            products = listOf(product),
        )
        assertThat(VirtualPackerShippingCostModelArtifacts.byFileNamePrefix(fslOnlyPrefix)).isNull()
        shippingCostTester.addOnlineEasyPostModel(XGBoostModelConfig(modelFilenamePrefix = fslOnlyPrefix))
        shippingCostTester.predictValueForSpecificModel(fslOnlyPrefix, fslOnlyEstimate)

        val response = estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ONLINE_RUN_ID }

        with(response.estimatedCostFor(brand)) {
            assertThat(expectedCost).isEqualToUSD(liveEstimate.toLong())
            assertThat(source).isEqualTo(EstimatedShippingCostSource.EASY_POST_ASSISTED_MODEL_GENERATED)
        }
        ruleTester.assertValue(ruleResults, VirtualPackerShippingCostModels.live.modelFilenamePrefix, liveEstimate)
        ruleTester.assertValue(ruleResults, fslOnlyPrefix, fslOnlyEstimate)
    }

    @Test
    fun `predicted value gets converted to the retailer's currency`() {
        val modelEstimate = 1720.0
        val ukRetailer = fixture.createRetailer(AddressFixtures.UK_ADDRESS_LIVERPOOL, currency = GBP)
        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = ukRetailer,
            predictedShippingCostValue = modelEstimate,
            brand = brand,
            products = listOf(product),
        )

        shippingCostTester.setupShippingCosts(brand.token, listOf(Country.USA, Country.GBR))
        conversionRateRetriever.configureRate(USD, GBP, 0.8)

        easyPostRatesFixtures.mockSingleEasyPostResponse(
            retailer = ukRetailer,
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
        brand = fixture.withOriginAddress(brand, AddressFixtures.CANADA_ADDRESS)

        // Request a new estimate, confirm results are aligned with expectations
        val response = estimate(
            retailer = ukRetailer,
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)

        ruleTester.assertValue(
            ruleResults,
            VirtualPackerShippingCostModels.live.modelFilenamePrefix,
            modelEstimate,
        )

        val convertedEstimate = 0.8 * modelEstimate

        assertThat(response.estimatedCostFor(brand).expectedCost).isEqualToGBP(convertedEstimate.toLong())
    }

    @Test
    fun `fall back to non-EP estimate when EP call fails`() {
        settingsMutator.writeSingleValue(ENABLE_ASYNC_EASYPOST_JOB, false)
        shippingCostTester.predictValueForSpecificModel(
            ShippingCostTester.ACTIVE_ORDER_WEIGHT_MODEL,
            15.0,
        )
        shippingCostTester.predictValueForSpecificModel(
            ShippingCostTester.ACTIVE_ORDER_VOLUME_MODEL,
            100.0,
        )
        shippingCostTester.predictValueForSpecificModel(
            ShippingCostTester.ACTIVE_ORDER_PARCELS_MODEL,
            2.0,
        )
        shippingCostTester.predictValueForSpecificModel(
            VirtualPackerShippingCostModels.live.modelFilenamePrefix,
            1900.0, // add a prediction for the EP-based model to make sure we don't use it
        )
        shippingCostTester.predictValueForSpecificModel(
            SimplifiedShippingCostModels.live.modelFilenamePrefix,
            5.00,
        )

        shippingCostTester.setProductFeatures(listOf(product))

        brand = fixture.withOriginAddress(brand, AddressFixtures.CANADA_ADDRESS)

        easyPostRatesFixtures.enqueueEasyPostFailure()

        val response = estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()

        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
        ruleTester.assertValue(ruleResults, "easy_post_call_failed", 1.0)
        assertModelOnlyEstimate(response.estimatedCostFor(brand), expectedCostCents = 5_00L)
    }

    @Test
    fun `fall back to non-EP estimate when virtual packer v3 volume model is missing and hence parcel is empty`() {
        shippingCostTester.predictValueForSpecificModel(
            SimplifiedShippingCostModels.live.modelFilenamePrefix,
            5.00,
        )
        shippingCostTester.predictValueForSpecificModel(
            ShippingCostTester.ACTIVE_ORDER_WEIGHT_MODEL,
            10.0,
        )
        shippingCostTester.predictValueForSpecificModel(
            ShippingCostTester.ACTIVE_ORDER_PARCELS_MODEL,
            2.0,
        )
        shippingCostTester.predictValueForSpecificModel(
            VirtualPackerShippingCostModels.live.modelFilenamePrefix,
            1900.0, // add a prediction for the EP-based model to make sure we don't use it
        )
        shippingCostTester.setProductFeatures(listOf(product))

        brand = fixture.withOriginAddress(brand, AddressFixtures.CANADA_ADDRESS)

        easyPostRatesFixtures.enqueueEasyPostFailure()

        val response = estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()

        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ONLINE_RUN_ID }
        ruleTester.assertValue(ruleResults, ShippingCostTester.EASYPOST_PACKING.diagnosticFeatureName("parcels_are_empty"), 1.0)

        assertModelOnlyEstimate(response.estimatedCostFor(brand), expectedCostCents = 5_00L)
    }

    @Test
    fun `fall back to non-EP estimate when virtual packer v3 parcels model is missing and hence parcel is empty`() {
        shippingCostTester.predictValueForSpecificModel(
            SimplifiedShippingCostModels.live.modelFilenamePrefix,
            5.0,
        )
        // No inference available for the parcels model
        shippingCostTester.predictValueForSpecificModel(
            ShippingCostTester.ACTIVE_ORDER_WEIGHT_MODEL,
            10.0,
        )
        shippingCostTester.predictValueForSpecificModel(
            ShippingCostTester.ACTIVE_ORDER_VOLUME_MODEL,
            1900.0,
        )
        shippingCostTester.setProductFeatures(listOf(product))

        brand = fixture.withOriginAddress(brand, AddressFixtures.CANADA_ADDRESS)

        easyPostRatesFixtures.enqueueEasyPostFailure()

        val response = estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()

        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ONLINE_RUN_ID }
        ruleTester.assertValue(ruleResults, ShippingCostTester.EASYPOST_PACKING.diagnosticFeatureName("parcels_are_empty"), 1.0)

        assertModelOnlyEstimate(response.estimatedCostFor(brand), expectedCostCents = 5_00L)
    }

    @Test
    fun `fall back to non-EP estimate when virtual packer v3 weight model is missing and hence parcel is empty`() {
        shippingCostTester.predictValueForSpecificModel(
            SimplifiedShippingCostModels.live.modelFilenamePrefix,
            5.0,
        )
        // No inference available for the weight model
        shippingCostTester.predictValueForSpecificModel(
            ShippingCostTester.ACTIVE_ORDER_PARCELS_MODEL,
            1.0,
        )
        shippingCostTester.predictValueForSpecificModel(
            ShippingCostTester.ACTIVE_ORDER_VOLUME_MODEL,
            1900.0,
        )
        shippingCostTester.setProductFeatures(listOf(product))
        brand = fixture.withOriginAddress(brand, AddressFixtures.CANADA_ADDRESS)

        easyPostRatesFixtures.enqueueEasyPostFailure()

        val response = estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()

        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
            .filter { it.runId == RuleRunner.ONLINE_RUN_ID }
        ruleTester.assertValue(ruleResults, ShippingCostTester.EASYPOST_PACKING.diagnosticFeatureName("parcels_are_empty"), 1.0)

        assertModelOnlyEstimate(response.estimatedCostFor(brand), expectedCostCents = 5_00L)
    }

    @Test
    fun `call EP successfully when brand does not have an existing end shipper`() {
        shippingCostTester.predictValueForSpecificModel(
            SimplifiedShippingCostModels.live.modelFilenamePrefix,
            500.0,
        )
        shippingCostTester.predictValueForSpecificModel(
            VirtualPackerShippingCostModels.live.modelFilenamePrefix,
            1900.0, // add a prediction for the EP-based model to make sure we don't use it
        )
        easyPostRatesFixtures.mockSingleEasyPostResponse(
            retailer = retailer,
            brand = brand,
            rates = listOf(
                easyPostRatesFixtures.createEasyPostRate(
                    carrier = "USPS",
                    service = "Priority",
                    rate = moneyOf(1_00L, CurrencyUnit.USD),
                    listRate = moneyOf(2_00L, CurrencyUnit.USD),
                    retailRate = moneyOf(3_00L, CurrencyUnit.USD),
                    deliveryDays = 1,
                ),
            ),
        )

        brand = fixture.withOriginAddress(brand, AddressFixtures.USA_ADDRESS)

        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()

        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
        assertThat(ruleResults).noneMatch { it.featureName == "easy_post_call_failed" }
    }

    @Test
    fun `runs switcher on single-brand multi shipping window`() {
        val preorderShippingWindow = ShippingWindow(start = clock.currentDateTime().plusDays(1), durationDays = 7)
        val preorderProduct = fixture.createProductOption(
            brand,
            isPreorderable = true,
            shippingWindow = preorderShippingWindow,
        )

        brand = fixture.withOriginAddress(brand, AddressFixtures.USA_ADDRESS_CHICAGO)

        estimate(
            inferenceUnits = listOf(
                fixture.inferenceUnit(brand, listOf(product)),
                fixture.inferenceUnit(brand, listOf(preorderProduct), shippingWindow = preorderShippingWindow),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()

        ruleResultsKinesisRecorder.flush()
        val initialResultsInQueue = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE)
        assertThat(initialResultsInQueue).noneMatch { it.runId == RuleRunner.ASYNC_RUN_ID }

        val globalShippingResults = ruleTester.resultsInQueue(ReviewQueue.GLOBAL_SHIPPING_COST_QUEUE)
        ruleTester.assertValue(globalShippingResults, "num_shipping_windows_in_cart", 2.0)
        ruleTester.assertValue(globalShippingResults, "num_brands_in_cart", 1.0)
        ruleTester.assertValue(globalShippingResults, "use_slow_easypost_prediction", 1.0)
        ruleTester.assertValue(globalShippingResults, "frontend_requested_switcher", 1.0)
    }

    @Test
    fun `run switcher on multi-brand cart`() {
        val secondBrand = fixture.createBrand(originAddress = AddressFixtures.USA_ADDRESS_CHICAGO)
        val secondBrandProduct = fixture.createProductOption(secondBrand)
        shippingCostTester.setupShippingCosts(secondBrand.token, listOf(Country.USA))

        brand = fixture.withOriginAddress(brand, AddressFixtures.USA_ADDRESS_CHICAGO)

        estimate(
            brands = listOf(brand, secondBrand),
            inferenceUnits = listOf(
                fixture.inferenceUnit(brand, listOf(product)),
                fixture.inferenceUnit(secondBrand, listOf(secondBrandProduct)),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()

        ruleResultsKinesisRecorder.flush()
        val globalShippingResults = ruleTester.resultsInQueue(ReviewQueue.GLOBAL_SHIPPING_COST_QUEUE)
        ruleTester.assertValue(globalShippingResults, "use_slow_easypost_prediction", 1.0)
        ruleTester.assertValue(globalShippingResults, "frontend_requested_switcher", 1.0)
    }

    @Test
    fun `EasyPost shipping cost estimate is lower bounded`() {
        val testValue = -10.0
        val flooredValue = maxOf(testValue, MIN_SHIPPING_COST_CENTS.toDouble())

        brand = fixture.withOriginAddress(brand, AddressFixtures.CANADA_ADDRESS)

        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            predictedShippingCostValue = testValue,
            brand = brand,
            products = listOf(product),
        )

        val response = estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
        )
        jobPublisher.processAndClearJobs()

        assertThat(response.estimatedCostFor(brand).expectedCost?.amountCents).isEqualTo(flooredValue.toLong())
    }

    @Test
    fun `multi-brand estimate caps EasyPost-assisted sources at the configured inference unit limit`() {
        settingsMutator.writeSingleValue(MAX_INFERENCE_UNITS_FOR_SYNC_EASYPOST_ASSISTED_ESTIMATES, 2L)
        val brandsAndProducts = List(3) {
            val cappedBrand = fixture.createBrand(originAddress = AddressFixtures.USA_ADDRESS_CHICAGO)
            shippingCostTester.setupShippingCosts(cappedBrand.token, listOf(Country.USA))
            cappedBrand to fixture.createProductOption(cappedBrand)
        }
        val brands = brandsAndProducts.map { (cappedBrand, _) -> cappedBrand }

        shippingCostTester.prepareForShippingCostEasyPostEstimation(
            retailer = retailer,
            brand = brands.first(),
            products = brandsAndProducts.map { (_, cappedProduct) -> cappedProduct },
            predictedShippingCostValue = EASY_POST_ASSISTED_SHIPPING_COST_CENTS.toDouble(),
        )
        brands.drop(1).forEach { cappedBrand ->
            easyPostRatesFixtures.mockSingleEasyPostResponse(
                retailer = retailer,
                brand = cappedBrand,
                rates = listOf(
                    easyPostRatesFixtures.createEasyPostRate(
                        carrier = "USPS",
                        service = "Priority",
                        rate = moneyOf(10_00L, CurrencyUnit.USD),
                        listRate = moneyOf(20_00L, CurrencyUnit.USD),
                        retailRate = moneyOf(30_00L, CurrencyUnit.USD),
                        deliveryDays = 1,
                    ),
                ),
            )
        }

        val response = estimate(
            brands = brands,
            inferenceUnits = brandsAndProducts.map { (cappedBrand, cappedProduct) ->
                fixture.inferenceUnit(cappedBrand, listOf(cappedProduct))
            },
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()

        val estimates = brands.map { response.estimatedCostFor(it) }
        assertThat(estimates).hasSize(3)
        assertThat(estimates.count { it.source == EstimatedShippingCostSource.MODEL_GENERATED }).isEqualTo(1)
        val easyPostEstimates = estimates.filter {
            it.source == EstimatedShippingCostSource.EASY_POST_ASSISTED_MODEL_GENERATED
        }
        assertThat(easyPostEstimates).hasSize(2)
        for (estimate in easyPostEstimates) {
            assertThat(estimate.expectedCost).isEqualToUSD(EASY_POST_ASSISTED_SHIPPING_COST_CENTS)
        }
    }

    private fun estimate(
        shippingEstimatePolicy: ShippingEstimatePolicy,
        retailer: EstimateRetailer = this.retailer,
        brands: List<EstimateBrand> = listOf(brand),
        inferenceUnits: List<ShippingInferenceUnitItems> = listOf(fixture.inferenceUnit(brand, listOf(product))),
    ): GetShippingEstimatesRequestResponse {
        return actionScopedRequestInformationProvider.withRequestInformationOverride(
            enterActionScope = true,
            otherSeedMapData = mapOf(seedMapEntry(Optional.empty<Action>())),
        ) {
            action.GetShippingEstimates(
                fixture.request(
                    retailer = retailer,
                    brands = brands,
                    inferenceUnits = inferenceUnits,
                    shippingEstimatePolicy = shippingEstimatePolicy,
                ),
            )
        }
    }

    private fun assertModelOnlyEstimate(estimate: ShippingCostEstimate, expectedCostCents: Long) {
        with(estimate) {
            assertThat(expectedCost).isEqualToUSD(expectedCostCents)
            assertThat(source).isEqualTo(EstimatedShippingCostSource.MODEL_GENERATED)
        }
    }
}
