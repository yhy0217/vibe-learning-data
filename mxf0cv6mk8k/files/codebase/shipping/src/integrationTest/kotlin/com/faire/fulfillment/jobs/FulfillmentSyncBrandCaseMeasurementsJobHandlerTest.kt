package com.faire.fulfillment.jobs

import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncBrandCaseMeasurementsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentUpdateProductCaseMeasurementsJob
import com.faire.shipping.fulfillment.persistence.FulfillmentProductVendorMatchDbSeeder
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.faire.vendor.shipbob.models.ShipbobDimension
import com.faire.vendor.shipbob.models.ShipbobWeight
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val VENDOR_INVENTORY_ID_BASE = 1001L
private const val LIST_PRODUCTS_BATCH_SIZE = 100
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
internal class FulfillmentSyncBrandCaseMeasurementsJobHandlerTest {
    @MiskTestModule
    private val module: Module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var syncBrandJobHandler: FulfillmentSyncBrandCaseMeasurementsJobHandler

    @Inject
    private lateinit var updateProductJobHandler: FulfillmentUpdateProductCaseMeasurementsJobHandler

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var fulfillmentProductVendorMatchDbSeeder: FulfillmentProductVendorMatchDbSeeder

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @BeforeEach
    fun setup() {
        catalogsRPCServiceClient.clearRequests()
        jobPublisher.clearAllJobs()
    }

    @Test
    fun `applies published jobs through the product handler`() {
        val brandToken = Token.generate<BRAND>()
        val (productToken, optionToken) = onboardBrandWithProduct(brandToken)
        seedVendorMatch(productToken, optionToken, VENDOR_INVENTORY_ID_BASE + 1)
        addShipbobProductWithCaseMeasurements(optionToken.id, VENDOR_INVENTORY_ID_BASE + 1)

        handle(brandToken)
        val productJobs = handlePublishedProductJobs()

        assertThat(productJobs).hasSize(1)
        val productJob = productJobs.single()
        with(productJob) {
            assertThat(this.brandToken).isEqualTo(brandToken)
            assertThat(this.productToken).isEqualTo(productToken)
            assertThat(updates).hasSize(1)
        }
        with(productJob.updates.single()) {
            assertThat(productOptionToken).isEqualTo(optionToken)
            assertThat(caseMeasurements).isEqualTo(EXPECTED_MEASUREMENTS)
        }
        val updateProductRequests = catalogsRPCServiceClient.takeRequests(
            CatalogsRPCServiceClient::UpdateProduct,
        )
        assertThat(updateProductRequests).hasSize(1)
        val updateProductRequest = updateProductRequests.single()
        with(updateProductRequest) {
            assertThat(product!!.token).isEqualTo(productToken.id)
            assertThat(product!!.updateMask!!.paths).containsExactly("options")
            assertThat(source!!.createdWith).isEqualTo(Product.CreatedWith.FULFILLED_BY_FAIRE)
            assertThat(product!!.options).hasSize(1)
        }
        with(updateProductRequest.product!!.options.single()) {
            assertThat(token).isEqualTo(optionToken.id)
            assertThat(caseMeasurements).isEqualTo(EXPECTED_MEASUREMENTS)
            assertThat(updateMask!!.paths).containsExactly("caseMeasurements")
        }
    }

    @Test
    fun `publishes jobs from every ShipBob page`() {
        val brandToken = Token.generate<BRAND>()
        val (firstProductToken, firstOptionToken) = onboardBrandWithProduct(brandToken)
        val (secondProductToken, secondOptionToken) = buildProduct(brandToken)
        val shipbobProductCount = FulfillmentVendorClient.PAGE_SIZE_DEFAULT + 1
        val firstVendorInventoryId = VENDOR_INVENTORY_ID_BASE
        val lastVendorInventoryId = VENDOR_INVENTORY_ID_BASE + shipbobProductCount - 1
        seedVendorMatch(firstProductToken, firstOptionToken, firstVendorInventoryId)
        seedVendorMatch(secondProductToken, secondOptionToken, lastVendorInventoryId)
        for (offset in 0 until shipbobProductCount) {
            val vendorInventoryId = VENDOR_INVENTORY_ID_BASE + offset
            addShipbobProductWithCaseMeasurements(sku = "sku-$vendorInventoryId", vendorInventoryId = vendorInventoryId)
        }

        handle(brandToken)

        assertThat(publishedProductJobs().map { it.productToken })
            .containsExactlyInAnyOrder(firstProductToken, secondProductToken)
    }

    @Test
    fun `publishes jobs for products past one listProducts batch`() {
        val brandToken = Token.generate<BRAND>()
        val firstProduct = onboardBrandWithProduct(brandToken)
        val products = listOf(firstProduct) + List(LIST_PRODUCTS_BATCH_SIZE) { buildProduct(brandToken) }
        for ((index, product) in products.withIndex()) {
            val (productToken, optionToken) = product
            val vendorInventoryId = VENDOR_INVENTORY_ID_BASE + index
            seedVendorMatch(productToken, optionToken, vendorInventoryId)
            addShipbobProductWithCaseMeasurements(sku = optionToken.id, vendorInventoryId = vendorInventoryId)
        }

        handle(brandToken)

        assertThat(publishedProductJobs().map { it.productToken })
            .containsExactlyInAnyOrderElementsOf(products.map { (productToken, _) -> productToken })
    }

    @Test
    fun `defers the job when the bundle listing is rate limited`() {
        val brandToken = Token.generate<BRAND>()
        val (productToken, optionToken) = onboardBrandWithProduct(brandToken)
        seedVendorMatch(productToken, optionToken, VENDOR_INVENTORY_ID_BASE + 10)
        addShipbobProductWithCaseMeasurements(optionToken.id, VENDOR_INVENTORY_ID_BASE + 10)
        shipbobServiceApi.setNextListBundleProductsFailure(statusCode = 429, message = "Rate limit is exceeded.")

        val jobRun = actionScopedRequestInformationProvider.enteringActionScope {
            syncBrandJobHandler.handle(FulfillmentSyncBrandCaseMeasurementsJob(brandToken = brandToken))
        }

        assertThat(jobRun.retry).isTrue()
        assertNoProductJobs()
        assertThat(TestErrorAppender.takeLastMessageContaining("status=429")).isNotNull()
    }

    @Test
    fun `fails the job when the bundle listing fails without rate limiting`() {
        val brandToken = Token.generate<BRAND>()
        val (productToken, optionToken) = onboardBrandWithProduct(brandToken)
        seedVendorMatch(productToken, optionToken, VENDOR_INVENTORY_ID_BASE + 12)
        addShipbobProductWithCaseMeasurements(optionToken.id, VENDOR_INVENTORY_ID_BASE + 12)
        shipbobServiceApi.setNextListBundleProductsFailure(statusCode = 500, message = "Internal server error.")

        assertThatThrownBy { handle(brandToken) }.isInstanceOf(IllegalStateException::class.java)
        assertNoProductJobs()
    }

    @Test
    fun `skips everything when product sync is disabled`() {
        val brandToken = Token.generate<BRAND>()
        val (productToken, optionToken) = onboardBrandWithProduct(brandToken)
        seedVendorMatch(productToken, optionToken, VENDOR_INVENTORY_ID_BASE + 11)
        addShipbobProductWithCaseMeasurements(optionToken.id, VENDOR_INVENTORY_ID_BASE + 11)
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(FulfillmentConfigType.PRODUCT_SYNC to false),
        )

        val jobRun = actionScopedRequestInformationProvider.enteringActionScope {
            syncBrandJobHandler.handle(FulfillmentSyncBrandCaseMeasurementsJob(brandToken = brandToken))
        }

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertNoProductJobs()
    }

    @Test
    fun `skips everything when measurements sync is disabled`() {
        val brandToken = Token.generate<BRAND>()
        val (productToken, optionToken) = onboardBrandWithProduct(brandToken)
        seedVendorMatch(productToken, optionToken, VENDOR_INVENTORY_ID_BASE + 9)
        addShipbobProductWithCaseMeasurements(optionToken.id, VENDOR_INVENTORY_ID_BASE + 9)
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(FulfillmentConfigType.MEASUREMENTS_SYNC to false),
        )

        val jobRun = actionScopedRequestInformationProvider.enteringActionScope {
            syncBrandJobHandler.handle(FulfillmentSyncBrandCaseMeasurementsJob(brandToken = brandToken))
        }

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertNoProductJobs()
    }

    private fun handle(brandToken: Token<BRAND>) {
        actionScopedRequestInformationProvider.enteringActionScope {
            syncBrandJobHandler.handle(FulfillmentSyncBrandCaseMeasurementsJob(brandToken = brandToken))
        }
    }

    private fun handlePublishedProductJobs(): List<FulfillmentUpdateProductCaseMeasurementsJob> {
        val jobs = publishedProductJobs()
        actionScopedRequestInformationProvider.enteringActionScope {
            for (job in jobs) { updateProductJobHandler.handle(job) }
        }
        jobPublisher.clearAllJobs()
        return jobs
    }

    private fun addShipbobProductWithCaseMeasurements(
        sku: String,
        vendorInventoryId: Long,
    ) {
        shipbobServiceApi.addProductWithMeasurements(
            sku = sku,
            inventoryId = vendorInventoryId,
            dimension = ShipbobDimension(
                length = CASE_LENGTH,
                width = CASE_WIDTH,
                height = CASE_HEIGHT,
                unit = "inch",
                source = "ShipbobScan",
                isLocked = false,
            ),
            weight = ShipbobWeight(weight = CASE_WEIGHT, unit = "lb"),
        )
    }

    private fun publishedProductJobs(): List<FulfillmentUpdateProductCaseMeasurementsJob> {
        return jobPublisher.publishedJobs<FulfillmentUpdateProductCaseMeasurementsJob>()
    }

    private fun assertNoProductJobs() {
        assertThat(publishedProductJobs()).isEmpty()
    }

    private fun onboardBrandWithProduct(brandToken: Token<BRAND>): Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>> {
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(FulfillmentConfigType.MEASUREMENTS_SYNC to true),
        )
        return buildProduct(brandToken)
    }

    private fun buildProduct(brandToken: Token<BRAND>): Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>> {
        val product = actionScopedRequestInformationProvider.enteringActionScope {
            productBuilderProvider.get().build(brandToken = brandToken)
        }
        return product.token!!.toToken<PRODUCT>() to product.options.first().token!!.toToken<PRODUCT_OPTION>()
    }

    private fun seedVendorMatch(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        vendorInventoryId: Long,
    ) {
        fulfillmentProductVendorMatchDbSeeder.seed(
            vendorInventoryId = vendorInventoryId.toString(),
            productToken = productToken,
            productOptionToken = optionToken,
        )
    }
}
