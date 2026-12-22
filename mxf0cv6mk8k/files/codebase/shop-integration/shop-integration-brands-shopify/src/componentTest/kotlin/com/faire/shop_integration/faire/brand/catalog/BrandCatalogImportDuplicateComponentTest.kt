package com.faire.shop_integration.faire.brand.catalog
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.common.SecureRandomString
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.shopify.ShopifyProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.PUBLISHED
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJob
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJobHandler
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductImagesGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeProductImagesGraphQLClient.MediaImageInput
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import com.graphql.client.shopify.generated.enums.MediaStatus
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandCatalogImportDuplicateComponentTest {

    @MiskTestModule
    val module = Modules.override(TestBrandsShopifyModule()).with(
        object : KAbstractModule() {
            @Provides
            @Named("brandPosProductOptionImportEnableListeners")
            fun provideEnableListeners(): Boolean = false
        },
    )

    @Inject
    private lateinit var brandCatalogImportService: BrandCatalogImportService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var productImagesGraphQLClient: FakeProductImagesGraphQLClient

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var createFaireBrandProductJobHandler: CreateFaireBrandProductJobHandler

    @Inject
    private lateinit var migratorService: TestMigratorService

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        migratorService.startService()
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

    private fun listShopifyProduct(shopifyProduct: ShopifyProduct, shopifyClient: FakeShopifyClient) {
        shopifyWebhookService.toggleWebhooks(true)
        shopifyClient.listProduct(shopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueue()
        shopifyWebhookService.toggleWebhooks(false)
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

    private fun unlistShopifyProduct(shopifyProduct: ShopifyProduct, shopifyClient: FakeShopifyClient) {
        shopifyWebhookService.toggleWebhooks(true)
        shopifyClient.unlistProduct(shopifyProduct.id!!)
        shopifyWebhookService.flushWebhookQueue()
        shopifyWebhookService.toggleWebhooks(false)
    }

    private data class DeletedMatchedFaireOptionSetup(
        val deletedProductOptionToken: Token<PRODUCT_OPTION>,
        val newFaireProductOptionToken: Token<PRODUCT_OPTION>,
    )

    private fun deleteMatchedFaireOptionAfterCatalogImport(
        faireProduct: Product,
    ): DeletedMatchedFaireOptionSetup {
        val faireProductWithNewOption = optionMatchingTestHelper.addNewOptionToFaireProduct(
            faireProduct = faireProduct,
            variationValue = "new option value",
            brandToken = brandsPosTester.brandToken,
        )

        val deletedProductOptionToken = faireProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        val newFaireProductOptionToken = faireProductWithNewOption.options
            .single { it.variations.single().value_ == "new option value" }
            .token!!.toToken<PRODUCT_OPTION>()
        serviceEventFixture.updateProductOption(deletedProductOptionToken) {
            it.copy(lifecycleState = LifecycleState.SOFT_DELETED, state = DELETED)
        }
        brandsPosTester.runFaireBrandPullTasks()

        return DeletedMatchedFaireOptionSetup(
            deletedProductOptionToken = deletedProductOptionToken,
            newFaireProductOptionToken = newFaireProductOptionToken,
        )
    }

    private fun setupCatalogImportWithDeletedMatchedFaireOption() {
        val (_, faireProduct, _) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )
        deleteMatchedFaireOptionAfterCatalogImport(faireProduct)
    }

    @Test
    fun `re-import does not duplicate product if the only product option matched is deleted from faire (but not the product)`() {
        // First catalog import
        val (_, faireProduct, importToken) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = brandLinkId,
            importToken = importToken.toToken(),
        )

        val faireProductsAfterCatalogImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterCatalogImport).hasSize(1)
        with(faireProduct) {
            assertThat(name).isEqualTo("Product Title 2")
            assertThat(options).hasSize(1)
        }

        val deletedMatchedFaireOptionSetup = deleteMatchedFaireOptionAfterCatalogImport(faireProduct = faireProduct)

        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandProductOptionMatchCreated = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandLinkId,
                faireOptionToken = deletedMatchedFaireOptionSetup.deletedProductOptionToken,
            )
            assertThat(dbFaireBrandProductOptionMatchCreated.match_status).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)

            val dbFaireBrandProductOptionMatchNew = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session = session,
                brandLinkId = brandLinkId,
                faireOptionToken = deletedMatchedFaireOptionSetup.newFaireProductOptionToken,
            )
            assertThat(dbFaireBrandProductOptionMatchNew.match_status).isEqualTo(MatchStatus.UNMATCHED)
        }

        // Second catalog import
        val secondImportToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, secondImportToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 1,
                    validated = 1,
                    deduplicated = 1,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 0,
                    importedVariants = 0,
                    failed = 1,
                    failedVariants = 1,
                )
            }
        }

        val faireProductsAfterSecondCatalogImport =
            brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterSecondCatalogImport.map { it.token })
            .containsExactly(faireProduct.token)

        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandProductOptionMatchCreated = BrandProductOptionMatchQueries.findInMatchStatuses(
                session = session,
                brandLinkId = brandLinkId,
                matchStatuses = setOf(MatchStatus.UNMATCHED, MatchStatus.DELETED_FROM_FAIRE, MatchStatus.MATCHED),
            )
            assertThat(dbFaireBrandProductOptionMatchCreated.map { it.match_status })
                .containsExactlyInAnyOrder(MatchStatus.UNMATCHED, MatchStatus.DELETED_FROM_FAIRE)
        }
    }

    @Test
    fun `re-import duplicates product when the shared idempotence prefix is off and the matched option is deleted from faire`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHARED_FAIRE_PRODUCT_IDEMPOTENCE_PREFIX_260917, false)

        val (_, faireProduct, importToken) = optionMatchingTestHelper.seedMatchedProductPair(
            brandsPosTester = brandsPosTester,
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = brandLinkId,
            importToken = importToken.toToken(),
        )

        deleteMatchedFaireOptionAfterCatalogImport(faireProduct = faireProduct)

        val secondImportToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = brandLinkId,
            importToken = secondImportToken,
        )

        val faireProductsAfterSecondCatalogImport =
            brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterSecondCatalogImport).hasSize(2)
        assertThat(faireProductsAfterSecondCatalogImport.map { it.options.size }).containsExactlyInAnyOrder(1, 2)
        val duplicatedFaireProduct = faireProductsAfterSecondCatalogImport.single { it.token != faireProduct.token }
        assertThat(duplicatedFaireProduct.options).hasSize(1)

        transactor.callPrimaryReadOnly { session ->
            val dbFaireBrandProductOptionMatches = BrandProductOptionMatchQueries.findInMatchStatuses(
                session = session,
                brandLinkId = brandLinkId,
                matchStatuses = setOf(MatchStatus.UNMATCHED, MatchStatus.DELETED_FROM_FAIRE, MatchStatus.MATCHED),
            )
            assertThat(dbFaireBrandProductOptionMatches.map { it.match_status })
                .containsExactlyInAnyOrder(MatchStatus.UNMATCHED, MatchStatus.DELETED_FROM_FAIRE, MatchStatus.MATCHED)
        }
    }

    @Test
    fun `catalog import records loud failure when catalogs returns existing product without requested option`() {
        setupCatalogImportWithDeletedMatchedFaireOption()

        val secondImportToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, secondImportToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 1,
                    validated = 1,
                    deduplicated = 1,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 0,
                    importedVariants = 0,
                    failed = 1,
                    failedVariants = 1,
                )
            }
        }
    }

    @Test
    fun `re-import will re-import if the product is deleted from faire`() {
        val shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 0, tags = "tag"))
        shopifyIntegrationTester.runPullTasks()

        val importToken = createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productTags = listOf("tag"),
                productCreationLifecycleState = DRAFT,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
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

            val dbOptionMatches = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
            with(dbOptionMatches.single()) {
                assertThat(pos_product_option?.product?.external_id).isEqualTo(shopifyProduct.id.toString())
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
            }
        }

        val createdProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(createdProduct.name).isEqualTo("Product Title 0")

        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = createdProduct.token!!.toToken<PRODUCT>(),
        )
        brandsPosTester.runFaireBrandPullTasks()
        transactor.callReplicaReadOnly { session ->
            val dbOptionMatches = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
            with(dbOptionMatches.single()) {
                assertThat(pos_product_option?.product?.external_id).isEqualTo(shopifyProduct.id.toString())
                assertThat(match_status).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
            }
        }

        // run new instance of import with same tags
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

        // re-running with same tags shouldn't create duplicate of the deleted product in Faire
        with(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()) {
            assertThat(name).isEqualTo("Product Title 0")
        }
        with(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id, includeDeleted = true)) {
            assertThat(this).hasSize(2)
            assertThat(map { it.name }).containsExactlyInAnyOrder(
                "Product Title 0",
                "Product Title 0",
            )
        }

        transactor.callReplicaReadOnly { session ->
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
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

            val dbOptionMatches = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
            assertThat(dbOptionMatches).isNotEmpty()
            assertThat(dbOptionMatches).allSatisfy { dbOptionMatch ->
                assertThat(dbOptionMatch.pos_product_option?.product?.external_id).isEqualTo(shopifyProduct.id.toString())
            }
            assertThat(dbOptionMatches.map { it.match_status })
                .containsExactlyInAnyOrder(MatchStatus.DELETED_FROM_FAIRE, MatchStatus.MATCHED)
        }
    }

    @Test
    fun `re-import creates a new product when the earlier product was deleted from faire after its match moved to another pos product`() {
        val originalShopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 0, tags = "tag"),
        )
        val replacementShopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1))
        shopifyIntegrationTester.runPullTasks()
        createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productTags = listOf("tag"),
                productCreationLifecycleState = DRAFT,
            ),
        )
        val earlierFaireProductToken = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
            .single()
            .token!!
            .toToken<PRODUCT>()
        val originalPosProductId = transactor.callPrimary { session ->
            val replacementPosProductOption = PosProductQueries
                .singleByExternalId(session, brandsPosTester.posLinkId!!, replacementShopifyProduct.id.toString())
                .options
                .single()
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
                .single()
                .pos_product_option = replacementPosProductOption
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, originalShopifyProduct.id.toString()).id
        }
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = earlierFaireProductToken,
        )
        brandsPosTester.runFaireBrandPullTasks()

        val reImportToken = createBrandCatalogImport(
            TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_TAGS,
                productTags = listOf("tag"),
                productCreationLifecycleState = DRAFT,
            ),
        )
        brandsPosTester.inMiskScope {
            brandCatalogImportService.importInBrandLinkScope(reImportToken)
        }

        val newFaireProductToken = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
            .single()
            .token!!
            .toToken<PRODUCT>()
        assertThat(newFaireProductToken).isNotEqualTo(earlierFaireProductToken)
        transactor.callReplicaReadOnly { session ->
            assertThat(
                BrandProductOptionMatchQueries.getMatchedPosProductIdsForFaireProductToken(
                    session = session,
                    brandLinkId = brandLinkId,
                    faireProductToken = newFaireProductToken,
                ),
            ).containsExactly(originalPosProductId)
        }
    }

    @Test
    fun `do not duplicate product that was imported, then had its listing unpublished from faire and published again`() {
        val shopifySalesChannelBrandTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .shopifyStoreId("sales-channel")
            .buildBrandTester()
        val salesChannelShopifyClient = shopifySalesChannelBrandTester.getShopifyClient()
        val brandToken = shopifySalesChannelBrandTester.brandToken

        val initialFaireProducts = brandFaireInternalClient.getAllProducts(brandToken.id)
        assertThat(initialFaireProducts).isEmpty()

        // First catalog import
        val shopifyProduct = salesChannelShopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1),
            enrich = false,
        )

        val importToken = shopifySalesChannelBrandTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = PUBLISHED,
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = shopifySalesChannelBrandTester.getBrandLinkId(),
            importToken = importToken,
        )

        val faireProductAfterCatalogImport = brandFaireInternalClient.getAllProducts(brandToken.id).single()
        with(faireProductAfterCatalogImport) {
            assertThat(options).hasSize(1)
            assertThat(lifecycleState).isEqualTo(LifecycleState.PUBLISHED)
        }

        // Second catalog import - after unpublishing product listing
        unlistShopifyProduct(shopifyProduct, salesChannelShopifyClient)

        val secondImportToken = shopifySalesChannelBrandTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = PUBLISHED,
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        assertCatalogImportWasSuccessful(
            totalProductsCount = 0, // product listing is unpublished
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 0,
            importedProductVariantsCount = 0,
            brandLinkId = shopifySalesChannelBrandTester.getBrandLinkId(),
            importToken = secondImportToken,
        )

        // Third catalog import - after re-publishing product listing
        listShopifyProduct(shopifyProduct, salesChannelShopifyClient)

        val thirdImportToken = shopifySalesChannelBrandTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = PUBLISHED,
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            deduplicatedProductsCount = 0, // do not duplicate product
            duplicatedProductsCount = 1,
            duplicatedProductVariantsCount = 1,
            importedProductsCount = 0,
            importedProductVariantsCount = 0,
            brandLinkId = shopifySalesChannelBrandTester.getBrandLinkId(),
            importToken = thirdImportToken,
        )

        val faireProductsAfterSecondCatalogImport = brandFaireInternalClient.getAllProducts(brandToken.id)
        assertThat(faireProductsAfterSecondCatalogImport).hasSize(1) // product is not duplicated
        assertThat(faireProductsAfterSecondCatalogImport.single().lifecycleState).isEqualTo(LifecycleState.UNPUBLISHED)
    }

    @Test
    fun `do not duplicate product if product option match is ignored`() {
        val initialFaireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(initialFaireProducts).isEmpty()

        // First catalog import
        val shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1),
            enrich = false,
        )
        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = brandLinkId,
            importToken = importToken,
        )

        val faireProductAfterCatalogImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(faireProductAfterCatalogImport.options).hasSize(1)

        // Second catalog import - After ignore match
        runSyncTasksAndCreateManualMatch(
            productOptionToken = faireProductAfterCatalogImport.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants[0].id!!.toString(),
            matchStatus = ManualMatchStatus.IGNORED,
        )

        val secondImportToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = brandLinkId,
            importToken = secondImportToken,
        )

        val faireProductsAfterSecondCatalogImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterSecondCatalogImport.map { it.token })
            .containsExactly(faireProductAfterCatalogImport.token)
    }

    @Test
    fun `duplicate product if product option match is ignored and the shared idempotence prefix is off`() {
        settingsMutator.writeSingleValue(ShopIntegrationSetting.ENABLE_SHARED_FAIRE_PRODUCT_IDEMPOTENCE_PREFIX_260917, false)

        val shopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 1),
            enrich = false,
        )
        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = brandLinkId,
            importToken = importToken,
        )

        val faireProductAfterCatalogImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()

        runSyncTasksAndCreateManualMatch(
            productOptionToken = faireProductAfterCatalogImport.options.single().token!!.toToken(),
            externalOptionId = shopifyProduct.variants[0].id!!.toString(),
            matchStatus = ManualMatchStatus.IGNORED,
        )

        val secondImportToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = brandLinkId,
            importToken = secondImportToken,
        )

        val faireProductsAfterSecondCatalogImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterSecondCatalogImport).hasSize(2)
    }

    @Test
    fun `catalog import reuses Faire product created by auto-creation job`() {
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            true,
        )
        brandsPosTester.updateBrandSettings { brandLinkSettings ->
            brandLinkSettings.copy(importProductsToFaireAs = DRAFT)
        }

        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(TestShopifyProducts.buildShopifyProductWithConditions(id = 1)).product!!
        }

        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            ).id
        }

        if (brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).isEmpty()) {
            val jobRun = createFaireBrandProductJobHandler.handle(
                CreateFaireBrandProductJob(
                    brandLinkToken = brandsPosTester.brandLinkToken!!,
                    posProductId = posProductId,
                    changeSet = null,
                ),
            )
            assertThat(jobRun.state).isEqualTo(RunState.DONE)
        }

        val faireProductAfterJob = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()

        transactor.callPrimary { session ->
            for (match in BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)) {
                session.delete(match)
            }
        }

        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        val faireProductsAfterImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterImport.map { it.token }).containsExactly(faireProductAfterJob.token)

        transactor.callPrimaryReadOnly { session ->
            val matches = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)
            assertThat(matches).hasSize(1)
            with(matches.single()) {
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(faire_product_option.product.token.id).isEqualTo(faireProductAfterJob.token)
            }
        }

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = brandLinkId,
            importToken = importToken,
        )
    }

    @Test
    fun `do not import new variants from a pos product already imported`() {
        val initialFaireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(initialFaireProducts).isEmpty()

        // First catalog import
        val shopifyProduct = productsGraphQLClient.createProduct(
            merchantId = brandsPosTester.posMerchantId,
            query = TestShopifyProducts.buildShopifyCreateProductWithConditions(id = 1),
        ).productSet!!.product!!
        productImagesGraphQLClient.updateProductImages(
            merchantId = brandsPosTester.posMerchantId,
            productId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id).toLong(),
            mediaImages = listOf(
                MediaImageInput(
                    status = MediaStatus.READY,
                    url = "https://www.example.com/${SecureRandomString.random(6)}.png",
                ),
            ),
        )
        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            duplicatedProductsCount = 0,
            duplicatedProductVariantsCount = 0,
            importedProductsCount = 1,
            importedProductVariantsCount = 1,
            brandLinkId = brandLinkId,
            importToken = importToken,
        )

        val faireProductsAfterCatalogImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterCatalogImport).hasSize(1)
        assertThat(faireProductsAfterCatalogImport[0].options).hasSize(1)

        // Second catalog import
        productsGraphQLClient.createProductVariant(
            merchantId = brandsPosTester.posMerchantId,
            query = TestShopifyProducts.getNewVariantForProductQuery(shopifyProduct),
        )

        val secondImportToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            // Skip shopifyProduct because it already has an option matched (we do not import new variants)
            deduplicatedProductsCount = 0,
            duplicatedProductsCount = 1,
            duplicatedProductVariantsCount = 2, // We still consider the new variant as duplicated
            importedProductsCount = 0,
            importedProductVariantsCount = 0,
            brandLinkId = brandLinkId,
            importToken = secondImportToken,
        )

        val faireProductsAfterSecondCatalogImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterSecondCatalogImport).hasSize(1) // no product is duplicated
        assertThat(faireProductsAfterSecondCatalogImport[0].options).hasSize(1)
        assertThat(faireProductsAfterSecondCatalogImport[0].options[0].token)
            .isEqualTo(faireProductsAfterCatalogImport[0].options[0].token)
    }

    @Test
    fun `do not import new variants from a pos product that already has a manually matched pos product option match`() {
        val shopifyProduct = productsGraphQLClient.createProduct(
            merchantId = brandsPosTester.posMerchantId,
            query = TestShopifyProducts.buildShopifyCreateProductWithConditions(id = 1),
        ).productSet!!.product!!
        productImagesGraphQLClient.updateProductImages(
            merchantId = brandsPosTester.posMerchantId,
            productId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id).toLong(),
            mediaImages = listOf(
                MediaImageInput(
                    status = MediaStatus.READY,
                    url = "https://www.example.com/${SecureRandomString.random(6)}.png",
                ),
            ),
        )
        val faireProduct = createFaireProduct()

        runSyncTasksAndCreateManualMatch(
            productOptionToken = faireProduct.options.single().token!!.toToken(),
            externalOptionId = ShopifyGid.parseSafeAndGetId(
                ShopifyGid.Type.PRODUCT_VARIANT,
                shopifyProduct.variants.nodes.first().id,
            ),
        )

        val initialFaireProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(initialFaireProducts).hasSize(1)
        assertThat(initialFaireProducts[0].options).hasSize(1)

        // New variant created on Shopify and catalog import is triggered
        productsGraphQLClient.createProductVariant(
            merchantId = brandsPosTester.posMerchantId,
            query = TestShopifyProducts.getNewVariantForProductQuery(shopifyProduct),
        )

        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        assertCatalogImportWasSuccessful(
            totalProductsCount = 1,
            // Skip shopifyProduct because it already has an option matched (we do not import new variants)
            deduplicatedProductsCount = 0,
            duplicatedProductsCount = 1,
            duplicatedProductVariantsCount = 2, // We still consider the new variant as duplicated
            importedProductsCount = 0,
            importedProductVariantsCount = 0,
            brandLinkId = brandLinkId,
            importToken = importToken,
        )

        val faireProductsAfterCatalogImport = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(faireProductsAfterCatalogImport).hasSize(1) // no product is duplicated
        assertThat(faireProductsAfterCatalogImport[0].options).hasSize(1)
        assertThat(faireProductsAfterCatalogImport[0].options[0].token).isEqualTo(initialFaireProducts[0].options[0].token)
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
