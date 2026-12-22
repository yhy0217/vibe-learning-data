package com.faire.shipping.fulfillment.task

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncBrandCaseMeasurementsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentUpdateProductCaseMeasurementsJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.tasks.TestTaskRunner
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobDimension
import com.faire.vendor.shipbob.models.ShipbobWeight
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val VENDOR_INVENTORY_ID = 2001L
private const val CASE_LENGTH = 12.0
private const val CASE_WIDTH = 9.0
private const val CASE_HEIGHT = 6.0
private const val CASE_WEIGHT = 2.5
private val EXPECTED_MEASUREMENTS = Measurements(
    massUnit = MassUnit.POUNDS,
    weight = CASE_WEIGHT,
    distanceUnit = DistanceUnit.INCHES,
    length = CASE_LENGTH,
    width = CASE_WIDTH,
    height = CASE_HEIGHT,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncCaseMeasurementsTaskIntegrationTest {
    @MiskTestModule
    private val module: Module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    @CrdbDefaultCustom
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var dbFulfillmentProductVendorMatchesFactory: DbFulfillmentProductVendorMatches.Factory

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @BeforeEach
    fun setup() {
        jobPublisher.clearAllJobs()
        shipbobServiceApi.clearInventoryLevels()
        shipbobServiceApi.clearBundleProducts()
        catalogsRPCServiceClient.clearRequests()
    }

    @Test
    fun `task publishes jobs that sync warehouse measurements`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(
                FulfillmentConfigType.PRODUCT_SYNC to true,
                FulfillmentConfigType.MEASUREMENTS_SYNC to true,
            ),
        )

        val product = actionScopedRequestInformationProvider.enteringActionScope {
            productBuilderProvider.get().build(brandToken = brandToken)
        }
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()
        transactor.callPrimary { session ->
            dbFulfillmentProductVendorMatchesFactory.create(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productToken = productToken,
                productOptionToken = optionToken,
                vendorProductId = VENDOR_INVENTORY_ID.toString(),
                vendorInventoryId = VENDOR_INVENTORY_ID.toString(),
                syncedAt = clock.currentDateTime(),
            )
        }
        shipbobServiceApi.addProductWithMeasurements(
            sku = optionToken.id,
            inventoryId = VENDOR_INVENTORY_ID,
            dimension = measuredDimension(),
            weight = measuredWeight(),
        )

        taskRunner.runTask<FulfillmentSyncCaseMeasurementsTask>()

        val publishedJobs = jobPublisher.publishedJobs<FulfillmentSyncBrandCaseMeasurementsJob>()
        assertThat(publishedJobs.map { it.brandToken }).containsExactly(brandToken)

        jobPublisher.processJobsOfType<FulfillmentSyncBrandCaseMeasurementsJob>()

        val productJobs = jobPublisher.publishedJobs<FulfillmentUpdateProductCaseMeasurementsJob>()
        assertThat(productJobs).hasSize(1)
        val productJob = productJobs.single()
        assertThat(productJob.brandToken).isEqualTo(brandToken)
        assertThat(productJob.productToken).isEqualTo(productToken)
        assertThat(productJob.updates).hasSize(1)
        with(productJob.updates.single()) {
            assertThat(productOptionToken).isEqualTo(optionToken)
            assertThat(caseMeasurements).isEqualTo(EXPECTED_MEASUREMENTS)
        }

        jobPublisher.processJobsOfType<FulfillmentUpdateProductCaseMeasurementsJob>()

        val requests = catalogsRPCServiceClient.takeRequests(
            CatalogsRPCServiceClient::UpdateProduct,
        )
        assertThat(requests).hasSize(1)
        val requestProduct = requests.single().product!!
        assertThat(requestProduct.token).isEqualTo(productToken.id)
        assertThat(requestProduct.updateMask!!.paths).containsExactly("options")
        assertThat(requests.single().source!!.createdWith).isEqualTo(Product.CreatedWith.FULFILLED_BY_FAIRE)
        assertThat(requestProduct.options).hasSize(1)
        with(requestProduct.options.single()) {
            assertThat(token).isEqualTo(optionToken.id)
            assertThat(caseMeasurements).isEqualTo(EXPECTED_MEASUREMENTS)
            assertThat(updateMask!!.paths).containsExactly("caseMeasurements")
        }
    }

    @Test
    fun `task publishes no jobs when measurements sync is disabled`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(
                FulfillmentConfigType.PRODUCT_SYNC to true,
                FulfillmentConfigType.MEASUREMENTS_SYNC to false,
            ),
        )

        taskRunner.runTask<FulfillmentSyncCaseMeasurementsTask>()

        assertThat(jobPublisher.publishedJobs<FulfillmentSyncBrandCaseMeasurementsJob>()).isEmpty()
    }

    @Test
    fun `task publishes no jobs when product sync is disabled`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(
                FulfillmentConfigType.PRODUCT_SYNC to false,
                FulfillmentConfigType.MEASUREMENTS_SYNC to true,
            ),
        )

        taskRunner.runTask<FulfillmentSyncCaseMeasurementsTask>()

        assertThat(jobPublisher.publishedJobs<FulfillmentSyncBrandCaseMeasurementsJob>()).isEmpty()
    }

    @Test
    fun `task publishes no jobs when shipbob auth is expired`() {
        val brandToken = Token.generate<BRAND>()
        fulfillmentTestHelper.simulateBrandOnboarding(
            brandToken = brandToken,
            refreshTokenExpiresAt = clock.currentDateTime().minusDays(1),
        )
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(
                FulfillmentConfigType.PRODUCT_SYNC to true,
                FulfillmentConfigType.MEASUREMENTS_SYNC to true,
            ),
        )

        taskRunner.runTask<FulfillmentSyncCaseMeasurementsTask>()

        assertThat(jobPublisher.publishedJobs<FulfillmentSyncBrandCaseMeasurementsJob>()).isEmpty()
    }

    private fun measuredDimension(): ShipbobDimension = ShipbobDimension(
        length = CASE_LENGTH,
        width = CASE_WIDTH,
        height = CASE_HEIGHT,
        unit = "inch",
        source = "ShipbobScan",
        isLocked = false,
    )

    private fun measuredWeight(): ShipbobWeight = ShipbobWeight(weight = CASE_WEIGHT, unit = "lb")
}
