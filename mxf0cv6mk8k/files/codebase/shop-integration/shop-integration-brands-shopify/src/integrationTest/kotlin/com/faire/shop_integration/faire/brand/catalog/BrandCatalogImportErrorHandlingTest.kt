package com.faire.shop_integration.faire.brand.catalog
import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.fromJson
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.email.EmailTemplate
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.proto.shopify.ShopifyImage
import com.faire.retailers.internal_service.BrandCatalogImportFailed
import com.faire.retailers.internal_service.BrandCatalogImportFailed.FailurePoint
import com.faire.retailers.internal_service.BrandCatalogImportSuccessful
import com.faire.retailers.internal_service.CreateImageResponse
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_TAGS
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.PRODUCT_VARIANT_IDS
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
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
internal class BrandCatalogImportErrorHandlingTest {

    @MiskTestModule
    val module = TestBrandsShopifyModule()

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
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var eventBus: TestEventBus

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
    fun `retries temporary failures while pushing products to Faire`() {
        repeat(5) { i ->
            shopifyClient.addProduct(
                TestShopifyProducts.buildValidShopifyProduct(productId = i.toLong(), numberOfVariants = 2, tags = "haha"),
            )
        }
        shopifyIntegrationTester.runPullTasks()

        brandFaireInternalClient.productCreationApiFailureException = ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                requestUrl = "/products",
                message = "requested api failure",
                reason = ApiFailureReason.NETWORK_ERROR,
            ),
        )
        val importToken = createBrandCatalogImport()
        brandFaireInternalClient.productCreationApiFailureException = null

        val userToken = transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)

            assertThat(dbBrandCatalogImport.state).isEqualTo(BrandCatalogImportState.FAILED)
            with(dbBrandCatalogImport.failure!!) {
                assertThat(reason).isEqualTo(ApiFailureReason.NETWORK_ERROR)
                assertThat(message).isEqualTo("requested api failure")
                assertThat(json).isNotNull()
            }
            assertThat(dbBrandCatalogImport).hasProductCounts(
                total = 5,
                validated = 5,
                deduplicated = 5,
                duplicated = 0,
                duplicatedVariants = 0,
                imported = 0,
                importedVariants = 0,
                failed = 5,
                failedVariants = 10,
            )

            dbBrandCatalogImport.user_token
        }

        val errorMessage = TestErrorAppender.takeLastMessage()
        assertThat(errorMessage).isEqualTo("Failed to push 5 products to Faire.")

        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()

        val emailData = gson.fromJson<BrandCatalogImportFailed>(email.data_!!)
        assertThat(emailData.failurePoint).isEqualTo(FailurePoint.FAIRE_PUSH)
        assertThat(emailData.importedProductsCount).isEqualTo(0)
        assertThat(emailData.totalProductsCount).isEqualTo(5)

        assertThat(email.template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_FAILURE_NOTIFICATION.name)
        assertThat(email.toUserToken).isEqualTo(userToken.id)
    }

    @Test
    fun `retries non api failures while pushing products to Faire`() {
        repeat(5) { i ->
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = i.toLong(), tags = "haha"))
        }
        shopifyIntegrationTester.runPullTasks()

        brandFaireInternalClient.productCreationNonApiFailureException = Exception("requested non api failure")
        val importToken = createBrandCatalogImport()
        brandFaireInternalClient.productCreationNonApiFailureException = null

        transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)

            assertThat(dbBrandCatalogImport.state).isEqualTo(BrandCatalogImportState.FAILED)
            with(dbBrandCatalogImport.failure!!) {
                assertThat(reason).isEqualTo(ApiFailureReason.INTERNAL_SERVER_ERROR)
                assertThat(message).isEqualTo("java.lang.Exception thrown with message: requested non api failure.")
                assertThat(json).isNotNull()
            }
            assertThat(dbBrandCatalogImport).hasProductCounts(
                total = 5,
                validated = 5,
                deduplicated = 5,
                duplicated = 0,
                duplicatedVariants = 0,
                imported = 0,
                importedVariants = 0,
                failed = 5,
                failedVariants = 5,
            )
        }

        val lastErrorMessage = TestErrorAppender.takeLastMessage()
        assertThat(lastErrorMessage).isEqualTo("Failed to push 5 products to Faire.")
        val errorMessages = TestErrorAppender.takeEntries()
        assertThat(errorMessages).hasSize(5)
        assertThat(errorMessages)
            .extracting<String> { it.message }
            .allSatisfy { assertThat(it).startsWith("Failed to push product to Faire [DbPosProduct.id =") }

        val userToken = transactor.callReplicaReadOnly { session ->
            BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken).user_token
        }
        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()

        val emailData = gson.fromJson<BrandCatalogImportFailed>(email.data_!!)
        assertThat(emailData.failurePoint).isEqualTo(FailurePoint.FAIRE_PUSH)
        assertThat(emailData.importedProductsCount).isEqualTo(0)
        assertThat(emailData.totalProductsCount).isEqualTo(5)

        assertThat(email.template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_FAILURE_NOTIFICATION.name)
        assertThat(email.toUserToken).isEqualTo(userToken.id)
    }

    @Test
    fun `mark import as failed after all SQS retries from failures while downloading products from shopify`() {
        productsGraphQLClient.failOnGetProductsPage = 1
        val importToken = createBrandCatalogImport()
        productsGraphQLClient.failOnGetProductsPage = null // reset

        val userToken = transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)

            assertThat(dbBrandCatalogImport.state).isEqualTo(BrandCatalogImportState.FAILED)
            with(dbBrandCatalogImport.failure!!) {
                assertThat(reason).isEqualTo(ApiFailureReason.INTERNAL_SERVER_ERROR)
                assertThat(message).isEqualTo("All retries failed, message sent to DLQ")
            }
            // Failed before it could start pushing to Faire and so counts should stay 0
            assertThat(dbBrandCatalogImport).hasZeroProductCounts()

            dbBrandCatalogImport.user_token
        }

        val errorMessages = TestErrorAppender.takeEntries()
        assertThat(errorMessages).hasSize(2)
        assertThat(errorMessages.map { it.message }).allMatch { it.contains("SERVICE_UNAVAILABLE_ERROR") }

        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()
        assertThat(email.template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_FAILURE_NOTIFICATION.name)

        val emailData = gson.fromJson<BrandCatalogImportFailed>(email.data_!!)
        assertThat(emailData.failurePoint).isEqualTo(FailurePoint.SHOPIFY_PULL)
        assertThat(emailData.importedProductsCount).isEqualTo(0)
        assertThat(emailData.totalProductsCount).isEqualTo(0)

        assertThat(email.toUserToken).isEqualTo(userToken.id)
    }

    @Test
    fun `save the right failed counts while pushing products to Faire`() {
        val shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2))
        shopifyIntegrationTester.runPullTasks()

        brandFaireInternalClient.productCreationApiFailureException = ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                requestUrl = "/products",
                message = "requested api failure",
                reason = ApiFailureReason.NETWORK_ERROR,
            ),
        )

        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = PRODUCT_VARIANT_IDS,
                productCreationLifecycleState = DRAFT,
                productVariantIds = listOf(shopifyProduct.variants.first().id.toString()),
            ),
        )
        brandFaireInternalClient.productCreationApiFailureException = null

        transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)

            assertThat(dbBrandCatalogImport.state).isEqualTo(BrandCatalogImportState.FAILED)
            with(dbBrandCatalogImport.failure!!) {
                assertThat(reason).isEqualTo(ApiFailureReason.NETWORK_ERROR)
                assertThat(message).isEqualTo("requested api failure")
                assertThat(json).isNotNull()
            }
            assertThat(dbBrandCatalogImport).hasProductCounts(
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

        val errorMessage = TestErrorAppender.takeLastMessage()
        assertThat(errorMessage).isEqualTo("Failed to push 1 products to Faire.")
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `import succeeds with warning when forced replication does not produce local product`() {
        // Pause ProductEvent and ProductOptionEvent consumption so the fake's event-based replication does not
        // populate DbFaireBrandProduct locally before the catalog import's forced replication step runs.
        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)

        // Force the catalogs fetch to throw so replication does not populate DbFaireBrandProduct locally.
        catalogsRPCServiceClient.throwException(CatalogsRPCServiceClient::InternalFetchEntityEventPayload) {
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    message = "simulated catalogs fetch failure",
                    reason = ApiFailureReason.NETWORK_ERROR,
                ),
            )
        }

        val shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2))

        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        val expectedPosProductId = transactor.callReplicaReadOnly { session ->
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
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
                    failedVariants = 2,
                )
            }
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, shopifyProduct.id.toString()).id
        }

        val warningEntry = TestWarningAppender.takeLastEntryContaining {
            it.message.contains("failed to persist their matches in shop-integration")
        }
        assertThat(warningEntry).isNotNull()
        assertThat(warningEntry!!.message).isEqualTo(
            "Pushed 1 products to Faire but failed to persist their matches in shop-integration.",
        )
        assertThat(warningEntry.metadata).containsEntry("posProductIds", listOf(expectedPosProductId))
    }

    @Test
    fun `records product as failed when all its POS product options are removed before the match is persisted`() {
        val shopifyProduct = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 1, numberOfVariants = 2))
        shopifyIntegrationTester.runPullTasks()

        // Remove every POS product option after the product has been converted and pushed to Faire, but before its
        // match rows are written.
        brandFaireInternalClient.productCreationFailureByRequest = {
            transactor.callPrimary { session ->
                val dbPosProduct = PosProductQueries.singleByExternalId(
                    session = session,
                    posLinkId = brandsPosTester.posLinkId!!,
                    externalId = shopifyProduct.id.toString(),
                )
                dbPosProduct.options.toList().forEach { session.delete(it) }
            }
            null
        }

        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )
        brandFaireInternalClient.productCreationFailureByRequest = { null }

        transactor.callReplicaReadOnly { session ->
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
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
                    failedVariants = 2,
                )
            }

            // The only rows left are the unmatched Faire-side placeholders; the import persisted no match.
            assertThat(BrandProductOptionMatchQueries.findByBrandLinkId(session, brandLinkId)).allSatisfy {
                assertThat(it.posProductOptionId).isNull()
                assertThat(it.brandCatalogImport).isNull()
            }
        }
    }

    @Test
    fun `catalog import does not stop on a single product failure`() {
        val shopifyProduct1 = shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = 0, numberOfVariants = 2))
        repeat(4) { index ->
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct((index + 1).toLong(), numberOfVariants = 3))
        }

        brandFaireInternalClient.productCreationFailureByRequest = { request ->
            when (request.product!!.name) {
                shopifyProduct1.title -> ApiFailureException(
                    ApiFailure(
                        requestMethod = "POST",
                        requestUrl = "/products",
                        message = "requested api failure",
                        reason = ApiFailureReason.NETWORK_ERROR,
                    ),
                )
                else -> null
            }
        }
        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )

        val failedPosProductId = transactor.callReplicaReadOnly { session ->
            with(BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)) {
                assertThat(state).isEqualTo(BrandCatalogImportState.FAILED)
                assertThat(failure!!.reason).isEqualTo(ApiFailureReason.NETWORK_ERROR)
                assertThat(failure!!.message).isEqualTo("requested api failure")
                assertThat(total_products_count).isEqualTo(5)
                assertThat(imported_products_count).isEqualTo(4)
                assertThat(imported_product_variants_count).isEqualTo(12)
                assertThat(failedProductsCount).isEqualTo(1)
                assertThat(failedProductVariantsCount).isEqualTo(2)
            }

            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, shopifyProduct1.id.toString()).id
        }

        val errorLog = TestErrorAppender.takeLastEntry()
        assertThat(errorLog!!.message).isEqualTo("Failed to push 1 products to Faire.")
        assertThat(errorLog.metadata).containsEntry("posProductIds", listOf(failedPosProductId))
    }

    @Test
    fun `accumulates counts across chunks and early chunk failures do not block later chunks`() {
        val batchSize = BrandCatalogImportService.PRODUCT_PROCESSING_BATCH_SIZE
        val productCount = batchSize * 2 + 5
        val shopifyProducts = (0 until productCount).map { index ->
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = index.toLong(), numberOfVariants = 2))
        }
        shopifyIntegrationTester.runPullTasks()

        val firstChunkFailingProduct = shopifyProducts.first()
        val secondChunkFailingProduct = shopifyProducts[batchSize + 5]
        val lastChunkProduct = shopifyProducts.last()

        var importedProductsCountDuringLastChunk: Long? = null
        var failedProductsCountDuringLastChunk: Int? = null
        brandFaireInternalClient.productCreationFailureByRequest = { request ->
            when (request.product!!.name) {
                firstChunkFailingProduct.title, secondChunkFailingProduct.title -> ApiFailureException(
                    ApiFailure(
                        requestMethod = "POST",
                        requestUrl = "/products",
                        message = "requested api failure",
                        reason = ApiFailureReason.NETWORK_ERROR,
                    ),
                )
                lastChunkProduct.title -> {
                    transactor.callReplicaReadOnly { session ->
                        val dbBrandCatalogImport = BrandCatalogImportQueries.findNonExpiredByBrandTokenSortedByMostRecent(
                            session = session,
                            brandToken = brandsPosTester.brandToken,
                            maxResults = 1,
                        ).single()
                        importedProductsCountDuringLastChunk = dbBrandCatalogImport.imported_products_count
                        failedProductsCountDuringLastChunk = dbBrandCatalogImport.failedProductsCount
                    }
                    null
                }
                else -> null
            }
        }
        val importToken = createBrandCatalogImport(
            brandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
                productSelectionType = ALL_PRODUCTS,
                productCreationLifecycleState = DRAFT,
            ),
        )
        brandFaireInternalClient.productCreationFailureByRequest = { null }

        // By the time the last chunk is being created, the first two chunks (one failure each) are already persisted.
        assertThat(importedProductsCountDuringLastChunk).isEqualTo(2L * (batchSize - 1))
        assertThat(failedProductsCountDuringLastChunk).isEqualTo(2)

        transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)

            assertThat(dbBrandCatalogImport.state).isEqualTo(BrandCatalogImportState.FAILED)
            with(dbBrandCatalogImport.failure!!) {
                assertThat(reason).isEqualTo(ApiFailureReason.NETWORK_ERROR)
                assertThat(message).isEqualTo("requested api failure")
            }
            assertThat(dbBrandCatalogImport).hasProductCounts(
                total = productCount.toLong(),
                validated = productCount,
                deduplicated = productCount,
                duplicated = 0,
                duplicatedVariants = 0,
                imported = productCount - 2L,
                importedVariants = (productCount - 2) * 2,
                failed = 2,
                failedVariants = 4,
            )
        }

        val errorLog = TestErrorAppender.takeLastEntry()
        assertThat(errorLog!!.message).isEqualTo("Failed to push 2 products to Faire.")
    }

    @Test
    fun `ignores image-not-found and image-type-not-supported errors`() {
        val imageUrl = "http://d7y.me/haha-404"
        val shopifyProductToCreate = TestShopifyProducts.buildValidShopifyProduct(productId = 42, tags = "haha").copy(
            images = listOf(ShopifyImage(id = 420, src = imageUrl)),
        )
        shopifyClient.addProduct(shopifyProductToCreate)
        shopifyIntegrationTester.runPullTasks()

        brandFaireInternalClient.returnImageCreationResponseForUrl(
            imageUrl,
            CreateImageResponse(
                success = false,
                failureMessage = "requested api failure",
                failureType = CreateImageResponse.FailureType.IMAGE_NOT_FOUND,
            ),
            repeatedTimes = 1,
        )

        val importToken = createBrandCatalogImport()

        val userToken = transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)
            with(dbBrandCatalogImport) {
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

            dbBrandCatalogImport.user_token
        }

        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()

        with(email) {
            assertThat(template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_SUCCESS_NOTIFICATION_V2.name)
            assertThat(toUserToken).isEqualTo(userToken.id)
        }
        assertThat(gson.fromJson<BrandCatalogImportSuccessful>(email.data_!!).importedProductsCount).isEqualTo(1)
    }

    @Test
    fun `ignores image-forbidden errors`() {
        val imageUrl = "http://d7y.me/haha-403"
        val shopifyProductToCreate = TestShopifyProducts.buildValidShopifyProduct(productId = 42, tags = "haha").copy(
            images = listOf(ShopifyImage(id = 420, src = imageUrl)),
        )
        shopifyClient.addProduct(shopifyProductToCreate)
        shopifyIntegrationTester.runPullTasks()

        brandFaireInternalClient.returnImageCreationResponseForUrl(
            imageUrl,
            CreateImageResponse(
                success = false,
                failureMessage = "requested api failure",
                failureType = CreateImageResponse.FailureType.IMAGE_FORBIDDEN,
            ),
            repeatedTimes = 1,
        )

        val importToken = createBrandCatalogImport()

        val userToken = transactor.callReplicaReadOnly { session ->
            val dbBrandCatalogImport = BrandCatalogImportQueries.findByToken(session, brandLinkId, importToken)
            with(dbBrandCatalogImport) {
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

            dbBrandCatalogImport.user_token
        }

        val email = internalOutgoingEmailServiceApi.outgoingEmails.single()

        with(email) {
            assertThat(template).isEqualTo(EmailTemplate.BRAND_CATALOG_IMPORT_SUCCESS_NOTIFICATION_V2.name)
            assertThat(toUserToken).isEqualTo(userToken.id)
        }
        assertThat(gson.fromJson<BrandCatalogImportSuccessful>(email.data_!!).importedProductsCount).isEqualTo(1)
    }
}
