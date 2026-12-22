package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProductOption
import com.faire.common.HtmlCleaner
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.jobqueue.JobRunResultsTracker
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.Product.State.DELETED
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.shopify.ShopifyProductOption
import com.faire.proto.shopify.ShopifyProductVariant
import com.faire.retailers.internal_service.InternalProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandProductOptionMatchDetails.BrandMatchSource
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJob
import com.faire.shop_integration.faire.brand.sync.product.FaireBrandProductPullerJobHandler
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationAttemptsKinesisRecorder
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationAttemptsKinesisRecorder.Companion.SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationAttemptsKinesisRecorder.ShopifyProductAutoCreationAttemptEvent
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationStatus
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.graphql.client.shopify.generated.createproduct.Product as CreateProductGraphQLProduct

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class ShopifyAutomaticProductCreationTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var faireBrandProductPullerJobHandler: FaireBrandProductPullerJobHandler

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var shopifyProductCreationEventKinesisRecorder: ShopifyProductAutoCreationAttemptsKinesisRecorder

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var createFaireBrandProductJobHandler: CreateFaireBrandProductJobHandler

    @Inject
    private lateinit var jobRunResultsTracker: JobRunResultsTracker

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @BeforeEach
    fun setUp() {
        toggleFeatureForNewIntegrations(enabled = true)
        clock.setNow(clock.currentInstant().toDateTime())

        kinesisFirehoseClient.reset()
        shopifyProductCreationEventKinesisRecorder.flush()
    }

    @Test
    fun `when a valid product is activated on Shopify and should be imported as published, the product is created on Faire as published`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }

        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createProductWithVariants(
                merchantId = brandPosTester.posMerchantId,
                options = mapOf("option1" to listOf("value1")),
            )
        }

        val faireProducts = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.first().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        transactor.callPrimaryReadOnly { session ->
            val optionToken = faireProducts.first().options.first().token!!.toToken<PRODUCT_OPTION>()
            val optionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session,
                brandPosTester.getBrandLinkId(),
                optionToken,
            )
            assertThat(optionMatch.match_status).isEqualTo(MatchStatus.MATCHED)
            assertThat(optionMatch.match_source).isEqualTo(BrandMatchSource.AUTOMATIC_BY_SYNC)
        }

        assertThatFaireProductWasCreatedWithTheCorrectData(
            brandPosTester,
            shopifyProduct,
            expectedLifecycleState = LifecycleState.PUBLISHED,
            expectedMinOrderQuantity = 1L,
            expectedVariationMap = ProductVariationMap(
                entries = listOf(
                    ProductVariationMap.Entry(
                        name = "option1",
                        values = listOf("value1"),
                    ),
                ),
            ),
        )

        assertThatSuccessProductCreationEventRecorded(
            brandsPosTester = brandPosTester,
            shopifyProduct = shopifyProduct,
            faireProduct = faireProducts.single(),
            desiredLifecycleState = LifecycleState.PUBLISHED,
        )
    }

    @Test
    fun `when a matched product is deleted on Faire and then relisted on Shopify, the product is recreated`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }

        // create product
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId)
        }
        val productId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id).toLong()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.first().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        // delete product on Faire
        serviceEventFixture.deleteProduct(
            brandToken = brandPosTester.brandToken,
            productToken = faireProducts.first().token!!.toToken<PRODUCT>(),
        )
        pullFaireProducts(brandPosTester.brandToken)

        // check product option match is DELETED_FROM_FAIRE
        transactor.callPrimaryReadOnly { session ->
            val optionToken = faireProducts.first().options.first().token!!.toToken<PRODUCT_OPTION>()
            val optionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session,
                brandPosTester.getBrandLinkId(),
                optionToken,
            )
            assertThat(optionMatch.match_status).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
        }

        shopifyProductCreationEventKinesisRecorder.flush()
        kinesisFirehoseClient.reset()

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.unlistProduct(productId)
            shopifyClient.listProduct(productId)
        }

        val faireProducts2 = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts2).hasSize(2)
        assertThat(faireProducts2.map { it.lifecycleState }).containsExactlyInAnyOrder(
            LifecycleState.SOFT_DELETED,
            LifecycleState.PUBLISHED,
        )

        assertThatSuccessProductCreationEventRecorded(
            brandsPosTester = brandPosTester,
            shopifyProduct = shopifyProduct,
            faireProduct = faireProducts2.single { it.lifecycleState == LifecycleState.PUBLISHED },
            desiredLifecycleState = LifecycleState.PUBLISHED,
        )
    }

    @Test
    fun `when a matched product is deleted on Faire and then relisted on Shopify before the deletion is replicated, the product creation is delayed and product recreated after replication`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }

        // create product
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId)
        }
        val productId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id).toLong()

        var faireProducts = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.first().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        val posProductId = transactor.callPrimaryReadOnly { session ->
            val optionToken = faireProducts.first().options.first().token!!.toToken<PRODUCT_OPTION>()
            val optionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session,
                brandPosTester.getBrandLinkId(),
                optionToken,
            )
            assertThat(optionMatch.match_status).isEqualTo(MatchStatus.MATCHED)
            optionMatch.pos_product_option!!.product.id
        }

        // Pause event consumption to simulate the deletion not being replicated to the DB yet
        eventBus.setEventConsumptionPaused<ProductEvent>(true)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(true)
        jobRunResultsTracker.trackResultsFor<CreateFaireBrandProductJob>()

        serviceEventFixture.deleteProduct(
            brandToken = brandPosTester.brandToken,
            productToken = faireProducts.first().token!!.toToken<PRODUCT>(),
        )

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.unlistProduct(productId)
            shopifyClient.listProduct(productId)
        }

        // the product deletion hasn't been replicated yet, so it is not recreated
        faireProducts = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts).hasSize(1)

        // The product deletion hasn't been replicated to the DB yet, so the product is not recreated.
        assertThat(jobRunResultsTracker.getJobRunResults<CreateFaireBrandProductJob>()).anyMatch { result ->
            result.state == RunState.NOT_READY &&
                result.message == "Not ready for product creation: Product has been deleted on Faire, waiting for deletion to be replicated"
        }

        eventBus.setEventConsumptionPaused<ProductEvent>(false)
        eventBus.setEventConsumptionPaused<ProductOptionEvent>(false)

        transactor.callPrimaryReadOnly { session ->
            val optionToken = faireProducts.first().options.first().token!!.toToken<PRODUCT_OPTION>()
            val optionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session,
                brandPosTester.getBrandLinkId(),
                optionToken,
            )
            assertThat(optionMatch.match_status).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
        }

        // Jobs are not retried/delayed in tests, so we manually trigger the job simulating that the job was retried after
        // the deletion was replicated
        createFaireBrandProductJobHandler.handle(
            CreateFaireBrandProductJob(
                brandPosTester.brandLinkToken!!,
                posProductId,
            ),
        )

        faireProducts = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts).hasSize(2)
        assertThat(faireProducts.map { it.lifecycleState }).containsExactlyInAnyOrder(
            LifecycleState.SOFT_DELETED,
            LifecycleState.PUBLISHED,
        )

        // The FaireProductLifecycleStateChangedJob attempts to republish the product when the product is relisted, but the API
        // correctly rejects the SOFT_DELETED → PUBLISHED transition.
        TestErrorAppender.takeLastMessagesContaining(
            "Cannot make a SOFT_DELETED product PUBLISHED",
        )
    }

    @Test
    fun `when a matched product is deleted on Faire but not relisted on Shopify, the product is not recreated`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }

        // create product
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId)
        }

        val faireProducts = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.first().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        shopifyProductCreationEventKinesisRecorder.flush()
        kinesisFirehoseClient.reset()

        // delete product on Faire
        serviceEventFixture.deleteProduct(
            brandToken = brandPosTester.brandToken,
            productToken = faireProducts.first().token!!.toToken<PRODUCT>(),
        )

        // the product is not recreated when we pull it from Faire
        pullFaireProducts(brandPosTester.brandToken)

        val faireProducts2 = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts2).hasSize(1)
        assertThat(faireProducts2.first().lifecycleState).isEqualTo(LifecycleState.SOFT_DELETED)

        assertThatNoProductCreationEventRecorded()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `when a matched product has all its options replaced on Shopify, the product is not recreated`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }

        // create product
        val graphQLShopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId)
        }

        val faireProducts = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        assertThat(faireProducts.first().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        // replace options
        val shopifyProductId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, graphQLShopifyProduct.id).toLong()

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            val shopifyProduct = shopifyClient.products.getValue(shopifyProductId)

            shopifyClient.updateProduct(
                shopifyProduct.copy(
                    variants = listOf(
                        ShopifyProductVariant(option1 = "Value 1"),
                    ),
                    options = listOf(
                        ShopifyProductOption(
                            name = "Option 1",
                            values = listOf("Value 1"),
                        ),
                    ),
                ),
            )

            shopifyClient.unlistProduct(shopifyProductId)
        }

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.listProduct(shopifyProductId)
        }

        // the product is not recreated when we pull it from Faire
        pullFaireProducts(brandPosTester.brandToken)

        val faireProducts2 = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts2).hasSize(1)

        // creation job is skipped
        val log = TestInfoAppender.takeLastMessagesContaining("Product already exists on Faire with different options")
        assertThat(log).isNotNull()
    }

    @Test
    fun `when a matched product has some of its options deleted on Faire and then is relisted on Shopify, the product is not recreated`() {
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }

        // create product
        val shopifyProduct = shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId)
        }
        val productId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id).toLong()

        val faireProducts = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id)
        assertThat(faireProducts).hasSize(1)
        val product = faireProducts.first()
        assertThat(product.lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        // delete one of the product options on Faire
        val deletedOption = product.options.first()
        serviceEventFixture.updateProductOption(deletedOption.token!!.toToken<PRODUCT_OPTION>()) {
            it.copy(lifecycleState = LifecycleState.SOFT_DELETED, state = DELETED)
        }
        pullFaireProducts(brandPosTester.brandToken)

        // check product option match is DELETED_FROM_FAIRE
        transactor.callPrimaryReadOnly { session ->
            val optionToken = deletedOption.token!!.toToken<PRODUCT_OPTION>()
            val optionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session,
                brandPosTester.getBrandLinkId(),
                optionToken,
            )
            assertThat(optionMatch.match_status).isEqualTo(MatchStatus.DELETED_FROM_FAIRE)
        }

        shopifyProductCreationEventKinesisRecorder.flush()
        kinesisFirehoseClient.reset()

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.unlistProduct(productId)
            shopifyClient.listProduct(productId)
        }

        val faireProducts2 = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id, includeDeleted = true)
        assertThat(faireProducts2).hasSize(1)
        assertThat(faireProducts2.first().lifecycleState).isEqualTo(LifecycleState.PUBLISHED)

        assertThatSuccessProductCreationEventRecorded(
            brandsPosTester = brandPosTester,
            shopifyProduct = shopifyProduct,
            faireProduct = faireProducts2.single(),
            desiredLifecycleState = LifecycleState.PUBLISHED,
        )
    }

    @Test
    fun `when a valid Shopify product is activated but the brand hasn't finished the integration setup yet, the product is not created on Faire`() {
        toggleFeatureForNewIntegrations(enabled = true)
        val brandPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()

        resetIntegrationOnboardingStage(brandPosTester)

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            productsGraphQLClient.createDefaultProduct(brandPosTester.posMerchantId)
        }

        val faireProducts = brandFaireInternalClient.getAllProducts(brandPosTester.brandToken.id)
        assertThat(faireProducts).isEmpty()

        assertThatNoProductCreationEventRecorded()
    }

    private fun assertThatFaireProductWasCreatedWithTheCorrectData(
        brandsPosTester: BrandsPosTester,
        shopifyProduct: CreateProductGraphQLProduct,
        expectedLifecycleState: LifecycleState,
        expectedMinOrderQuantity: Long,
        expectedVariationMap: ProductVariationMap,
    ) {
        val productId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id)
        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(session, brandsPosTester.posLinkId!!, productId).id
        }

        val productCreationRequest = brandFaireInternalClient
            .getProductCreationRequests()
            .single()

        // running basic checks here since this is thoroughly tested in the ShopifyToFaireProductConverterTest
        with(productCreationRequest.product!!) {
            assertThat(name).isEqualTo(shopifyProduct.title)
            assertThat(description).isEqualTo(HtmlCleaner.htmlToText(shopifyProduct.descriptionHtml))
            assertThat(lifecycleState).isEqualTo(expectedLifecycleState)
            assertThat(idempotenceToken).isEqualTo("${posProductId}_0_$productId")
            assertThat(unitMultiplier).isEqualTo(expectedMinOrderQuantity)
            assertThat(minOrderQuantity).isEqualTo(expectedMinOrderQuantity)
            assertThat(variationMap).isEqualTo(expectedVariationMap)
// TODO:     assertThat(imageTokens).hasSize(shopifyProduct.images.size)
            assertThat(options).hasSameSizeAs(shopifyProduct.variants.nodes)
        }
    }

    private fun resetIntegrationOnboardingStage(brandsPosTester: BrandsPosTester) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, brandsPosTester.posLinkToken!!)
            dbBrandLink!!.resetIntegrationOnboardingStage()
            session.save(dbBrandLink)
        }
    }

    private fun pullFaireProducts(brandToken: Token<BRAND>) {
        faireBrandProductPullerJobHandler.handle(FaireBrandProductPullerJob(brandToken, syncAll = true))
    }

    private fun toggleFeatureForNewIntegrations(enabled: Boolean) {
        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            enabled,
        )
    }

    private fun assertThatSuccessProductCreationEventRecorded(
        brandsPosTester: BrandsPosTester,
        shopifyProduct: CreateProductGraphQLProduct,
        desiredLifecycleState: LifecycleState,
        faireProduct: InternalProduct?,
    ) {
        val productId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id)
        val dbPosProduct = transactor.callReplicaReadOnly { session ->
            PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = productId,
            )
        }

        shopifyProductCreationEventKinesisRecorder.flush()
        assertThat(kinesisFirehoseClient.count(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM)).isEqualTo(1)

        val attemptEvent = kinesisFirehoseClient.getRecord(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM)
            as ShopifyProductAutoCreationAttemptEvent
        with(attemptEvent) {
            assertThat(emittedAt).isBeforeOrEqualTo(clock.currentInstant())
            assertThat(this).usingRecursiveComparison().ignoringFields("emittedAt").isEqualTo(
                ShopifyProductAutoCreationAttemptEvent(
                    brandLinkId = brandsPosTester.getBrandLinkId().longValue(),
                    posProductId = dbPosProduct.id.longValue(),
                    posProductExternalId = productId,
                    status = ShopifyProductAutoCreationStatus.SUCCESS.toString(),
                    faireProductToken = faireProduct?.token,
                    emittedAt = clock.currentInstant(),
                    desiredLifecycleState = desiredLifecycleState.toString(),
                    posProductUpdatedAt = dbPosProduct.external_updated_at,
                ),
            )
        }
    }

    private fun assertThatNoProductCreationEventRecorded() {
        shopifyProductCreationEventKinesisRecorder.flush()
        assertThat(kinesisFirehoseClient.count(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM)).isEqualTo(0)
    }
}
