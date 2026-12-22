package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.api.isInstanceOf
import com.faire.changetracking.MutableChangeSet
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.misk.persistence.TestMigratorService
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.toId
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.shopify.ShopifyProduct
import com.faire.retailers.internal_service.InternalProduct
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandLinkSummary
import com.faire.shop_integration.BrandProductOptionMatchDetails
import com.faire.shop_integration.CoreShopIntegrationSetting.ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireBrandQueries
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.import_rules.DbPosBrandImportRule
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleConditionType
import com.faire.shop_integration.faire.brand.catalog.import_rules.ImportRuleField
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionPendingLink
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationAttemptsKinesisRecorder
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationAttemptsKinesisRecorder.Companion.SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationAttemptsKinesisRecorder.ShopifyProductAutoCreationAttemptEvent
import com.faire.shop_integration.kinesis.ShopifyProductAutoCreationStatus
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.preorder_sync.PreorderProductSyncMode
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSignalSource
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSyncClassifiedProductOptionQueries
import com.faire.shop_integration.shopify_sales_channel.ShopifyDbPosProductValidator.Companion.MAX_SUPPORTED_PRODUCT_VARIANTS
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2.Status.NOT_READY
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.brands_shopify.PreorderSyncSettingSeeder
import com.faire.test.shop_integration.clients.faire.FakeBrandFaireInternalClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.FakeShopifyWebhookService
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.faire.vendor.amazon.FakeKinesisFirehoseClient
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

private const val PENDING_CONFIDENCE_SCORE = 0.65
private const val PREORDER_KEYWORD = "preorder"
private const val ORIGINAL_SHOPIFY_PRODUCT_TITLE = "Somis Shirt"
private const val REPLACEMENT_SHOPIFY_PRODUCT_TITLE = "Somis Shirt - 1st Gen"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class CreateFaireBrandProductJobHandlerComponentTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var brandFaireInternalClient: FakeBrandFaireInternalClient

    @Inject
    private lateinit var createFaireBrandProductJobHandler: CreateFaireBrandProductJobHandler

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var shopifyWebhookService: FakeShopifyWebhookService

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var brandLinkFactory: DbBrandLink.Factory

    @Inject
    private lateinit var releaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper

    @Inject
    private lateinit var migratorService: TestMigratorService

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var kinesisFirehoseClient: FakeKinesisFirehoseClient

    @Inject
    private lateinit var shopifyProductCreationEventKinesisRecorder: ShopifyProductAutoCreationAttemptsKinesisRecorder

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var importRuleFactory: DbPosBrandImportRule.Factory

    @Inject
    private lateinit var pendingLinkFactory: DbBrandEntityResolutionPendingLink.Factory

    @Inject
    private lateinit var preorderSyncSettingSeeder: PreorderSyncSettingSeeder

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setUp() {
        migratorService.startService()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        kinesisFirehoseClient.reset()
        shopifyProductCreationEventKinesisRecorder.flush()
    }

    @Test
    fun `when job has a non-null ChangeSet, it validates the ChangeSet`() {
        assertJobIsSkippedBecauseProductWasNotActivatedOrUndeleted(
            CreateFaireBrandProductJob(
                brandsPosTester.brandLinkToken!!,
                1.toId(),
                changeSet = MutableChangeSet(),
            ),
        )

        val productDeletedChangeSet = MutableChangeSet()
        productDeletedChangeSet += PropertyChange.Scalar<Boolean>(
            DbPosProduct::deleted,
            oldValue = false,
            newValue = true,
        )
        assertJobIsSkippedBecauseProductWasNotActivatedOrUndeleted(
            CreateFaireBrandProductJob(
                brandsPosTester.brandLinkToken!!,
                1.toId(),
                changeSet = productDeletedChangeSet,
            ),
        )
    }

    @Test
    fun `when job has a null ChangeSet, it doesn't validate the ChangeSet`() {
        val job = CreateFaireBrandProductJob(
            brandsPosTester.brandLinkToken!!,
            1.toId(),
            changeSet = null,
        )
        val jobRun = createFaireBrandProductJobHandler.handle(job)
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isNotEqualTo("Product was not activated or undeleted")
    }

    @Test
    fun `does not create a Faire product option for a deleted POS product option`() {
        val validProduct = TestShopifyProducts.buildValidShopifyProduct(
            productId = 1,
            numberOfVariants = 2,
        ).copy(
            status = ShopifyProduct.Status.active,
            title = "Test Title",
        )
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(validProduct).product!!
        }

        brandsPosTester.updateBrandSettings { brandLinkSettings ->
            brandLinkSettings.copy(
                importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED,
            )
        }

        val shopifyProductId = transactor.callPrimary { session ->
            val dbPosProduct = session.withoutIndexChecking {
                session.createYawnCriteria(DbPosProductTable) { posProducts ->
                    addEq(posProducts.name, "Test Title")
                }.uniqueResult()!!
            }

            val secondDbPosProductOption = dbPosProduct.options[1]
            secondDbPosProductOption.delete()
            session.update(secondDbPosProductOption)

            dbPosProduct.id
        }

        val jobRun = createFaireBrandProductJobHandler.handle(
            CreateFaireBrandProductJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = shopifyProductId,
                changeSet = null,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.DONE)

        with(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)) {
            assertThat(this).hasSize(1)
            val faireProduct = this.single()
            assertThat(faireProduct.options).hasSize(1)
        }
    }

    @Test
    fun `delays product creation when product has NOT_READY images`() {
        val productTitle = "Product With Not Ready Images"
        createProductWithTitle(productId = 1L, title = productTitle)
        val shopifyProductId = addImageToProduct(
            productTitle = productTitle,
            externalId = "image-not-ready-1",
            status = NOT_READY,
        )

        val jobRun = runCreateProductJob(posProductId = shopifyProductId)

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        assertThat(jobRun.message).contains("Product has images that are not ready yet")
        assertNoProductCreatedOnFaire()
    }

    @Test
    fun `delays product creation when product option has NOT_READY images`() {
        val productTitle = "Product With Option Not Ready Images"
        createProductWithTitle(productId = 2L, title = productTitle, numberOfVariants = 2)
        val shopifyProductId = addImageToProductOption(
            productTitle = productTitle,
            externalId = "option-image-not-ready-1",
            status = NOT_READY,
        )

        val jobRun = runCreateProductJob(posProductId = shopifyProductId)

        assertThat(jobRun.state).isEqualTo(RunState.NOT_READY)
        assertThat(jobRun.message).contains("Product has images that are not ready yet")
        assertNoProductCreatedOnFaire()
    }

    @Test
    fun `successfully creates product after images become READY`() {
        val productTitle = "Product With Images Becoming Ready"
        val imageExternalId = "image-becoming-ready-1"
        createProductWithTitle(productId = 3L, title = productTitle)
        val shopifyProductId = addImageToProduct(
            productTitle = productTitle,
            externalId = imageExternalId,
            status = NOT_READY,
        )

        // First attempt - should delay due to NOT_READY images
        val firstJobRun = runCreateProductJob(posProductId = shopifyProductId)
        assertThat(firstJobRun.state).isEqualTo(RunState.NOT_READY)

        // Update the image to READY status
        transactor.callPrimary { session ->
            val dbPosProduct = session.load(DbPosProduct::class.java, shopifyProductId)
            val imageToUpdate = dbPosProduct.imagesV2.first { it.externalId == imageExternalId }
            imageToUpdate.updateStatus(DbPosImageV2.Status.READY)
            session.update(imageToUpdate)
        }

        // Second attempt - should succeed
        val secondJobRun = runCreateProductJob(posProductId = shopifyProductId)
        assertThat(secondJobRun.state).isEqualTo(RunState.DONE)
        assertProductCreatedOnFaire()
    }

    @Test
    fun `does not delay product creation when product has only READY images`() {
        val productTitle = "Product With Ready Images"
        createProductWithTitle(productId = 4L, title = productTitle)
        val shopifyProductId = addImageToProduct(
            productTitle = productTitle,
            externalId = "image-ready-1",
            status = DbPosImageV2.Status.READY,
        )

        val jobRun = runCreateProductJob(posProductId = shopifyProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertProductCreatedOnFaire()
    }

    @Test
    fun `skips product creation when product has duplicate variation values`() {
        val productTitle = "Product With Duplicate Variation Values"
        val productId = 5L
        val validProduct = TestShopifyProducts.buildValidShopifyProduct(
            productId = productId,
            numberOfVariants = 3,
            specificOptionValues = listOf("Red", "red", "Blue"),
        ).copy(
            status = ShopifyProduct.Status.active,
            title = productTitle,
        )

        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(validProduct).product!!
        }

        brandsPosTester.updateBrandSettings { brandLinkSettings ->
            brandLinkSettings.copy(
                importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED,
            )
        }

        val shopifyProductId = transactor.callPrimary { session ->
            session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.pos_link_id, brandsPosTester.posLinkId!!)
                addEq(posProducts.name, "Product With Duplicate Variation Values")
            }.uniqueResult()!!.id
        }

        val jobRun = runCreateProductJob(posProductId = shopifyProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains("duplicate variation values")
        assertNoProductCreatedOnFaire()
    }

    @Test
    fun `creates product if the only matched option is from an UNLINKED brandLink`() {
        // Setup: Create first brand with auto-matched Faire and Shopify products
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 1,
            numberOfOptionPairsPerProduct = 1,
        )

        val shopifyProduct = testProducts.shopifyProducts.first()

        // Manually set the first brand link to UNLINKED state (without unlinking POS link)
        transactor.callPrimary { session ->
            val firstBrandLink = BrandLinkQueries.findActiveByBrandToken(
                session,
                brandsPosTester.brandToken,
            )!!
            firstBrandLink.moveToUnlinkedState()
            session.update(firstBrandLink)
        }

        // Setup: Create second brand without linking (link it manually to first brand's POS link)
        val secondBrandTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .skipLinking()
            .buildBrandTester()

        // Manually link second brand to first brand's POS link with proper setup
        val (activeBrandLinkToken, activeBrandLinkId) = transactor.callPrimary { session ->
            val firstPosLink = PosLinkQueries.findByToken(session, brandsPosTester.posLinkToken!!)
            val secondFaireBrand = FaireBrandQueries.findByToken(session, secondBrandTester.brandToken)

            val activeBrandLink = brandLinkFactory.create(
                session = session,
                dbPosLink = firstPosLink,
                dbFaireBrand = secondFaireBrand,
                importProductsToFaireAsPublished = true,
            )
            activeBrandLink.moveToLinkedState()
            activeBrandLink.transitionIntegrationOnboardingStage(BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED)
            releaseHelper.recordReleaseStatusForNewBrandLink(session, activeBrandLink)
            session.update(activeBrandLink)
            Pair(activeBrandLink.token, activeBrandLink.id)
        }

        /**
         * Setup completed:
         * brand 1: unlinked
         * brand 2: linked
         *
         * 1 matched Faire option with unlinked brand
         * both sharing same POS link
         */

        val productsBeforeJob = brandFaireInternalClient.getAllProducts(secondBrandTester.brandToken.id)

        val posProductId = transactor.callPrimaryReadOnly { session ->
            PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id.toString(),
            ).id
        }

        // Execute: Trigger product creation job for the second (active) brand
        createFaireBrandProductJobHandler.handle(
            CreateFaireBrandProductJob(
                brandLinkToken = activeBrandLinkToken,
                posProductId = posProductId,
                changeSet = null,
            ),
        )

        val productsAfterJob = brandFaireInternalClient.getAllProducts(secondBrandTester.brandToken.id)
        val newProducts = productsAfterJob.filterNot { it in productsBeforeJob }

        assertThat(newProducts).hasSize(1)
        assertThat(newProducts.first().name).contains("Product")

        transactor.callPrimaryReadOnly { session ->
            val optionToken = newProducts.first().options.first().token!!
            val optionMatch = BrandProductOptionMatchQueries.singleByFaireOptionToken(
                session,
                activeBrandLinkId,
                optionToken.toToken(),
            )
            assertThat(optionMatch.match_status).isEqualTo(BrandProductOptionMatchDetails.MatchStatus.MATCHED)
            assertThat(optionMatch.match_source).isEqualTo(BrandProductOptionMatchDetails.BrandMatchSource.AUTOMATIC_BY_SYNC)
        }
    }

    @Test
    fun `creates a draft product when the brand is configured to import products as draft`() {
        val productTitle = "Draft Import Product"
        createProductWithTitle(productId = 20L, title = productTitle, importAs = ProductCreationLifecycleState.DRAFT)
        val posProductId = findPosProductIdByTitle(productTitle)

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(faireProduct.lifecycleState).isEqualTo(LifecycleState.DRAFT)
        assertThatSuccessProductCreationEventRecorded(
            posProductId = posProductId,
            desiredLifecycleState = LifecycleState.DRAFT,
            faireProduct = faireProduct,
        )
    }

    @Test
    fun `creates a draft product when the brand imports as published but the product is missing required info`() {
        val productTitle = "Missing Image Product"
        createProductWithTitle(productId = 21L, title = productTitle, addImage = false)
        val posProductId = findPosProductIdByTitle(productTitle)

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(faireProduct.lifecycleState).isEqualTo(LifecycleState.DRAFT)
    }

    @Test
    fun `creates a draft product when the brand imports as draft and the product is missing required info`() {
        val productTitle = "Missing Image Draft Product"
        createProductWithTitle(
            productId = 22L,
            title = productTitle,
            importAs = ProductCreationLifecycleState.DRAFT,
            addImage = false,
        )
        val posProductId = findPosProductIdByTitle(productTitle)

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(faireProduct.lifecycleState).isEqualTo(LifecycleState.DRAFT)
        assertThatSuccessProductCreationEventRecorded(
            posProductId = posProductId,
            desiredLifecycleState = LifecycleState.DRAFT,
            faireProduct = faireProduct,
        )
    }

    @Test
    fun `skips product creation when auto creation is not released for the brand`() {
        val productTitle = "Release Disabled Product"
        createProductWithTitle(productId = 23L, title = productTitle)
        val posProductId = findPosProductIdByTitle(productTitle)

        settingsMutator.writeSingleValue(
            ENABLE_SHOPIFY_PRODUCT_AUTO_CREATION_AND_STATUS_SYNC_NEW_INTEGRATIONS_240801,
            false,
        )

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Product auto creation is not released for brand")
        assertNoProductCreatedOnFaire()
        assertNoProductCreationEventRecorded()
    }

    @Test
    fun `skips product creation when the product has too many options`() {
        val maxSupportedVariants = 10
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS, maxSupportedVariants)

        val product = shopifyClient.addProduct(
            TestShopifyProducts.buildValidShopifyProduct(productId = 24L, numberOfVariants = maxSupportedVariants + 1L),
        )
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }
        brandsPosTester.runShopifyProductPullTasks()

        val posProductId = transactor.callReplicaReadOnly { session ->
            PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = product.id!!.toString(),
            ).id
        }
        transactor.callReplicaReadOnly { session ->
            val dbValidationResult = ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)!!
            assertThat(dbValidationResult.productHasMoreThanMaxSupportedOptions).isTrue()
        }

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Product has too many options or variants to be created on Faire")
        assertNoProductCreatedOnFaire()
    }

    @Test
    fun `skips product creation when the product has too many variants`() {
        val shopifyProduct = TestShopifyProducts.buildShopifyProductWithNumOptions(
            productId = 25L,
            numberOfOptions = MAX_SUPPORTED_PRODUCT_VARIANTS + 1,
        )
        shopifyClient.addProduct(shopifyProduct)
        brandsPosTester.updateBrandSettings { it.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED) }
        brandsPosTester.runShopifyProductPullTasks()

        val posProductId = transactor.callReplicaReadOnly { session ->
            PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalId = shopifyProduct.id!!.toString(),
            ).id
        }
        transactor.callReplicaReadOnly { session ->
            val dbValidationResult = ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)!!
            assertThat(dbValidationResult.productHasMoreThanThreeVariants).isTrue()
        }

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Product has too many options or variants to be created on Faire")
        assertNoProductCreatedOnFaire()
    }

    @Test
    fun `falls back to creating a draft product when creating as published fails with a non-transient error`() {
        val productTitle = "Fallback To Draft Product"
        createProductWithTitle(productId = 26L, title = productTitle)
        val posProductId = findPosProductIdByTitle(productTitle)

        brandFaireInternalClient.productCreationApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/products",
                    message = "requested api failure",
                    reason = ApiFailureReason.BAD_REQUEST,
                ),
            ),
        )

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val faireProduct = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single()
        assertThat(faireProduct.lifecycleState).isEqualTo(LifecycleState.DRAFT)

        assertThat(
            TestErrorAppender.takeLastMessageContaining("Could not create product as PUBLISHED, falling back to DRAFT"),
        ).isNotNull()

        assertThatSuccessFallbackToCreateDraftEventRecorded(
            posProductId = posProductId,
            desiredLifecycleState = LifecycleState.PUBLISHED,
            faireProduct = faireProduct,
            failureReason = "requested api failure",
        )
    }

    @Test
    fun `skips the job and records failure events when creating as published fails and the fallback to draft also fails with a bad request`() {
        val productTitle = "Fallback Failure Product"
        createProductWithTitle(productId = 27L, title = productTitle)
        val posProductId = findPosProductIdByTitle(productTitle)

        brandFaireInternalClient.productCreationApiFailureExceptionQueue.addAll(
            listOf(
                ApiFailureException(
                    ApiFailure(
                        requestMethod = "POST",
                        requestUrl = "/products",
                        message = "requested api failure",
                        reason = ApiFailureReason.BAD_REQUEST,
                    ),
                ),
                ApiFailureException(
                    failure = ApiFailure(
                        requestMethod = "POST",
                        requestUrl = "/products",
                        message = "requested api failure as DRAFT",
                        reason = ApiFailureReason.BAD_REQUEST,
                    ),
                ),
            ),
        )

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(
            "Skipping product creation for [id = $posProductId]: Catalogs rejected the product: requested api failure as DRAFT",
        )
        assertNoProductCreatedOnFaire()

        assertThatFailedFallbackToCreateDraftEventRecorded(
            posProductId = posProductId,
            desiredLifecycleState = LifecycleState.PUBLISHED,
            failureReason = "requested api failure",
            fallbackFailureReason = "requested api failure as DRAFT",
        )

        assertThat(
            TestErrorAppender.takeLastMessagesContaining("Could not create product as PUBLISHED, falling back to DRAFT"),
        ).isNotNull()
    }

    @Test
    fun `skips the job when catalogs rejects a draft product with a bad request`() {
        val productTitle = "Rejected Draft Product"
        createProductWithTitle(productId = 28L, title = productTitle, importAs = ProductCreationLifecycleState.DRAFT)
        val posProductId = findPosProductIdByTitle(productTitle)

        brandFaireInternalClient.productCreationApiFailureExceptionQueue.add(
            ApiFailureException(
                ApiFailure(
                    requestMethod = "POST",
                    requestUrl = "/products",
                    message = "Product name cannot contain HTML or markup",
                    reason = ApiFailureReason.BAD_REQUEST,
                    httpCode = 400,
                ),
            ),
        )

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains("Product name cannot contain HTML or markup")
        assertNoProductCreatedOnFaire()
    }

    @Test
    fun `rethrows the api failure when catalogs fails with an error other than bad request`() {
        val productTitle = "Catalogs Server Error Product"
        createProductWithTitle(productId = 29L, title = productTitle)
        val posProductId = findPosProductIdByTitle(productTitle)

        brandFaireInternalClient.productCreationApiFailureExceptionQueue.addAll(
            listOf(
                ApiFailureException(
                    ApiFailure(
                        message = "internal server error",
                        reason = ApiFailureReason.UNEXPECTED_RESPONSE,
                        httpCode = 500,
                    ),
                ),
                ApiFailureException(
                    ApiFailure(
                        message = "internal server error",
                        reason = ApiFailureReason.UNEXPECTED_RESPONSE,
                        httpCode = 500,
                    ),
                ),
            ),
        )

        assertThatThrownBy { runCreateProductJob(posProductId = posProductId) }
            .isInstanceOf<ApiFailureException>()
        assertNoProductCreatedOnFaire()
        assertThat(
            TestErrorAppender.takeLastMessagesContaining("Could not create product as PUBLISHED, falling back to DRAFT"),
        ).hasSize(1)
        assertThat(
            TestErrorAppender.takeLastMessageContaining("Uncaught exception: UNEXPECTED_RESPONSE (500): null"),
        ).isNotNull()
    }

    @Test
    fun `sets the minimum order quantity from the brand's tag import rule and keeps the case pack`() {
        val productTitle = "Bulk Tagged Product"
        createProductWithTitle(productId = 30L, title = productTitle, tags = "Gift, Bulk")
        val posProductId = findPosProductIdByTitle(productTitle)
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            dbBrandLink.updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.UNIT, clock.currentInstant())
            dbBrandLink.defaultCaseSize = 6
            importRuleFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                position = 0,
                conditionType = ImportRuleConditionType.DEFAULT,
                conditionValue = null,
                faireFieldName = ImportRuleField.MIN_ORDER_QUANTITY,
                faireFieldValue = "",
            )
            importRuleFactory.create(
                session = session,
                dbBrandLink = dbBrandLink,
                position = 1,
                conditionType = ImportRuleConditionType.TAG,
                conditionValue = "bulk",
                faireFieldName = ImportRuleField.MIN_ORDER_QUANTITY,
                faireFieldValue = "12",
            )
        }

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        with(brandFaireInternalClient.getProductCreationRequests().single().product!!) {
            assertThat(minOrderQuantity).isEqualTo(12L)
            assertThat(unitMultiplier).isEqualTo(6L)
        }
    }

    @Test
    fun `sets the minimum order quantity from the brand link default when the default MOQ toggle is on`() {
        val productTitle = "Default MOQ Product"
        createProductWithTitle(productId = 31L, title = productTitle)
        val posProductId = findPosProductIdByTitle(productTitle)
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            dbBrandLink.updateShopifySellingMethod(DbBrandLink.ShopifySellingMethod.UNIT, clock.currentInstant())
            dbBrandLink.defaultCaseSize = 6
            dbBrandLink.defaultMinOrderQuantity = 10
        }

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        with(brandFaireInternalClient.getProductCreationRequests().single().product!!) {
            assertThat(minOrderQuantity).isEqualTo(12L)
            assertThat(unitMultiplier).isEqualTo(6L)
        }
    }

    @Test
    fun `does not create Faire options for Shopify variants with a pending entity resolution link`() {
        val productTitle = "Product With A Pending Variant"
        createProductWithTitle(productId = 40L, title = productTitle, numberOfVariants = 2)
        val posProductId = findPosProductIdByTitle(productTitle)
        val optionExternalIds = findOptionExternalIds(posProductId)
        val importedExternalId = optionExternalIds.last()
        createPendingLink(optionExternalIds.first())

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val faireOptions = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single().options
        assertThat(faireOptions).hasSize(1)
        assertThat(faireOptions.single().idempotenceToken).endsWith("_$importedExternalId")
    }

    @Test
    fun `skips product creation when every Shopify variant has a pending entity resolution link`() {
        val productTitle = "Product With Only Pending Variants"
        createProductWithTitle(productId = 41L, title = productTitle, numberOfVariants = 2)
        val posProductId = findPosProductIdByTitle(productTitle)
        findOptionExternalIds(posProductId).forEach { createPendingLink(it) }

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo(
            "Invalid state for product creation: Every Shopify variant of the product has a pending entity resolution link",
        )
        assertNoProductCreatedOnFaire()
    }

    @Test
    fun `creates a Shopify variant with a pending entity resolution link when entity resolution is off`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106, false)
        val productTitle = "Product With A Pending Variant And Entity Resolution Off"
        createProductWithTitle(productId = 42L, title = productTitle)
        val posProductId = findPosProductIdByTitle(productTitle)
        createPendingLink(findOptionExternalIds(posProductId).single())

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).single().options).hasSize(1)
    }

    @Test
    fun `persists the created options classified as preorders when the brand syncs preorders as preorders`() {
        val createdOptionTokens = createPreorderTitledProduct(productId = 50L, mode = PreorderProductSyncMode.SYNC_AS_PREORDER)

        val classifiedOptions = findClassifiedOptions(createdOptionTokens)
        assertThat(classifiedOptions.map { it.first }).containsExactlyInAnyOrderElementsOf(createdOptionTokens)
        assertThat(classifiedOptions).allSatisfy { (_, deleted) ->
            assertThat(deleted).isFalse()
        }
        assertThat(findAppliedOptionTokens(createdOptionTokens)).containsExactlyInAnyOrderElementsOf(createdOptionTokens)
    }

    @Test
    fun `persists no classified options when the brand syncs preorders as available to ship`() {
        val createdOptionTokens = createPreorderTitledProduct(productId = 51L, mode = PreorderProductSyncMode.SYNC_AS_AVAILABLE_TO_SHIP)

        assertThat(findClassifiedOptions(createdOptionTokens)).isEmpty()
    }

    @Test
    fun `creates a new Faire product when the earlier one was deleted after its matches moved to another Shopify product`() {
        val (originalPosProductId, earlierFaireProductToken) = createFaireProductWithMatchesMovedToAnotherShopifyProduct()
        brandFaireInternalClient.softDeleteProductByToken(earlierFaireProductToken)

        val jobRun = runCreateProductJob(posProductId = originalPosProductId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        val newFaireProductToken = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
            .single()
            .token!!
            .toToken<PRODUCT>()
        assertThat(newFaireProductToken).isNotEqualTo(earlierFaireProductToken)
        transactor.callReplicaReadOnly { session ->
            assertThat(
                BrandProductOptionMatchQueries.getMatchedPosProductIdsForFaireProductToken(
                    session = session,
                    brandLinkId = brandsPosTester.getBrandLinkId(),
                    faireProductToken = newFaireProductToken,
                ),
            ).containsExactly(originalPosProductId)
        }
    }

    @Test
    fun `skips product creation when the earlier Faire product is linked to another Shopify product`() {
        val (originalPosProductId, earlierFaireProductToken) = createFaireProductWithMatchesMovedToAnotherShopifyProduct()

        val jobRun = runCreateProductJob(posProductId = originalPosProductId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).contains("Product already exists on Faire and is linked to another Shopify product")
        assertThat(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id).map { it.token })
            .containsExactly(earlierFaireProductToken.id)
    }

    private fun createPreorderTitledProduct(productId: Long, mode: PreorderProductSyncMode): List<Token<PRODUCT_OPTION>> {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_PREORDER_SYNC_PREFERENCES_261117, true)
        val productTitle = "$PREORDER_KEYWORD Linen Shirt $productId"
        createProductWithTitle(productId = productId, title = productTitle)
        val posProductId = findPosProductIdByTitle(productTitle)
        transactor.callPrimary { session ->
            preorderSyncSettingSeeder.seed(
                session = session,
                dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!),
                mode = mode,
                keywordsBySource = mapOf(PreorderSignalSource.TITLE to listOf(PREORDER_KEYWORD)),
            )
        }

        val jobRun = runCreateProductJob(posProductId = posProductId)

        assertThat(jobRun.state).withFailMessage(jobRun.message).isEqualTo(RunState.DONE)
        val createdOptionTokens = brandFaireInternalClient.getAllProductOptionTokens(brandsPosTester.brandToken)
        assertThat(createdOptionTokens).isNotEmpty()
        return createdOptionTokens
    }

    private fun findClassifiedOptions(optionTokens: List<Token<PRODUCT_OPTION>>): List<Pair<Token<PRODUCT_OPTION>, Boolean>> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries.findByFaireProductOptionTokens(session, optionTokens)
                .map { dbClassifiedOption -> dbClassifiedOption.faireProductOptionToken to !dbClassifiedOption.isDetectedPreorder }
        }
    }

    private fun findAppliedOptionTokens(optionTokens: List<Token<PRODUCT_OPTION>>): List<Token<PRODUCT_OPTION>> {
        return transactor.callPrimaryReadOnly { session ->
            PreorderSyncClassifiedProductOptionQueries.findByFaireProductOptionTokens(session, optionTokens)
                .filter { dbClassifiedOption -> dbClassifiedOption.appliedToFaireProductAt != null }
                .map { dbClassifiedOption -> dbClassifiedOption.faireProductOptionToken }
        }
    }

    private fun findOptionExternalIds(posProductId: Id<DbPosProduct>): List<String> = transactor.callPrimary { session ->
        session.load(DbPosProduct::class.java, posProductId).options.map { it.external_id }.sorted()
    }

    private fun createPendingLink(shopifyVariantExternalId: String) {
        transactor.callPrimary { session ->
            pendingLinkFactory.create(
                session = session,
                dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!),
                faireProductOptionToken = Token.generate(),
                requestToken = Token.generate(),
                shopifyVariantId = shopifyVariantExternalId.toLong(),
                confidenceScore = PENDING_CONFIDENCE_SCORE,
            )
        }
    }

    private data class FaireProductWithMovedMatches(
        val originalPosProductId: Id<DbPosProduct>,
        val earlierFaireProductToken: Token<PRODUCT>,
    )

    private fun createFaireProductWithMatchesMovedToAnotherShopifyProduct(): FaireProductWithMovedMatches {
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(
                TestShopifyProducts.buildValidShopifyProduct(productId = 1L, numberOfVariants = 2)
                    .copy(status = ShopifyProduct.Status.active, title = ORIGINAL_SHOPIFY_PRODUCT_TITLE),
            )
            shopifyClient.createProduct(
                TestShopifyProducts.buildValidShopifyProduct(productId = 2L)
                    .copy(status = ShopifyProduct.Status.active, title = REPLACEMENT_SHOPIFY_PRODUCT_TITLE),
            )
        }
        brandsPosTester.updateBrandSettings { brandLinkSettings ->
            brandLinkSettings.copy(importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED)
        }
        val originalPosProductId = findPosProductIdByTitle(ORIGINAL_SHOPIFY_PRODUCT_TITLE)
        val replacementPosProductId = findPosProductIdByTitle(REPLACEMENT_SHOPIFY_PRODUCT_TITLE)
        setOnlyLiveOption(posProductId = originalPosProductId, liveOptionIndex = 0)
        assertThat(runCreateProductJob(posProductId = originalPosProductId).state).isEqualTo(RunState.DONE)
        val earlierFaireProductToken = brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)
            .single()
            .token!!
            .toToken<PRODUCT>()

        transactor.callPrimary { session ->
            val replacementOption = session.load(DbPosProduct::class.java, replacementPosProductId).options.single()
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .filter { it.pos_product_option!!.productId == originalPosProductId }
                .forEach { it.pos_product_option = replacementOption }
        }
        setOnlyLiveOption(posProductId = originalPosProductId, liveOptionIndex = 1)

        return FaireProductWithMovedMatches(
            originalPosProductId = originalPosProductId,
            earlierFaireProductToken = earlierFaireProductToken,
        )
    }

    private fun setOnlyLiveOption(posProductId: Id<DbPosProduct>, liveOptionIndex: Int) {
        transactor.callPrimary { session ->
            session.load(DbPosProduct::class.java, posProductId).options
                .sortedBy { it.external_id }
                .forEachIndexed { index, option ->
                    if (index == liveOptionIndex) option.undelete(clock) else option.delete()
                    session.update(option)
                }
        }
    }

    private fun assertJobIsSkippedBecauseProductWasNotActivatedOrUndeleted(job: CreateFaireBrandProductJob) {
        val jobRun = createFaireBrandProductJobHandler.handle(job)
        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Product was not activated or undeleted")
    }

    private fun createProductWithTitle(
        productId: Long,
        title: String,
        numberOfVariants: Long = 1,
        importAs: ProductCreationLifecycleState = ProductCreationLifecycleState.PUBLISHED,
        addImage: Boolean = true,
        tags: String? = null,
    ) {
        val baseProduct = TestShopifyProducts.buildValidShopifyProduct(
            productId = productId,
            numberOfVariants = numberOfVariants,
            tags = tags,
        )
        val validProduct = baseProduct.copy(
            status = ShopifyProduct.Status.active,
            title = title,
            images = if (addImage) baseProduct.images else listOf(),
        )
        shopifyWebhookService.withWebhooks(runDelayedJobs = true) {
            shopifyClient.createProduct(validProduct).product!!
        }

        brandsPosTester.updateBrandSettings { brandLinkSettings ->
            brandLinkSettings.copy(
                importProductsToFaireAs = importAs,
            )
        }
    }

    private fun findPosProductIdByTitle(title: String): Id<DbPosProduct> = transactor.callPrimary { session ->
        session.withoutIndexChecking {
            session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.name, title)
            }.uniqueResult()!!.id
        }
    }

    private fun addImageToProduct(
        productTitle: String,
        externalId: String,
        status: DbPosImageV2.Status,
    ): Id<DbPosProduct> = transactor.callPrimary { session ->
        val dbPosProduct = session.withoutIndexChecking {
            session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.name, productTitle)
            }.uniqueResult()!!
        }
        val image = DbPosImageV2.Factory.create(
            session = session,
            sourceUrl = "https://example.com/$externalId.jpg",
            externalUrl = "https://example.com/$externalId.jpg",
            externalId = externalId,
            status = status,
        )
        dbPosProduct.imagesV2 = mutableListOf(image)
        session.update(dbPosProduct)
        dbPosProduct.id
    }

    private fun addImageToProductOption(
        productTitle: String,
        externalId: String,
        status: DbPosImageV2.Status,
    ): Id<DbPosProduct> = transactor.callPrimary { session ->
        val dbPosProduct = session.withoutIndexChecking {
            session.createYawnCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.name, productTitle)
            }.uniqueResult()!!
        }
        val firstOption = dbPosProduct.options.first()
        val image = DbPosImageV2.Factory.create(
            session = session,
            sourceUrl = "https://example.com/$externalId.jpg",
            externalUrl = "https://example.com/$externalId.jpg",
            externalId = externalId,
            status = status,
        )
        firstOption.imagesV2 = mutableListOf(image)
        session.update(firstOption)
        dbPosProduct.id
    }

    private fun runCreateProductJob(posProductId: Id<DbPosProduct>): JobRun =
        createFaireBrandProductJobHandler.handle(
            CreateFaireBrandProductJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                posProductId = posProductId,
                changeSet = null,
            ),
        )

    private fun assertNoProductCreatedOnFaire() {
        with(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)) {
            assertThat(this).isEmpty()
        }
    }

    private fun assertProductCreatedOnFaire(expectedCount: Int = 1) {
        with(brandFaireInternalClient.getAllProducts(brandsPosTester.brandToken.id)) {
            assertThat(this).hasSize(expectedCount)
        }
    }

    private fun assertNoProductCreationEventRecorded() {
        shopifyProductCreationEventKinesisRecorder.flush()
        assertThat(kinesisFirehoseClient.count(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM)).isEqualTo(0)
    }

    private fun loadPosProductEventData(posProductId: Id<DbPosProduct>): PosProductEventData =
        transactor.callReplicaReadOnly { session ->
            val dbPosProduct = session.load(DbPosProduct::class.java, posProductId)
            PosProductEventData(
                id = dbPosProduct.id,
                externalId = dbPosProduct.external_id,
                externalUpdatedAt = dbPosProduct.external_updated_at,
            )
        }

    private fun assertThatSuccessProductCreationEventRecorded(
        posProductId: Id<DbPosProduct>,
        desiredLifecycleState: LifecycleState,
        faireProduct: InternalProduct?,
    ) {
        val posProductEventData = loadPosProductEventData(posProductId)

        shopifyProductCreationEventKinesisRecorder.flush()
        assertThat(kinesisFirehoseClient.count(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM)).isEqualTo(1)

        assertThat(
            kinesisFirehoseClient.getRecord(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM) as ShopifyProductAutoCreationAttemptEvent,
        ).isEqualTo(
            ShopifyProductAutoCreationAttemptEvent(
                brandLinkId = brandsPosTester.getBrandLinkId().longValue(),
                posProductId = posProductEventData.id.longValue(),
                posProductExternalId = posProductEventData.externalId,
                status = ShopifyProductAutoCreationStatus.SUCCESS.toString(),
                faireProductToken = faireProduct?.token,
                emittedAt = clock.currentInstant(),
                desiredLifecycleState = desiredLifecycleState.toString(),
                posProductUpdatedAt = posProductEventData.externalUpdatedAt,
            ),
        )
    }

    private fun assertThatSuccessFallbackToCreateDraftEventRecorded(
        posProductId: Id<DbPosProduct>,
        desiredLifecycleState: LifecycleState,
        faireProduct: InternalProduct?,
        failureReason: String?,
    ) {
        val posProductEventData = loadPosProductEventData(posProductId)

        shopifyProductCreationEventKinesisRecorder.flush()
        assertThat(kinesisFirehoseClient.count(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM)).isEqualTo(2)

        assertThat(
            kinesisFirehoseClient.getFirstRecord(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM) as ShopifyProductAutoCreationAttemptEvent,
        ).isEqualTo(
            ShopifyProductAutoCreationAttemptEvent(
                brandLinkId = brandsPosTester.getBrandLinkId().longValue(),
                posProductId = posProductEventData.id.longValue(),
                posProductExternalId = posProductEventData.externalId,
                status = ShopifyProductAutoCreationStatus.FAILURE.toString(),
                faireProductToken = null,
                failureReason = failureReason,
                emittedAt = clock.currentInstant(),
                desiredLifecycleState = desiredLifecycleState.toString(),
                posProductUpdatedAt = posProductEventData.externalUpdatedAt,
            ),
        )

        assertThat(
            kinesisFirehoseClient.getLastRecord(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM) as ShopifyProductAutoCreationAttemptEvent,
        ).isEqualTo(
            ShopifyProductAutoCreationAttemptEvent(
                brandLinkId = brandsPosTester.getBrandLinkId().longValue(),
                posProductId = posProductEventData.id.longValue(),
                posProductExternalId = posProductEventData.externalId,
                status = ShopifyProductAutoCreationStatus.SUCCESS_FALLBACK_AS_DRAFT.toString(),
                faireProductToken = faireProduct?.token,
                emittedAt = clock.currentInstant(),
                desiredLifecycleState = LifecycleState.DRAFT.toString(),
                posProductUpdatedAt = posProductEventData.externalUpdatedAt,
            ),
        )
    }

    private fun assertThatFailedFallbackToCreateDraftEventRecorded(
        posProductId: Id<DbPosProduct>,
        desiredLifecycleState: LifecycleState,
        failureReason: String?,
        fallbackFailureReason: String?,
    ) {
        val posProductEventData = loadPosProductEventData(posProductId)

        shopifyProductCreationEventKinesisRecorder.flush()
        assertThat(kinesisFirehoseClient.count(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM)).isEqualTo(2)

        assertThat(
            kinesisFirehoseClient.getFirstRecord(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM) as ShopifyProductAutoCreationAttemptEvent,
        ).isEqualTo(
            ShopifyProductAutoCreationAttemptEvent(
                brandLinkId = brandsPosTester.getBrandLinkId().longValue(),
                posProductId = posProductEventData.id.longValue(),
                posProductExternalId = posProductEventData.externalId,
                status = ShopifyProductAutoCreationStatus.FAILURE.toString(),
                failureReason = failureReason,
                emittedAt = clock.currentInstant(),
                desiredLifecycleState = desiredLifecycleState.toString(),
                posProductUpdatedAt = posProductEventData.externalUpdatedAt,
            ),
        )

        assertThat(
            kinesisFirehoseClient.getLastRecord(SHOPIFY_PRODUCT_AUTO_CREATION_ATTEMPTS_STREAM) as ShopifyProductAutoCreationAttemptEvent,
        ).isEqualTo(
            ShopifyProductAutoCreationAttemptEvent(
                brandLinkId = brandsPosTester.getBrandLinkId().longValue(),
                posProductId = posProductEventData.id.longValue(),
                posProductExternalId = posProductEventData.externalId,
                status = ShopifyProductAutoCreationStatus.FAILURE_FALLBACK_AS_DRAFT.toString(),
                failureReason = fallbackFailureReason,
                emittedAt = clock.currentInstant(),
                desiredLifecycleState = LifecycleState.DRAFT.toString(),
                posProductUpdatedAt = posProductEventData.externalUpdatedAt,
            ),
        )
    }

    private data class PosProductEventData(
        val id: Id<DbPosProduct>,
        val externalId: String,
        val externalUpdatedAt: Instant,
    )
}
