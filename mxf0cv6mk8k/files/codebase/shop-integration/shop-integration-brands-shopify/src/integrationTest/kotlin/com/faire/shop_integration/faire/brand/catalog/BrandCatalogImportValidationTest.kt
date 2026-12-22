package com.faire.shop_integration.faire.brand.catalog
import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.email.EmailTemplate
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.shopify.ShopifyProduct
import com.faire.retailers.internal_service.BrandCatalogImportSuccessfulV2
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_IDS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_VARIANT_IDS
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request
import com.faire.shop_integration.UpdateProductsToImportForSalesChannelV2Request.ProductImportPreference.DO_NOT_PUBLISH
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandCatalogImportValidationTest {

    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandCatalogImportService: BrandCatalogImportService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var internalOutgoingEmailServiceApi: FakeInternalOutgoingEmailServiceApi

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        brandFaireInternalClient.addExistenceOfTaxonomyTypeToMap("tt_existing")
        brandLinkId = brandsPosTester.getBrandLinkId()

        // disable product creation and status sync because once the new feature is released brands won't be able to
        // trigger catalog imports manually.
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    private fun assertCatalogImportWasSuccessful(
        totalProductsCount: Long,
        deduplicatedProductsCount: Int = totalProductsCount.toInt(),
        duplicatedProductsCount: Int,
        duplicatedProductVariantsCount: Int,
        importedProductsCount: Long,
        importedProductVariantsCount: Int,
        brandLinkId: Id<DbBrandLink>,
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
    ) {
        transactor.callPrimaryReadOnly { session ->
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = totalProductsCount,
                    // TODO(mgulbronson): Once migration is done this should be different from `totalProductsCount`
                    validated = totalProductsCount.toInt(),
                    deduplicated = deduplicatedProductsCount,
                    duplicated = duplicatedProductsCount,
                    duplicatedVariants = duplicatedProductVariantsCount,
                    imported = importedProductsCount,
                    importedVariants = importedProductVariantsCount,
                    failed = 0,
                    failedVariants = 0,
                )
            }
        }
    }

    private fun createBrandCatalogImport(
        brandCatalogImport: BrandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productSelectionType = PRODUCT_TAGS,
            productCreationLifecycleState = DRAFT,
            productTags = listOf("haha", "hihi"),
        ),
    ): Token<FAIRE_SYNC_CATALOG_IMPORT> {
        return brandsPosTester.createBrandCatalogImport(brandCatalogImport).token!!.toToken()
    }

    private fun runSyncTasksAndCreateManualMatch(
        productOptionToken: Token<PRODUCT_OPTION>,
        externalOptionId: String,
        matchStatus: ManualMatchStatus = ManualMatchStatus.MATCHED,
    ) {
        brandsPosTester.runShopifyProductPullTasks()
        brandsPosTester.runFaireBrandPullTasks()

        brandsPosTester.matchSingle(productOptionToken, externalOptionId, matchStatus)
    }

    @Test
    fun `archived or draft shopify product must not be imported`() {
        // Create shopify products
        val shopifyProductTag = "archived-draft-shopify-products"
        val archivedProduct = shopifyClient.addProduct(
            TestShopifyProductFactory.buildShopifyProduct(
                productIndex = 42,
                tags = shopifyProductTag,
            ),
        )
        val draftProduct = shopifyClient.addProduct(
            TestShopifyProductFactory.buildShopifyProduct(
                productIndex = 43,
                tags = shopifyProductTag,
            ),
        )
        shopifyIntegrationTester.runPullTasks()

        // Mark products as archived and draft
        shopifyClient.updateProduct(archivedProduct.copy(status = ShopifyProduct.Status.archived))
        shopifyClient.updateProduct(draftProduct.copy(status = ShopifyProduct.Status.draft))

        val catalogImports = listOf(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf(shopifyProductTag),
            ),
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_IDS,
                productCreationLifecycleState = DRAFT,
                productIds = listOf(archivedProduct.id.toString(), draftProduct.id.toString()),
            ),
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_VARIANT_IDS,
                productCreationLifecycleState = DRAFT,
                productVariantIds = listOf(
                    archivedProduct.variants.first().id.toString(),
                    draftProduct.variants.first().id.toString(),
                ),
            ),
        )

        for (catalogImport in catalogImports) {
            val importToken = createBrandCatalogImport(catalogImport)

            transactor.callReplicaReadOnly { session ->
                // No products should be imported
                with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
                    assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                    assertThat(failure).isNull()
                    assertThat(this).hasZeroProductCounts()
                }
            }

            assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)).isEmpty()
        }
    }

    @Test
    fun `deleted shopify product must not be imported`() {
        // Create shopify product
        val deletedShopifyTag = "deleted-shopify-product"
        val createdShopifyProduct = shopifyClient.addProduct(
            TestShopifyProductFactory.buildShopifyProduct(
                productIndex = 42,
                tags = deletedShopifyTag,
            ),
        )
        shopifyIntegrationTester.runPullTasks()

        // Delete created shopify product
        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, createdShopifyProduct.id!!)

        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf(deletedShopifyTag),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            // No products should be imported
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasZeroProductCounts()
            }
        }

        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)).isEmpty()
    }

    @Test
    fun `only valid products can be imported`() {
        // The full decision matrix of which conditions make a product invalid (missing image, missing price,
        // non-positive price, currency mismatch, too many variants, too many options) is covered by
        // ShopifyDbPosProductValidatorTest; this test only proves that BrandCatalogImportService actually excludes
        // whatever ShopifyPosProductValidationResultsQueries marks invalid, and that it imports what is left.
        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1, tags = "tag1", productImageMissing = true),
            enrich = false,
        )
        // description is optional for product publishing on Faire
        val productMissingDescription = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 2, tags = "tag1", productDescriptionMissing = true),
            enrich = false,
        )

        val importToken = brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("tag1"),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        transactor.callReplicaReadOnly { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = importToken,
            )
            with(dbImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 2,
                    validated = 1,
                    deduplicated = 1,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 1,
                    importedVariants = 1,
                    failed = 0,
                    failedVariants = 0,
                )
            }
        }

        val createdProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProducts.map { it.name }).containsExactly(productMissingDescription.title)
    }

    @Test
    fun `product with duplicate variation values is skipped and import succeeds`() {
        val tag = "dup-variation-values"
        val validShopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(
                productId = 1,
                numberOfVariants = 2,
                tags = tag,
                specificOptionValues = listOf("Blue", "Green"),
            ),
            enrich = false,
        )
        shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(
                productId = 2,
                numberOfVariants = 3,
                tags = tag,
                specificOptionValues = listOf("Red", "red", "Green"),
            ),
            enrich = false,
        )

        val importToken = brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf(tag),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        transactor.callReplicaReadOnly { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = importToken,
            )
            with(dbImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 2,
                    validated = 2,
                    deduplicated = 2,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 1,
                    importedVariants = 2,
                    failed = 0,
                    failedVariants = 0,
                )
            }
        }

        val createdProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProducts.map { it.name }).containsExactly(validShopifyProduct.title)
    }

    @Test
    fun `shopify products with names longer than 255 are trimmed to size`() {
        val shopifyProductName256Chars = "a".repeat(256)
        shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(
                productId = 1,
                numberOfVariants = 2,
                tags = "tag",
            ).copy(
                title = shopifyProductName256Chars,
            ),
        )

        val importTokenRerunWithSameTags = createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf("tag"),
            ),
        )

        brandsPosTester.inMiskScope {
            brandCatalogImportService.importInBrandLinkScope(importTokenRerunWithSameTags)
        }

        val createdProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProducts.map { it.name }).containsExactly(shopifyProductName256Chars.take(255))
    }

    @Test
    fun `only import products with product listings during catalog import`() {
        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1, tags = "tag1"),
            enrich = false,
        )
        shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 2, tags = "tag1"),
            enrich = false,
        )

        // Unpublish second Shopify product from the sales channel
        shopifyClient.unlistProduct(productId = 2)

        val importToken1 = brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = PUBLISHED,
                productTags = listOf("tag1"),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        // We only expect one product to be persisted and pushed to Faire as there is no product listing for the second one
        transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            val dbPosProductsCount = session.createYawnCriteria(DbPosProductTable).rowCount()
            assertThat(dbPosProductsCount).isEqualTo(1)

            val dbImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = importToken1,
            )
            with(dbImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 1,
                    validated = 1,
                    deduplicated = 1,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 1,
                    importedVariants = 1,
                    failed = 0,
                    failedVariants = 0,
                )
            }
        }
    }

    @Test
    fun `import products in PUBLISHED state`() {
        val validShopifyProduct1 = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1, tags = "tag1"),
            enrich = false,
        )
        val validShopifyProduct2 = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 2, tags = "tag1"),
            enrich = false,
        )

        val importToken = brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productCreationLifecycleState = PUBLISHED,
                productTags = listOf("tag1"),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        val userToken = transactor.callReplicaReadOnly { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = importToken,
            )
            with(dbImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 2,
                    validated = 2,
                    deduplicated = 2,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 2,
                    importedVariants = 2,
                    failed = 0,
                    failedVariants = 0,
                )
            }
            dbImport.user_token
        }

        // Are both the regular and sales channel stores linked to the same Faire Brand token?
        // This isn't allowed in production, and eventually shouldn't be allowed in tests, once
        // [FaireInternalClient] understands multiple brands can exist
        val createdProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProducts.single { it.name == validShopifyProduct1.title }.lifecycleState)
            .isEqualTo(LifecycleState.PUBLISHED)
        assertThat(createdProducts.single { it.name == validShopifyProduct2.title }.lifecycleState)
            .isEqualTo(LifecycleState.PUBLISHED)

        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()
        with(email) {
            assertThat(template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_SUCCESS_NOTIFICATION_V2.name)
            assertThat(toUserToken).isEqualTo(userToken.id)

            val emailData = gson.fromJson<BrandCatalogImportSuccessfulV2>(data_!!)
            assertThat(emailData.importedProductsCount).isEqualTo(2L)
            assertThat(emailData.brandToken).isEqualTo(brandsPosTester.brandToken.id)
            assertThat(emailData.importedAsDraft).isFalse()
        }
    }

    @Test
    fun `skip importing products when the import preference flag is false`() {
        val shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1),
            enrich = false,
        )

        brandsPosTester.runShopifyProductPullTasks()

        brandsPosTester.updateProductsToImportForSalesChannelV2(
            request = UpdateProductsToImportForSalesChannelV2Request(
                productImportPreference = DO_NOT_PUBLISH,
                externalIds = listOf(shopifyProduct.id!!.toString()),
            ),
        )

        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        // products that have been marked as DO_NOT_PUBLISH should not be imported, and not included in
        // these counts
        assertCatalogImportWasSuccessful(
            totalProductsCount = 0,
            deduplicatedProductsCount = 0,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 0,
            importedProductVariantsCount = 0,
            brandLinkId = brandLinkId,
            importToken = importToken,
        )
    }

    @Test
    fun `skip importing products that already have a non-deleted manually match for any of its options`() {
        val shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1),
            enrich = false,
        )
        val faireProduct = createFaireProduct()
        runSyncTasksAndCreateManualMatch(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants[0].id!!.toString(),
        )

        val newShopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 2),
            enrich = false,
        )

        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 2,
            // Skip shopifyProduct because it's already matched by option
            deduplicatedProductsCount = 1,
            duplicatedProductsCount = 1,
            duplicatedProductVariantsCount = 1,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = brandLinkId,
            importToken = importToken,
        )

        with(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)) {
            assertThat(this).hasSize(2)
            assertThat(this)
                .extracting<String> { it.name }
                .containsExactlyInAnyOrder(
                    faireProduct.name,
                    newShopifyProduct.title,
                )
        }
    }

    @Test
    fun `import products with validation errors when auto sync is enabled`() {
        // enable auto sync
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            true,
        )

        // fail requests to create products as PUBLISHED
        brandFaireInternalClient.productCreationFailureByRequest = { request ->
            when (request.product!!.lifecycleState) {
                LifecycleState.PUBLISHED -> ApiFailureException(
                    ApiFailure(
                        requestMethod = "POST",
                        requestUrl = "/products",
                        message = "Bad request",
                        reason = ApiFailureReason.BAD_REQUEST,
                    ),
                )
                else -> null
            }
        }

        // setup products with validation errors
        val allProducts = mutableListOf<ShopifyProduct>()
        allProducts += shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1, tags = "tag1", productImageMissing = true),
            enrich = false,
        )
        allProducts += shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 2, tags = "tag1", productDescriptionMissing = true),
            enrich = false,
        )
        allProducts += shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 3, tags = "tag1", productOptionPricesMissing = true),
            enrich = false,
        )
        allProducts += shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 4, tags = "tag1", pricesHaveNonPositiveValues = true),
            enrich = false,
        )
        allProducts += shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 5, tags = "tag1", pricesMismatchBrandCurrency = true),
            enrich = false,
        )
        allProducts += shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 6, tags = "tag1"),
            enrich = false,
        )

        val importToken = brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = PUBLISHED,
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        transactor.callReplicaReadOnly { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = importToken,
            )
            with(dbImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 6,
                    validated = 6,
                    deduplicated = 6,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 6,
                    importedVariants = 6,
                    failed = 0,
                    failedVariants = 0,
                )
            }
        }

        val createdProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProducts.map { it.name }).containsExactlyInAnyOrderElementsOf(allProducts.map { it.title })

        // these are logged when products are attempted to be pushed as PUBLISHED and then fail
        assertThat(TestErrorAppender.takeMessages()).allSatisfy { message ->
            assertThat(message).contains("BAD_REQUEST(INVALID_REQUEST): While calling POST /products")
        }
    }

    @Test
    fun `when product auto creation is enabled, fallback to creating the product as draft`() {
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            true,
        )

        shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 0, numberOfVariants = 2))

        brandFaireInternalClient.productCreationFailureByRequest = { request ->
            when (request.product!!.lifecycleState) {
                LifecycleState.PUBLISHED -> ApiFailureException(
                    ApiFailure(
                        requestMethod = "POST",
                        requestUrl = "/products",
                        message = "Bad request",
                        reason = ApiFailureReason.BAD_REQUEST,
                    ),
                )
                else -> null
            }
        }

        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = PUBLISHED,
            ),
        )

        val posProductId = transactor.callReplicaReadOnly { session ->
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(total_products_count).isEqualTo(1)
                assertThat(imported_products_count).isEqualTo(1)
                assertThat(imported_product_variants_count).isEqualTo(2)
                assertThat(failedProductsCount).isEqualTo(0)
                assertThat(failedProductVariantsCount).isEqualTo(0)
            }

            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, "0").id
        }

        val errorLog = TestErrorAppender.takeLastEntry()
        assertThat(errorLog!!.message).contains("Could not create product as PUBLISHED, falling back to DRAFT")
        assertThat(errorLog.metadata).containsEntry("posProductId", posProductId)
    }

    private fun createFaireProduct(): Product {
        return productBuilderProvider.get()
            .setLifecycleState(UNPUBLISHED)
            .setUnitMultiplier(1L)
            .setImages(listOf())
            .addProductOption(
                productVariants = listOf(),
                brandCode = "ABC-123 ${SecureRandomString.random(6)}",
            ) { lifecycleState = UNPUBLISHED }
            .build(brandsPosTester.brandToken)
    }
}
