package com.faire.shop_integration.converters
import com.faire.api.isInstanceOf
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifyProduct
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher.ImagePushResult
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.shopify.TestShopifyQueryHelper
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.FAIRESYNC)
internal class ShopifyToFaireBarcodeTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyToFaireProductConverter: ShopifyToFaireProductConverter

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        shopifyClient.addLocation("location 1")
        shopifyIntegrationTester.runPullTasks()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `import barcode if valid, skip if invalid`() {
        val now = clock.currentInstant().toString()

        val validVariant = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 1L,
            title = "Valid GTIN Variant",
            option1 = "Red",
            sku = "VALID",
            barcode = "12345670",
        )

        val invalidVariant = ShopifyProductVariant(
            createdAt = now,
            updatedAt = now,
            id = 2L,
            title = "Invalid GTIN Variant",
            option1 = "Green",
            sku = "INVALID",
            barcode = "12345671",
        )

        val product = ShopifyProduct(
            createdAt = now,
            updatedAt = now,
            id = 0,
            title = "Shopify Product",
            status = ShopifyProduct.Status.active,
            options = listOf(
                ShopifyProductOption(
                    id = 9001,
                    name = "Color",
                    values = listOf("Red", "Green"),
                    position = 1,
                ),
            ),
            variants = listOf(validVariant, invalidVariant),
        )

        shopifyClient.addProduct(product, enrich = false)
        clock.advance(1, TimeUnit.DAYS)
        shopifyIntegrationTester.runPullTasks()

        brandsPosTester.inBrandLinkScope {
            val conversionResult = transactor.callPrimaryReadOnly { session ->
                val dbPosProduct = TestShopifyQueryHelper.getSingleProduct(session)

                val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)

                shopifyToFaireProductConverter.toFaireCreateInternalProduct(
                    session = session,
                    dbPosProduct = dbPosProduct,
                    dbPosProductOptionIds = dbPosProduct.options.map { it.id },
                    productCreationLifecycleState = ProductCreationLifecycleState.DRAFT,
                    idempotencePrefix = "IDEM",
                    imagePushResult = ImagePushResult(mapOf()),
                    dbPriceConversionSetting = dbBrandLink.price_conversion_settings,
                    caseSize = 2,
                    minOrderQuantity = null,
                    taxonomyTypeToken = "tt_existing".toToken(),
                )
            }

            assertThat(conversionResult).isInstanceOf<ShopifyToFaireProductConverter.ConversionResult.Success>()
            with((conversionResult as ShopifyToFaireProductConverter.ConversionResult.Success).product) {
                assertThat(options).hasSize(2)
                assertThat(options.single { it.sku == "VALID" }.gtin).isEqualTo("12345670")
                assertThat(options.single { it.sku == "INVALID" }.gtin).isNull()
            }
        }
    }
}
