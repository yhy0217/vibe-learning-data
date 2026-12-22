package com.faire.shipping.estimates

import com.faire.address.AddressFixtures
import com.faire.address.Country
import com.faire.common.ResourceReader
import com.faire.common.TokenType.ADDRESS
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.machine_learning.xgboost.FakeXGBoostModelRunner
import com.faire.core.money.moneyOf
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.admin.ReviewQueue
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.risk.RuleResultKinesisRecorder
import com.faire.risk.RuleTester
import com.faire.settings.SettingsMutator
import com.faire.settings.ShipWithFaireSetting
import com.faire.shipments.CoreShipmentSetting.ENABLE_ASYNC_EASYPOST_JOB
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.cost_prediction.rate_based_estimates.GenerateRatesAssistedShippingCostPredictionJob
import com.faire.shipping.estimates.actions.GetShippingEstimatesRPCAction
import com.faire.shipping.proto.ShippingProductOptionInfo
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.joda.money.CurrencyUnit as JodaCurrencyUnit

/**
 * Tests for when the async EasyPost job should run
 */
@TagProductArea(ProductArea.SHIPPING)
@MiskTest(startService = true)
internal class AsyncRatesCollectionJobTest {
    @MiskTestModule
    private val module = TestShippingCostEstimationModule()

    @Inject
    private lateinit var action: GetShippingEstimatesRPCAction

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shippingCostTester: ShippingCostTester

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var ruleResultsKinesisRecorder: RuleResultKinesisRecorder

    @Inject
    private lateinit var easyPostRatesFixtures: EasyPostRatesFixtures

    @Inject
    private lateinit var ruleTester: RuleTester

    @Inject
    private lateinit var xGBoostModelRunner: FakeXGBoostModelRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var fixture: ShippingEstimateRequestFixture

    private lateinit var product: ShippingProductOptionInfo
    private lateinit var brand: EstimateBrand
    private lateinit var retailer: EstimateRetailer

    @BeforeEach
    fun setup() {
        brand = fixture.createBrand(originAddress = AddressFixtures.CANADA_ADDRESS)
        product = fixture.createProductOption(brand)
        retailer = fixture.createRetailer(AddressFixtures.USA_ADDRESS)
        shippingCostTester.setupShippingCosts(brand.token, listOf(Country.USA))
        settingsMutator.writeSingleValue(
            setting = ShipWithFaireSetting.SHIP_WITH_FAIRE_CARRIER_ACCOUNTS,
            value = gson.fromJson(ResourceReader.read("swf/carrier_accounts.json")),
        )

        shippingCostTester.deleteFeatureStoreData()
        xGBoostModelRunner.predictedValue = 132.0
        val packing = ShippingCostTester.ASYNC_EASYPOST_PACKING
        shippingCostTester.predictValueForSpecificModel(packing.brandOrderModelSet.weightModel.modelFilenamePrefix, 15.5)
        shippingCostTester.predictValueForSpecificModel(packing.brandOrderModelSet.volumeModel.modelFilenamePrefix, 1050.0)
        shippingCostTester.predictValueForSpecificModel(packing.brandOrderModelSet.parcelsModel.modelFilenamePrefix, 1.0)

        val easyPostRates = listOf(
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
        )
        repeat(2) {
            easyPostRatesFixtures.mockSingleEasyPostResponse(
                retailer = retailer,
                brand = brand,
                rates = easyPostRates,
            )
        }
    }

    @Test
    fun `async rule results are recorded when the estimate calls EasyPost`() {
        shippingCostTester.setProductFeatures(listOf(product))
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE).filter { it.runId == "async" }
        assertThat(ruleResults).isEmpty()
    }

    @Test
    fun `async job carries the brand origin and retailer destination`() {
        shippingCostTester.setProductFeatures(listOf(product))
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )

        val jobs = jobPublisher.publishedJobs<GenerateRatesAssistedShippingCostPredictionJob>()

        assertThat(jobs).isNotEmpty()
        assertThat(jobs).allSatisfy { job ->
            val originToken = job.originAddressToken
            val destinationToken = job.shippingAddress?.token
            assertThat(originToken).isEqualTo(brand.originAddress!!.token!!.toToken<ADDRESS>())
            assertThat(destinationToken).isEqualTo(retailer.address.token!!.toToken<ADDRESS>())
            assertThat(originToken).isNotEqualTo(destinationToken)

            transactor.callPrimaryReadOnly { session ->
                val origin = ShippingAddressQueries.findByToken(session, originToken!!)
                val destination = ShippingAddressQueries.findByToken(session, destinationToken!!)
                assertThat(origin.country).isEqualTo(Country.CAN)
                assertThat(origin.city).isEqualTo(AddressFixtures.CANADA_ADDRESS.city)
                assertThat(destination.country).isEqualTo(Country.USA)
                assertThat(destination.city).isEqualTo(AddressFixtures.USA_ADDRESS.city)
            }

            assertThat(job.brandCurrency).isEqualTo(JodaCurrencyUnit.USD)
            assertThat(job.isInternal).isFalse()
        }
    }

    @Test
    fun `rule results are not recorded when the estimate does not call EasyPost synchronously`() {
        shippingCostTester.setProductFeatures(listOf(product))
        estimate(shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY)
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE).filter { it.runId == "async" }
        assertThat(ruleResults).isEmpty()
    }

    @Test
    fun `rule results are not recorded when setting is disabled`() {
        settingsMutator.writeSingleValue(ENABLE_ASYNC_EASYPOST_JOB, false)
        estimate(
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_GUARANTEED_FULL,
        )
        jobPublisher.processAndClearJobs()
        ruleResultsKinesisRecorder.flush()
        val ruleResults = ruleTester.resultsInQueue(ReviewQueue.EASY_POST_SHIPPING_QUEUE).filter { it.runId == "async" }
        assertThat(ruleResults).isEmpty()
    }

    private fun estimate(shippingEstimatePolicy: ShippingEstimatePolicy) {
        action.GetShippingEstimates(
            fixture.request(
                retailer = retailer,
                brands = listOf(brand),
                inferenceUnits = listOf(fixture.inferenceUnit(brand, listOf(product))),
                shippingEstimatePolicy = shippingEstimatePolicy,
            ),
        )
    }
}
