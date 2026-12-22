package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.fulfillment.FulfillmentTestCatalogsServiceClient
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.products.fulfillment.FulfillmentPreferences
import com.faire.proto.products.fulfillment.GetProductFulfillmentPreferencesResponse
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.FulfillmentTestHelper
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductOption
import com.faire.shipping.fulfillment.service.FulfillmentCreateProductRequest
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.test.RunJobs
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import com.google.inject.Module
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val COMMON_CREATE_PRODUCT_REQUEST = FulfillmentCreateProductRequest(
    productToken = "p_abc123".toToken(),
    name = "Test Product",
    unitMultiplier = 1,
    madeInCountry = null,
    options = listOf(
        FulfillmentCreateProductOption(
            productOptionToken = "po_a1b2c3".toToken(),
            name = "Test Option",
            hasTesters = false,
            sku = "TEST-SKU",
            gtin = "TEST-GTIN",
            tariffCode = "1234567890",
        ),
    ),
)

private val PRODUCT_OPTION_EVENT = ProductOptionEvent(
    token = "po_a1b2c3".toToken(),
    name = "Product Option ABC123",
    productToken = "p_abc123".toToken(),
    brandToken = "b_abc123".toToken(),
    lifecycleState = Product.LifecycleState.PUBLISHED,
    state = Product.State.FOR_SALE,
    brandCode = "BRAND-SKU",
    globalTradeItemNumber = null,
    expectedShipDate = null,
    extraDataForCatalogSync = null,
    prices = listOf(),
    version = 2L,
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentCreateOrUpdateProductJobHandlerTest {
    @MiskTestModule
    private val module = object : Module by Modules.override(TestShippingCrdbAppModule()).with(
        object : KAbstractModule() {
            override fun configure() {
                bind<CatalogsServiceClient>().toInstance(catalogsServiceClient)
            }
        },
    ) {}

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var fulfillmentTestHelper: FulfillmentTestHelper

    @Inject
    private lateinit var fulfillmentVendorClient: FulfillmentVendorClient

    @Inject
    private lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private val catalogsServiceClient = FulfillmentTestCatalogsServiceClient(
        initialListProductsResponse = ListProductsResponse(products = listOf()),
    )

    @BeforeEach
    fun setup() {
        catalogsServiceClient.listProductsResponse = ListProductsResponse(
            products = listOf(
                Product(
                    token = PRODUCT_OPTION_EVENT.productToken.id,
                    name = "Product DEF456",
                    brandToken = PRODUCT_OPTION_EVENT.brandToken.id,
                    unitMultiplier = 1L,
                    options = listOf(
                        ProductOption(
                            token = PRODUCT_OPTION_EVENT.token.id,
                            name = PRODUCT_OPTION_EVENT.token.id,
                            productToken = PRODUCT_OPTION_EVENT.productToken.id,
                            lifecycleState = PRODUCT_OPTION_EVENT.lifecycleState,
                            state = PRODUCT_OPTION_EVENT.state,
                        ),
                    ),
                ),
            ),
        )
        catalogsServiceClient.preferencesResponse = GetProductFulfillmentPreferencesResponse(
            fulfillmentPreferencesByOptionToken = mapOf(
                PRODUCT_OPTION_EVENT.token.id to FulfillmentPreferences(
                    productOptionToken = PRODUCT_OPTION_EVENT.token.id,
                    fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"),
                ),
            ),
        )
        catalogsServiceClient.resetListProductsCallCount()
    }

    @Test
    @RunJobs
    fun `handler updates vendor product variants`() {
        // Given - A vendor product with a variant already exists for a brand which is onboarded to FBF
        fulfillmentTestHelper.simulateBrandOnboarding(PRODUCT_OPTION_EVENT.brandToken)
        actionScopedRequestInformationProvider.enteringActionScope {
            val authorization = fulfillmentVendorClient.resolveAuthorization(PRODUCT_OPTION_EVENT.brandToken)
            fulfillmentVendorClient.createVendorProduct(
                brandToken = PRODUCT_OPTION_EVENT.brandToken,
                product = COMMON_CREATE_PRODUCT_REQUEST,
                authorization = authorization,
            )
        }

        // Validate that the vendor product variant has the original name
        assertThat(shipbobServiceApi.getProducts().single().variants.single().name)
            .isEqualTo("Each | Test Option | Test Product | TEST-SKU")

        // When - A product option event is published (causing the job handler to run)
        actionScopedRequestInformationProvider.enteringActionScope {
            eventBus.simulatePublish(PRODUCT_OPTION_EVENT)
        }

        // Then - The vendor product variant is updated in the fulfillment vendor system
        val product = shipbobServiceApi.getProducts().single()
        with(product.variants.single()) {
            assertThat(name).isEqualTo("Each | Product Option ABC123 | Product DEF456 | BRAND-SKU")
        }
    }
}
