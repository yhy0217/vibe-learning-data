package com.faire.fulfillment.jobs

import com.faire.api.ApiException
import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.measurements.DistanceUnit
import com.faire.proto.measurements.MassUnit
import com.faire.proto.measurements.Measurements
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.jobs.FulfillmentUpdateProductCaseMeasurementsJob
import com.faire.shipping.fulfillment.jobs.ProductOptionCaseMeasurements
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentConfigType
import com.faire.shipping.proto.FulfillmentVendor
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val EXPECTED_MEASUREMENTS = Measurements(
    massUnit = MassUnit.POUNDS,
    weight = 2.5,
    distanceUnit = DistanceUnit.INCHES,
    length = 12.0,
    width = 9.0,
    height = 6.0,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentUpdateProductCaseMeasurementsJobHandlerTest {
    @MiskTestModule
    private val module: Module = TestShippingCrdbAppModule()

    @Inject
    private lateinit var handler: FulfillmentUpdateProductCaseMeasurementsJobHandler

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @BeforeEach
    fun setup() {
        catalogsRPCServiceClient.clearRequests()
    }

    @Test
    fun `writes changed options via updateProduct`() {
        val brandToken = Token.generate<BRAND>()
        val (productToken, optionToken) = onboardBrandWithProduct(brandToken)

        handle(
            FulfillmentUpdateProductCaseMeasurementsJob(
                brandToken = brandToken,
                productToken = productToken,
                updates = listOf(
                    ProductOptionCaseMeasurements(
                        productOptionToken = optionToken,
                        caseMeasurements = EXPECTED_MEASUREMENTS,
                    ),
                ),
            ),
        )

        val updateProductRequests = catalogsRPCServiceClient.takeRequests(
            CatalogsRPCServiceClient::UpdateProduct,
        )
        assertThat(updateProductRequests).hasSize(1)
        val updateProductRequest = updateProductRequests.single()
        with(updateProductRequest) {
            assertThat(product!!.brandToken).isEqualTo(brandToken.id)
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
    fun `skips the write when measurements sync is disabled`() {
        val brandToken = Token.generate<BRAND>()
        val (productToken, optionToken) = onboardBrandWithProduct(brandToken)
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(FulfillmentConfigType.MEASUREMENTS_SYNC to false),
        )

        val jobRun = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(
                FulfillmentUpdateProductCaseMeasurementsJob(
                    brandToken = brandToken,
                    productToken = productToken,
                    updates = listOf(
                        ProductOptionCaseMeasurements(
                            productOptionToken = optionToken,
                            caseMeasurements = EXPECTED_MEASUREMENTS,
                        ),
                    ),
                ),
            )
        }

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(
            catalogsRPCServiceClient.takeRequests(
                CatalogsRPCServiceClient::UpdateProduct,
            ),
        ).isEmpty()
    }

    @Test
    fun `skips the write when product sync is disabled`() {
        val brandToken = Token.generate<BRAND>()
        val (productToken, optionToken) = onboardBrandWithProduct(brandToken)
        fulfillmentSyncSettingsService.createOrUpdate(
            brandToken = brandToken,
            fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            configTypeToEnabled = mapOf(FulfillmentConfigType.PRODUCT_SYNC to false),
        )

        val jobRun = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(
                FulfillmentUpdateProductCaseMeasurementsJob(
                    brandToken = brandToken,
                    productToken = productToken,
                    updates = listOf(
                        ProductOptionCaseMeasurements(
                            productOptionToken = optionToken,
                            caseMeasurements = EXPECTED_MEASUREMENTS,
                        ),
                    ),
                ),
            )
        }

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(
            catalogsRPCServiceClient.takeRequests(
                CatalogsRPCServiceClient::UpdateProduct,
            ),
        ).isEmpty()
    }

    @Test
    fun `aborts the job when catalogs rejects the update`() {
        val brandToken = Token.generate<BRAND>()
        val (productToken, optionToken) = onboardBrandWithProduct(brandToken)
        catalogsRPCServiceClient.throwException(CatalogsRPCServiceClient::UpdateProduct) {
            ApiException.badRequest("invalid product")
        }

        val jobRun = actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(
                FulfillmentUpdateProductCaseMeasurementsJob(
                    brandToken = brandToken,
                    productToken = productToken,
                    updates = listOf(
                        ProductOptionCaseMeasurements(
                            productOptionToken = optionToken,
                            caseMeasurements = EXPECTED_MEASUREMENTS,
                        ),
                    ),
                ),
            )
        }

        assertThat(jobRun.state).isEqualTo(RunState.ABORTED)
    }

    private fun handle(job: FulfillmentUpdateProductCaseMeasurementsJob) {
        actionScopedRequestInformationProvider.enteringActionScope {
            handler.handle(job)
        }
    }

    private fun onboardBrandWithProduct(brandToken: Token<BRAND>): Pair<Token<PRODUCT>, Token<PRODUCT_OPTION>> {
        fulfillmentTestHelper.simulateBrandOnboarding(brandToken)
        val product = actionScopedRequestInformationProvider.enteringActionScope {
            productBuilderProvider.get().build(brandToken = brandToken)
        }
        return product.token!!.toToken<PRODUCT>() to product.options.first().token!!.toToken<PRODUCT_OPTION>()
    }
}
