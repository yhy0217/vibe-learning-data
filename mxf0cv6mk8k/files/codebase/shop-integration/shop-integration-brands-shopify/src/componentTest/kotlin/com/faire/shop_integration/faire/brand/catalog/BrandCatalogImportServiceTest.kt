package com.faire.shop_integration.faire.brand.catalog

import com.faire.api.isBadRequest
import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Transactor
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_IDS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_VARIANT_IDS
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.exception.PosLinkNotFoundException
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.preorder_sync.PreorderProductSyncMode
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSignalSource
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSyncClassifiedProductOptionQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.ShopifyAppLinker
import com.faire.test.shop_integration.clients.shopify.ShopifyAppTestDefaults
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val PREORDER_KEYWORD = "preorder"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandCatalogImportServiceTest {
    @MiskTestModule
    val module: Module = TestBrandsShopifyModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilderProvider: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyAppLinker: ShopifyAppLinker

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandCatalogImportService: BrandCatalogImportService

    @Inject
    private lateinit var validatedCatalogImportRequestFactory: ValidatedCatalogImportRequest.Factory

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    private val userToken: Token<USER> = Token.generate()

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        migratorService.startService()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilderProvider.get().completeIntegrationOnboarding().buildBrandTester()
        brandFaireInternalClient.addExistenceOfTaxonomyTypeToMap("tt_valid")
        // This suite tests BrandCatalogImportService.createCatalogImport() in isolation; disable job
        // processing so creating an import never triggers the (separately tested) Shopify pull/Faire push pipeline.
        jobPublisher.runJobs(false)
    }

    @Test
    fun `throws error when in UNLINKED BrandLinkState`() {
        brandsPosTester.unlinkShopifySalesChannel()

        assertThatThrownBy {
            createCatalogImport(
                TestShopifyProducts.makeBrandCatalogImport(
                    productSelectionType = PRODUCT_TAGS,
                    productCreationLifecycleState = DRAFT,
                    productTags = listOf("tag"),
                ),
            )
        }.isInstanceOf<PosLinkNotFoundException>()
    }

    @Test
    fun `throws error when in LINKING state`() {
        brandsPosTester.unlinkShopifySalesChannel()
        shopifyAppLinker.linkToShopifySaleChannelApp(brandsPosTester.brandToken, ShopifyAppTestDefaults.DEFAULT_TEST_SHOP_ID)

        assertThatThrownBy {
            createCatalogImport(
                TestShopifyProducts.makeBrandCatalogImport(
                    productSelectionType = PRODUCT_TAGS,
                    productCreationLifecycleState = DRAFT,
                    productTags = listOf("tag"),
                ),
            )
        }.isBadRequest("Cannot create catalog import in LINKING")
    }

    @Test
    fun `throws error on pending imports`() {
        val brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = PRODUCT_TAGS,
            productCreationLifecycleState = DRAFT,
            productTags = listOf("tag"),
        )

        val createdImport = createCatalogImport(brandCatalogImport)
        assertThat(createdImport.state).isEqualTo(BrandCatalogImport.BrandCatalogImportState.CREATED)

        assertThatThrownBy {
            createCatalogImport(brandCatalogImport)
        }.isBadRequest("Can not create import. 1 imports are pending.")

        brandsPosTester.cancelBrandCatalogImport(createdImport.token!!.toToken())

        val secondImport = createCatalogImport(brandCatalogImport)
        assertThat(secondImport.state).isEqualTo(BrandCatalogImport.BrandCatalogImportState.CREATED)
    }

    @Test
    fun `creates BrandCatalogImport with taxonomy type`() {
        val brandCatalogImportWithType = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = PRODUCT_TAGS,
            productCreationLifecycleState = DRAFT,
            productTags = listOf("tag"),
            defaultTaxonomyTypeToken = "tt_valid",
        )

        val createdBrandCatalogImportWithType = createCatalogImport(brandCatalogImportWithType)

        assertThat(createdBrandCatalogImportWithType.default_taxonomy_type_token).isEqualTo("tt_valid")
    }

    @Test
    fun `creates BrandCatalogImport with valid data`() {
        val brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = PRODUCT_TAGS,
            productCreationLifecycleState = DRAFT,
            productTags = listOf("tag"),
        )
        val creationTime = clock.currentInstant()

        val createdBrandCatalogImport = createCatalogImport(brandCatalogImport)

        clock.advance(2, TimeUnit.DAYS)
        assertThat(createdBrandCatalogImport).isEqualToIgnoringGivenFields(
            brandCatalogImport,
            "hashCode",
            "token",
            "productSelectionType",
            "productCreationLifecycleState",
            "state",
            "total_products_count",
            "validatedProductsCount",
            "imported_products_count",
            "duplicatedProductsCount",
            "duplicatedProductVariantsCount",
            "imported_product_variants_count",
            "failedProductsCount",
            "failedProductVariantsCount",
            "created_at",
            "updated_at",
            "product_tags",
            "user_token",
            "wholesale_price_conversion_setting",
        )
        with(createdBrandCatalogImport) {
            assertThat(token!!).isNotNull()
            assertThat(created_at).isEqualTo(creationTime.toEpochMilli())
            assertThat(updated_at).isEqualTo(creationTime.toEpochMilli())
            assertThat(product_tags).containsExactlyElementsOf(brandCatalogImport.product_tags)
            assertThat(state).isEqualTo(BrandCatalogImport.BrandCatalogImportState.CREATED)
            assertThat(total_products_count).isEqualTo(0)
            assertThat(validatedProductsCount).isEqualTo(0)
            assertThat(imported_products_count).isEqualTo(0)
            assertThat(default_case_size).isEqualTo(2)
            assertThat(default_taxonomy_type_token).isNull()
        }
    }

    @Test
    fun `creates BrandCatalogImport in different types`() {
        val tagsImport = createCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("tag"),
            ),
        )
        with(tagsImport) {
            assertThat(token!!).isNotNull()
            assertThat(productSelectionType).isEqualTo(PRODUCT_TAGS)
            assertThat(product_tags).containsExactlyInAnyOrder("tag")
            assertThat(productIds).isEmpty()
            assertThat(productVariantIds).isEmpty()
        }
        brandsPosTester.cancelBrandCatalogImport(tagsImport.token!!.toToken())

        val allProductsImport = createCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )
        with(allProductsImport) {
            assertThat(token!!).isNotNull()
            assertThat(productSelectionType).isEqualTo(ALL_PRODUCTS)
            assertThat(product_tags).isEmpty()
            assertThat(productIds).isEmpty()
            assertThat(productVariantIds).isEmpty()
        }
        brandsPosTester.cancelBrandCatalogImport(allProductsImport.token!!.toToken())

        val productIdsImport = createCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_IDS,
                productCreationLifecycleState = DRAFT,
                productIds = listOf("product_id"),
            ),
        )
        with(productIdsImport) {
            assertThat(token!!).isNotNull()
            assertThat(productSelectionType).isEqualTo(PRODUCT_IDS)
            assertThat(product_tags).isEmpty()
            assertThat(productVariantIds).isEmpty()
            assertThat(productIds).containsExactlyElementsOf(listOf("product_id"))
        }
        brandsPosTester.cancelBrandCatalogImport(productIdsImport.token!!.toToken())

        val productVariantIdsImport = createCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_VARIANT_IDS,
                productCreationLifecycleState = DRAFT,
                productVariantIds = listOf("1", "2", "3"),
            ),
        )
        with(productVariantIdsImport) {
            assertThat(token!!).isNotNull()
            assertThat(productSelectionType).isEqualTo(PRODUCT_VARIANT_IDS)
            assertThat(product_tags).isEmpty()
            assertThat(productIds).isEmpty()
            assertThat(productVariantIds).containsExactlyInAnyOrder("1", "2", "3")
        }
    }

    @Test
    fun `successfully creates BrandCatalogImport with duplicated tags`() {
        val createdBrandCatalogImport = createCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("tag", "tag", "tag2"),
            ),
        )

        with(createdBrandCatalogImport) {
            assertThat(token!!).isNotNull()
            assertThat(productSelectionType).isEqualTo(PRODUCT_TAGS)
            assertThat(product_tags).containsExactlyInAnyOrder("tag", "tag2")
            assertThat(productIds).isEmpty()
            assertThat(productVariantIds).isEmpty()
        }
    }

    @Test
    fun `successfully creates BrandCatalogImport with duplicated product Ids`() {
        val createdBrandCatalogImport = createCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_IDS,
                productCreationLifecycleState = DRAFT,
                productIds = listOf("1", "1", "2"),
            ),
        )

        with(createdBrandCatalogImport) {
            assertThat(token!!).isNotNull()
            assertThat(productSelectionType).isEqualTo(PRODUCT_IDS)
            assertThat(product_tags).isEmpty()
            assertThat(productIds).containsExactlyInAnyOrder("1", "2")
            assertThat(productVariantIds).isEmpty()
        }
    }

    @Test
    fun `successfully creates BrandCatalogImport with duplicated product variant Ids`() {
        val createdBrandCatalogImport = createCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_VARIANT_IDS,
                productCreationLifecycleState = DRAFT,
                productVariantIds = listOf("1", "1", "2"),
            ),
        )

        with(createdBrandCatalogImport) {
            assertThat(token!!).isNotNull()
            assertThat(productSelectionType).isEqualTo(PRODUCT_VARIANT_IDS)
            assertThat(product_tags).isEmpty()
            assertThat(productIds).isEmpty()
            assertThat(productVariantIds).containsExactlyInAnyOrder("1", "2")
        }
    }

    @Test
    fun `successfully imports a large list of products by ids`() {
        val ids = MutableList(101) { it.toString() }

        val createdBrandCatalogImport = createCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_IDS,
                productCreationLifecycleState = DRAFT,
                productIds = ids,
            ),
        )

        assertThat(createdBrandCatalogImport.productIds).hasSize(101)
    }

    @Test
    fun `persists a null or explicit default_case_size and allows a new import after cancelling a previous one`() {
        val brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = PRODUCT_TAGS,
            productCreationLifecycleState = DRAFT,
            productTags = listOf("tag"),
        )

        val createdWithNullCaseSize = createCatalogImport(brandCatalogImport.copy(default_case_size = null))
        assertThat(createdWithNullCaseSize.default_case_size).isNull()
        brandsPosTester.cancelBrandCatalogImport(createdWithNullCaseSize.token!!.toToken())

        val createdWithCaseSizeOne = createCatalogImport(brandCatalogImport.copy(default_case_size = 1))
        assertThat(createdWithCaseSizeOne.default_case_size).isEqualTo(1)
    }

    @Test
    fun `creates products with the import's default minimum order quantity over the brand link's`() {
        setBrandLinkDefaultMinOrderQuantity(4)

        val minOrderQuantity = importProductAndGetMinOrderQuantity(importDefaultMinOrderQuantity = 8L)

        assertThat(minOrderQuantity).isEqualTo(8L)
    }

    @Test
    fun `creates products with the brand link's default minimum order quantity when the import has none`() {
        setBrandLinkDefaultMinOrderQuantity(4)

        val minOrderQuantity = importProductAndGetMinOrderQuantity(importDefaultMinOrderQuantity = null)

        assertThat(minOrderQuantity).isEqualTo(4L)
    }

    @Test
    fun `persists the imported options classified as preorders`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!),
                mode = PreorderProductSyncMode.SYNC_AS_PREORDER,
                keywordsBySource = mapOf(PreorderSignalSource.TITLE to listOf(PREORDER_KEYWORD)),
            )
        }

        importProduct(title = "$PREORDER_KEYWORD Candle", importDefaultMinOrderQuantity = null)

        val createdOptionTokens = brandFaireInternalClient.getAllProductOptionTokens(brandsPosTester.brandToken)
        assertThat(createdOptionTokens).isNotEmpty()
        val dbClassifiedOptions = transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries.findByFaireProductOptionTokens(session, createdOptionTokens)
        }
        assertThat(dbClassifiedOptions.map { it.faireProductOptionToken }).containsExactlyInAnyOrderElementsOf(createdOptionTokens)
        assertThat(dbClassifiedOptions).allSatisfy { dbClassifiedOption ->
            assertThat(dbClassifiedOption.appliedToFaireProductAt).isNotNull()
        }
    }

    private fun setBrandLinkDefaultMinOrderQuantity(defaultMinOrderQuantity: Int) {
        transactor.callPrimary { session ->
            BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!).defaultMinOrderQuantity =
                defaultMinOrderQuantity
        }
    }

    private fun importProductAndGetMinOrderQuantity(importDefaultMinOrderQuantity: Long?): Long? {
        importProduct(title = null, importDefaultMinOrderQuantity = importDefaultMinOrderQuantity)
        return brandFaireInternalClient.getProductCreationRequests().single().product!!.minOrderQuantity
    }

    private fun importProduct(title: String?, importDefaultMinOrderQuantity: Long?) {
        val baseProduct = TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 1)
        val shopifyProduct = shopifyClient.addProduct(
            baseProduct.copy(title = title ?: baseProduct.title),
            enrich = false,
        )
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801, false)
        jobPublisher.runJobs(true)

        createCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_IDS,
                productCreationLifecycleState = DRAFT,
                productIds = listOf(shopifyProduct.id.toString()),
            ).copy(defaultMinOrderQuantity = importDefaultMinOrderQuantity),
        )
    }

    private fun createCatalogImport(brandCatalogImport: BrandCatalogImport): BrandCatalogImport {
        return brandsPosTester.inBrandLinkScope {
            val validatedRequest = validatedCatalogImportRequestFactory.fromRequest(brandCatalogImport)
            brandCatalogImportService.createCatalogImport(validatedRequest, userToken)
        }
    }
}
