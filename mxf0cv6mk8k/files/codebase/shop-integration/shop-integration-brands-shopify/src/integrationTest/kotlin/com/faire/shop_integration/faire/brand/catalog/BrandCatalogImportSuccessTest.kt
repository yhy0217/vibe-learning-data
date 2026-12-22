package com.faire.shop_integration.faire.brand.catalog
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.email.EmailTemplate
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.metrics.FakeMetricsClient
import com.faire.metrics.model.TypedMetric
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.proto.shopify.ShopifyImage
import com.faire.retailers.internal_service.BrandCatalogImportSuccessful
import com.faire.retailers.internal_service.BrandCatalogImportSuccessfulV2
import com.faire.retailers.internal_service.CreateImageResponse
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_IDS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_VARIANT_IDS
import com.faire.shop_integration.BrandProductOptionMatchDetails
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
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
internal class BrandCatalogImportSuccessTest {

    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandCatalogImportService: BrandCatalogImportService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var internalOutgoingEmailServiceApi: FakeInternalOutgoingEmailServiceApi

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var metricsClient: FakeMetricsClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var brandsPosTester: BrandsPosTester

    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()

        // disable product creation and status sync because once the new feature is released brands won't be able to
        // trigger catalog imports manually.
        settingsMutator.writeSingleValue(
            ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )
    }

    private fun assertMetric(
        metricIdentifier: String,
        value: Double = 1.0,
    ) {
        with(
            metricsClient.getMetricsByTypeAndIdentifier(
                type = TypedMetric.MetricType.COUNTER,
                name = metricIdentifier,
            )!!,
        ) {
            assertThat(metric.value).isEqualTo(value)
        }
    }

    private fun assertNotMetric(metricIdentifier: String) {
        val metric = metricsClient.getMetricsByTypeAndIdentifier(
            type = TypedMetric.MetricType.COUNTER,
            name = metricIdentifier,
        )
        assertThat(metric).isNull()
    }

    private fun assertOptionLevelMatches(
        session: ReadSession,
        dbFaireBrandProductOptionMatches: List<DbBrandProductOptionMatch>,
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
    ) {
        for (dbOptionMatch in dbFaireBrandProductOptionMatches) {
            with(dbOptionMatch) {
                assertThat(match_status).isEqualTo(MatchStatus.MATCHED)
                assertThat(match_source).isEqualTo(BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_IMPORT)
                assertThat(faire_product_option.sku).isNotBlank()
                assertThat(faire_product_option.sku).isEqualTo(pos_product_option!!.sku)
                assertThat(brandCatalogImport?.token).isEqualTo(importToken)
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

    @Test
    fun `successfully import by product Ids`() {
        val shopifyProduct1 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2),
            enrich = false,
        )
        val shopifyProduct2 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 2, numberOfVariants = 2),
            enrich = false,
        )
        val invalidShopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 3, productImageMissing = true),
            enrich = false,
        )

        val importToken = brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_IDS,
                productCreationLifecycleState = DRAFT,
                productIds = listOf(
                    shopifyProduct1.id.toString(),
                    shopifyProduct2.id.toString(),
                    invalidShopifyProduct.id.toString(),
                ),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        val userToken = transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = importToken,
            )

            with(dbBrandCatalogImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 3,
                    validated = 2,
                    deduplicated = 2,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 2,
                    importedVariants = 4,
                    failed = 0,
                    failedVariants = 0,
                )
            }
            dbBrandCatalogImport.user_token
        }

        val createdProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProducts.map { it.name }).containsExactlyInAnyOrder(
            shopifyProduct1.title,
            shopifyProduct2.title,
        )

        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()
        with(email) {
            assertThat(template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_SUCCESS_NOTIFICATION_V2.name)
            assertThat(toUserToken).isEqualTo(userToken.id)

            val emailData = gson.fromJson<BrandCatalogImportSuccessfulV2>(data_!!)
            assertThat(emailData.importedProductsCount).isEqualTo(2L)
            assertThat(emailData.brandToken).isEqualTo(brandsPosTester.brandToken.id)
            assertThat(emailData.importedAsDraft).isTrue()
        }
    }

    @Test
    fun `successfully import by product variant Ids`() {
        val shopifyProduct1 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2),
            enrich = false,
        )
        val shopifyProduct2 = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 2, numberOfVariants = 2),
            enrich = false,
        )
        val invalidShopifyProduct = shopifyClient.addProduct(
            TestShopifyProducts.buildShopifyProductWithConditions(id = 3, productImageMissing = true),
            enrich = false,
        )

        val importToken = brandsPosTester.createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_VARIANT_IDS,
                productCreationLifecycleState = DRAFT,
                productVariantIds = listOf(
                    shopifyProduct1.variants.first().id.toString(),
                    shopifyProduct2.variants.first().id.toString(),
                    shopifyProduct2.variants.last().id.toString(),
                    invalidShopifyProduct.variants.single().id.toString(),
                ),
            ),
        ).token!!.toToken<FAIRE_SYNC_CATALOG_IMPORT>()

        val userToken = transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(
                session = session,
                brandLinkId = brandsPosTester.getBrandLinkId(),
                token = importToken,
            )

            with(dbBrandCatalogImport) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 3,
                    validated = 2,
                    deduplicated = 2,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 2,
                    importedVariants = 3,
                    failed = 0,
                    failedVariants = 0,
                )
            }
            dbBrandCatalogImport.user_token
        }

        val createdProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProducts.map { it.name }).containsExactlyInAnyOrder(
            shopifyProduct1.title,
            shopifyProduct2.title,
        )

        val faireProduct1 = createdProducts.single { it.name == shopifyProduct1.title }
        assertThat(faireProduct1.options).hasSize(1)
        assertThat(faireProduct1.options.single().sku).isEqualTo(shopifyProduct1.variants.first().sku)

        val faireProduct2 = createdProducts.single { it.name == shopifyProduct2.title }
        assertThat(faireProduct2.options).hasSize(2)
        assertThat(faireProduct2.options.map { it.sku }).containsExactlyInAnyOrder(
            shopifyProduct2.variants.first().sku,
            shopifyProduct2.variants.last().sku,
        )

        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()
        with(email) {
            assertThat(template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_SUCCESS_NOTIFICATION_V2.name)
            assertThat(toUserToken).isEqualTo(userToken.id)

            val emailData = gson.fromJson<BrandCatalogImportSuccessfulV2>(data_!!)
            assertThat(emailData.importedProductsCount).isEqualTo(2L)
            assertThat(emailData.brandToken).isEqualTo(brandsPosTester.brandToken.id)
            assertThat(emailData.importedAsDraft).isTrue()
        }
    }

    @Test
    fun `successful import and re-import by tag`() {
        // Setup Shopify Products with different tags, some with duplicates and partial matches.
        listOf(
            TestShopifyProducts.buildValidShopifyProduct(productId = 0, tags = "hihi, hehe"), // import
            TestShopifyProducts.buildValidShopifyProduct(productId = 1, tags = "lol, haha"), // import
            TestShopifyProducts.buildValidShopifyProduct(productId = 2, tags = "nanana, lol"), // don't import; No tags match
            TestShopifyProducts.buildValidShopifyProduct(productId = 3, tags = "hihi, haha"), // import
        ).map { shopifyClient.addProduct(it) }
        shopifyIntegrationTester.runPullTasks()

        val originalImportToken = createBrandCatalogImport()

        val userToken = transactor.callReplicaReadOnly { session ->
            // Should populate correct states and product counts
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, originalImportToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 3,
                    validated = 3,
                    deduplicated = 3,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 3,
                    importedVariants = 3,
                    failed = 0,
                    failedVariants = 0,
                )
            }

            val dbFaireBrandProductOptionMatches = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)

            // Shopify side of the match
            assertThat(dbFaireBrandProductOptionMatches.map { it.pos_product_option!!.sku }).containsExactlyInAnyOrder(
                "sku-0.1",
                "sku-1.1",
                "sku-3.1",
            )
            // Faire side of the match
            assertThat(dbFaireBrandProductOptionMatches.map { it.faire_product_option.sku }).containsExactlyInAnyOrder(
                "sku-0.1",
                "sku-1.1",
                "sku-3.1",
            )

            assertOptionLevelMatches(session, dbFaireBrandProductOptionMatches, originalImportToken)

            BrandCatalogImportQueries.findByToken(session, brandLinkId, originalImportToken).user_token
        }

        val createdProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProducts).hasSize(3)
        assertThat(createdProducts.map { it.name }).containsExactlyInAnyOrder(
            "Product Title 0",
            "Product Title 1",
            "Product Title 3",
        )

        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()
        with(email) {
            assertThat(template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_SUCCESS_NOTIFICATION_V2.name)
            assertThat(toUserToken).isEqualTo(userToken.id)

            val emailData = gson.fromJson<BrandCatalogImportSuccessfulV2>(data_!!)
            assertThat(emailData.importedProductsCount).isEqualTo(3L)
            assertThat(emailData.brandToken).isEqualTo(brandsPosTester.brandToken.id)
            assertThat(emailData.importedAsDraft).isTrue()
        }

        // run new instance of import with same tags
        val importTokenRerunWithSameTags = createBrandCatalogImport()
        brandsPosTester.inMiskScope {
            brandCatalogImportService.importInBrandLinkScope(importTokenRerunWithSameTags)
        }

        // re-running with same tags shouldn't create duplicate products in Faire
        with(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)) {
            assertThat(this).hasSize(3)
            assertThat(map { it.name }).containsExactlyInAnyOrder(
                "Product Title 0",
                "Product Title 1",
                "Product Title 3",
            )
        }

        // No new emails were produced by import re-run
        assertThat(internalOutgoingEmailServiceApi.outgoingEmails.count()).isEqualTo(1)

        transactor.callReplicaReadOnly { session ->
            // Should populate correct states and product counts
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importTokenRerunWithSameTags)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 3,
                    validated = 3,
                    deduplicated = 0,
                    duplicated = 3,
                    duplicatedVariants = 3,
                    imported = 0,
                    importedVariants = 0,
                    failed = 0,
                    failedVariants = 0,
                )
            }

            // re-run with same tags shouldn't duplicate match entries
            val dbFaireBrandProductOptionMatches = BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)

            // Shopify side of the match
            assertThat(dbFaireBrandProductOptionMatches.map { it.pos_product_option!!.sku }).containsExactlyInAnyOrder(
                "sku-0.1",
                "sku-1.1",
                "sku-3.1",
            )

            // Faire side of the match
            assertThat(dbFaireBrandProductOptionMatches.map { it.faire_product_option.sku }).containsExactlyInAnyOrder(
                "sku-0.1",
                "sku-1.1",
                "sku-3.1",
            )

            assertOptionLevelMatches(session, dbFaireBrandProductOptionMatches, originalImportToken)
        }
    }

    @Test
    fun `successfully import all products when tags are not specified`() {
        // Setup Shopify Products with no tags.
        repeat(4) { i ->
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = i.toLong(), numberOfVariants = 3))
        }
        shopifyIntegrationTester.runPullTasks()

        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
                productTags = listOf(),
            ),
        )

        val userToken = transactor.callReplicaReadOnly { session ->
            // Should populate correct states and product counts
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.SUCCEEDED)
                assertThat(failure).isNull()
                assertThat(this).hasProductCounts(
                    total = 4,
                    validated = 4,
                    deduplicated = 4,
                    duplicated = 0,
                    duplicatedVariants = 0,
                    imported = 4,
                    importedVariants = 12,
                    failed = 0,
                    failedVariants = 0,
                )
            }

            BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken).user_token
        }

        val createdProducts = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
        assertThat(createdProducts.map { it.name }).containsExactlyInAnyOrder(
            "Product Title 0",
            "Product Title 1",
            "Product Title 2",
            "Product Title 3",
        )

        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()
        with(email) {
            assertThat(template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_SUCCESS_NOTIFICATION_V2.name)
            assertThat(toUserToken).isEqualTo(userToken.id)

            val emailData = gson.fromJson<BrandCatalogImportSuccessful>(data_!!)
            assertThat(emailData.productTag).isNull()
        }
    }

    @Test
    fun `successfully import product if all image uploads failed`() {
        val imageUrl = "http://d7y.me/haha-404"
        val shopifyImage = ShopifyImage(id = 420, src = imageUrl)
        val shopifyProduct1ToCreate = TestShopifyProducts.buildValidShopifyProduct(productId = 42, tags = "haha").copy(
            images = listOf(shopifyImage),
        )
        shopifyClient.addProduct(shopifyProduct1ToCreate)
        shopifyIntegrationTester.runPullTasks()

        brandFaireInternalClient.returnImageCreationResponseForUrl(
            imageUrl,
            CreateImageResponse(
                success = false,
                failureMessage = "SIMULATED_FAILURE",
                failureType = CreateImageResponse.FailureType.REQUEST_TIMEOUT,
            ),
            repeatedTimes = 4,
        )

        val importToken = createBrandCatalogImport()
        transactor.callPrimaryReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)
            with(dbBrandCatalogImport) {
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
        }
        assertMetric(BrandCatalogImportService.CATALOG_IMPORT_PRODUCT_FIRST_IMAGE_MISSING_METRICS)
        assertMetric(BrandCatalogImportService.CATALOG_IMPORT_PRODUCT_TOTAL_IMAGE_MISSING_METRICS)
        assertMetric(BrandCatalogImportService.CATALOG_IMPORT_PRODUCT_ALL_IMAGES_MISSING_METRICS)

        val errorMessages = TestErrorAppender.takeEntries()
        assertThat(errorMessages.single().message).isEqualTo(
            "Failed to upload Shopify image " +
                "[external id = ${shopifyImage.id}] to Faire",
        )

        val createdProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(createdProduct.images).isEmpty()
    }

    @Test
    fun `successfully import product if partial image uploads failed`() {
        val imageUrl = "http://d7y.me/haha-404"
        val imageUrl2 = "http://d7y.me/haha-405"
        val shopifyImage1 = ShopifyImage(id = 420, src = imageUrl)
        val shopifyImage2 = ShopifyImage(id = 421, src = imageUrl2)
        val shopifyProduct1ToCreate = TestShopifyProducts.buildValidShopifyProduct(productId = 42, tags = "haha").copy(
            images = listOf(
                shopifyImage1,
                shopifyImage2,
            ),
        )
        shopifyClient.addProduct(shopifyProduct1ToCreate)
        shopifyIntegrationTester.runPullTasks()

        brandFaireInternalClient.returnImageCreationResponseForUrl(
            imageUrl,
            CreateImageResponse(
                success = false,
                failureMessage = "SIMULATED_FAILURE",
                failureType = CreateImageResponse.FailureType.REQUEST_TIMEOUT,
            ),
            repeatedTimes = 4,
        )

        val importToken = createBrandCatalogImport()
        transactor.callPrimaryReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)
            with(dbBrandCatalogImport) {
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
        }
        assertMetric(BrandCatalogImportService.CATALOG_IMPORT_PRODUCT_FIRST_IMAGE_MISSING_METRICS)
        assertMetric(BrandCatalogImportService.CATALOG_IMPORT_PRODUCT_TOTAL_IMAGE_MISSING_METRICS)
        assertNotMetric(BrandCatalogImportService.CATALOG_IMPORT_PRODUCT_ALL_IMAGES_MISSING_METRICS)

        val errorMessages = TestErrorAppender.takeEntries()
        assertThat(errorMessages.single().message).isEqualTo(
            "Failed to upload Shopify image " +
                "[external id = ${shopifyImage1.id}] to Faire",
        )

        val createdProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        with(createdProduct.images.single()) {
            assertThat(url).isEqualTo(imageUrl2)
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
        }
    }
}
