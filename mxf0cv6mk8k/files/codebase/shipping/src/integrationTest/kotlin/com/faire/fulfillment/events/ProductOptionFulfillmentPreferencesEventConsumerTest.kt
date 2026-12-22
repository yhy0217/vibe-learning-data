package com.faire.fulfillment.events

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentPreferencesEvent
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.fulfillment.FulfillmentTestCatalogsServiceClient
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_BARCODE_SYNC_260410
import com.faire.settings.SettingsMutator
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

private val PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT = ProductOptionFulfillmentPreferencesEvent(
    productOptionToken = Token.generate<PRODUCT_OPTION>(),
    productToken = Token.generate<PRODUCT>(),
    brandToken = Token.generate<BRAND>(),
    version = 1L,
    fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE-001"),
)

private val COMMON_CREATE_PRODUCT_REQUEST = FulfillmentCreateProductRequest(
    productToken = PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT.productToken,
    name = "Test Product",
    unitMultiplier = 1,
    madeInCountry = null,
    options = listOf(
        FulfillmentCreateProductOption(
            productOptionToken = PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT.productOptionToken,
            name = "Test Option",
            hasTesters = false,
            sku = "TEST-SKU",
            gtin = "TEST-GTIN",
            tariffCode = "1234567890",
        ),
    ),
)

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ProductOptionFulfillmentPreferencesEventConsumerTest {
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
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private val catalogsServiceClient = FulfillmentTestCatalogsServiceClient(
        initialListProductsResponse = ListProductsResponse(products = listOf()),
    )

    @BeforeEach
    fun setup() {
        catalogsServiceClient.resetListProductsCallCount()
        catalogsServiceClient.listProductsResponse = ListProductsResponse(
            products = listOf(
                Product(
                    token = PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT.productToken.id,
                    name = "Test Product",
                    brandToken = PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT.brandToken.id,
                    unitMultiplier = 1L,
                    options = listOf(
                        ProductOption(
                            token = PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT.productOptionToken.id,
                            name = "Test Option",
                            brandCode = "BRAND-SKU",
                            gtin = "BRAND-GTIN",
                            productToken = PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT.productToken.id,
                            lifecycleState = Product.LifecycleState.PUBLISHED,
                            state = Product.State.FOR_SALE,
                        ),
                    ),
                ),
            ),
        )
    }

    @Test
    @RunJobs
    fun `handler joins preferences with catalog options and forwards the barcode to ShipBob`() {
        fulfillmentTestHelper.simulateBrandOnboarding(PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT.brandToken)
        settingsMutator.writeSingleValue(DISABLE_SHIPBOB_BARCODE_SYNC_260410, false)
        actionScopedRequestInformationProvider.enteringActionScope {
            val authorization =
                fulfillmentVendorClient.resolveAuthorization(PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT.brandToken)
            fulfillmentVendorClient.createVendorProduct(
                brandToken = PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT.brandToken,
                product = COMMON_CREATE_PRODUCT_REQUEST,
                authorization = authorization,
            )
        }

        simulatePublish(PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT)

        assertThat(catalogsServiceClient.listProductsCallCount).isGreaterThanOrEqualTo(1)

        val product = shipbobServiceApi.getProducts().single()
        val variant = product.variants.single()
        assertThat(variant.barcodes.map { it.value })
            .containsAll(PRODUCT_OPTION_FULFILLMENT_PREFERENCES_EVENT.fulfillmentBarcodes)
    }

    private fun simulatePublish(event: ProductOptionFulfillmentPreferencesEvent) {
        actionScopedRequestInformationProvider.enteringActionScope {
            eventBus.simulatePublish(event)
        }
    }
}
