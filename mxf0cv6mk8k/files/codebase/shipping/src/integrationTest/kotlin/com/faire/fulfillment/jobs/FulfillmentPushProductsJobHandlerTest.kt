package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.products.fulfillment.createProductOptionFulfillmentPreferences
import com.faire.catalogs.proto.CreateProductRequest
import com.faire.catalogs.proto.CreateProductResponse
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.SecretString
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.product.BrandProductOptionUpdate
import com.faire.proto.product.BrandProductUpdate
import com.faire.settings.FulfillmentSetting.DISABLE_SHIPBOB_BARCODE_SYNC_260410
import com.faire.settings.SettingsMutator
import com.faire.shipping.TestShippingCrdbAppModule
import com.faire.shipping.fulfillment.jobs.FulfillmentEnqueuePushProductsJob
import com.faire.shipping.fulfillment.jobs.FulfillmentPushProductsJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentCredentials
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.service.FulfillmentSyncSettingsService
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.test.RunJobs
import com.faire.vendor.shipbob.FakeShipbobServiceApi
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentPushProductsJobHandlerTest {
    @MiskTestModule
    private val module = TestShippingCrdbAppModule()

    @Inject
    lateinit var fulfillmentEnqueuePushProductsJobHandler: FulfillmentEnqueuePushProductsJobHandler

    @Inject
    lateinit var fulfillmentPushProductsJobHandler: FulfillmentPushProductsJobHandler

    @Inject
    lateinit var clock: TestClock

    @Inject
    lateinit var catalogsServiceClient: CatalogsServiceClient

    @Inject
    lateinit var shipbobServiceApi: FakeShipbobServiceApi

    @Inject
    @CrdbDefaultCustom
    lateinit var transactor: Transactor

    @Inject
    lateinit var settings: SettingsMutator

    @Inject
    lateinit var dbFulfillmentCredentialsFactory: DbFulfillmentCredentials.Factory

    @Inject
    lateinit var fulfillmentSyncSettingsService: FulfillmentSyncSettingsService

    @Inject
    lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = Token.generate<BRAND>()
        simulateBrandOnboarding(brandToken)
    }

    @Test
    @RunJobs
    fun `pushes products to the fulfillment vendor when the vendor is ShipBob`() {
        val product1 = createProductInScope(
            CreateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brandToken.id,
                    name = "Test Product One",
                    unitMultiplier = 1,
                ),
            ),
        )
        val product2 = createProductInScope(
            CreateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brandToken.id,
                    name = "Test Product Two",
                    unitMultiplier = 6,
                    variationMap = ProductVariationMap(listOf(ProductVariationMap.Entry(name = "Size"))),
                    options = listOf(
                        BrandProductOptionUpdate(
                            brandCode = "SKU-002-A",
                            variations = listOf(ProductVariation(name = "Size", value_ = "SMALL")),
                        ),
                        BrandProductOptionUpdate(
                            brandCode = "SKU-002-B",
                            variations = listOf(ProductVariation(name = "Size", value_ = "MEDIUM")),
                        ),
                    ),
                ),
            ),
        )
        seedFulfillmentBarcodes(product1.product!!)
        seedFulfillmentBarcodes(product2.product!!)

        actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentEnqueuePushProductsJobHandler.handle(
                FulfillmentEnqueuePushProductsJob(
                    brandToken = brandToken,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                ),
            )
        }

        transactor.callPrimary { session ->
            val matches = FulfillmentProductVendorMatchesQueries.listByProductTokens(
                session = session,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = listOf(product1.product!!.token!!.toToken(), product2.product!!.token!!.toToken()),
            )

            assertThat(matches).hasSize(5) // 2 base products + 3 product options
            assertThat(matches.map { it.vendorProductId }).allMatch { it.isNotBlank() }
            assertThat(matches.map { it.vendorInventoryId }).allMatch { it.isNotBlank() }
        }

        val createdProducts = shipbobServiceApi.getProducts()
        assertThat(createdProducts).hasSize(2)
        val firstProduct = createdProducts.firstOrNull { it.name == "Each | Test Product One" }
        val secondProduct = createdProducts.firstOrNull { it.name == "Case of 6 Test Product Two" }
        assertThat(firstProduct).isNotNull()
        assertThat(secondProduct).isNotNull()
        assertThat(secondProduct!!.variants).hasSize(2)
        assertThat(secondProduct.variants.map { it.name }).allMatch { it.startsWith("Case of 6") }
    }

    @Test
    @RunJobs
    fun `initial push includes country of origin from catalog product in ShipBob customs`() {
        val product = createProductInScope(
            CreateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brandToken.id,
                    name = "Product With Country Of Origin",
                    unitMultiplier = 1,
                    madeInCountry = "USA",
                    options = listOf(BrandProductOptionUpdate(brandCode = "SKU-COO-1")),
                ),
            ),
        ).product!!
        seedFulfillmentBarcodes(product)

        actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentPushProductsJobHandler.handle(
                FulfillmentPushProductsJob(
                    brandToken = brandToken,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    catalogsListProductsPageSize = 50,
                    catalogsListProductsPageToken = null,
                ),
            )
        }

        val variant = shipbobServiceApi.getProducts().single().variants.single()
        assertThat(variant.customs?.countryCodeOfOrigin).isEqualTo("US")
    }

    @Test
    fun `initial push sends the fulfillment barcode in the ShipBob payload`() {
        settings.writeSingleValue(DISABLE_SHIPBOB_BARCODE_SYNC_260410, false)
        val product = createProductInScope(
            CreateProductRequest(
                product = BrandProductUpdate(
                    brandToken = brandToken.id,
                    name = "Test Product",
                    unitMultiplier = 1,
                    options = listOf(BrandProductOptionUpdate(brandCode = "SKU-1")),
                ),
            ),
        ).product!!
        val productOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        actionScopedRequestInformationProvider.enteringActionScope {
            serviceEventFixture.createProductOptionFulfillmentPreferences(
                productOptionToken = productOptionToken,
                productToken = product.token!!.toToken<PRODUCT>(),
                brandToken = brandToken,
                fulfillmentBarcodes = listOf("FULFILLMENT-BARCODE"),
            )
        }

        actionScopedRequestInformationProvider.enteringActionScope {
            fulfillmentPushProductsJobHandler.handle(
                FulfillmentPushProductsJob(
                    brandToken = brandToken,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    catalogsListProductsPageSize = 50,
                    catalogsListProductsPageToken = null,
                ),
            )
        }

        val variant = shipbobServiceApi.getProducts().single().variants.single()
        assertThat(variant.barcodes.map { it.value }).containsExactly("FULFILLMENT-BARCODE")
    }

    private fun createProductInScope(request: CreateProductRequest): CreateProductResponse {
        return actionScopedRequestInformationProvider.enteringActionScope {
            catalogsServiceClient.createProduct(request)
        }
    }

    private fun seedFulfillmentBarcodes(product: Product) {
        actionScopedRequestInformationProvider.enteringActionScope {
            product.options.forEach { option ->
                serviceEventFixture.createProductOptionFulfillmentPreferences(
                    productOptionToken = option.token!!.toToken<PRODUCT_OPTION>(),
                    productToken = product.token!!.toToken<PRODUCT>(),
                    brandToken = brandToken,
                    fulfillmentBarcodes = listOf("BARCODE-${option.token}"),
                )
            }
        }
    }

    private fun simulateBrandOnboarding(brandToken: Token<BRAND>) {
        // Pure test-state seeding via the session-based overloads. The job handlers under test drive
        // the write path.
        transactor.callPrimary { session ->
            dbFulfillmentCredentialsFactory.create(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                accessToken = SecretString("valid_access_token"),
                refreshToken = SecretString("valid_refresh_token"),
                accessTokenExpiresAt = clock.currentDateTime().plusSeconds(3600),
                refreshTokenExpiresAt = clock.currentDateTime().plusDays(30),
            )
            fulfillmentSyncSettingsService.createDefaultsForOnboardingInSession(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
            )
        }
    }
}
