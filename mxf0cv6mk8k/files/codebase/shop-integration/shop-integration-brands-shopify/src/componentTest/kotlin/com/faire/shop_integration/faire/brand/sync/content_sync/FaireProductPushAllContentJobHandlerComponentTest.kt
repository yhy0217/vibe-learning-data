package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.catalogs.products.deleteProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.shop_integration.BrandMatchRequest.BrandMatch.ManualMatchStatus
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.DELETED_FROM_FAIRE
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.IGNORED
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus.MATCHED
import com.faire.shop_integration.RetailerPosUpdateBrandSettingsRequest
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.callPrimaryReadOnlyWithoutIndexChecking
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.clients.shopify.TestShopifyProductFactory
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Module
import com.google.inject.Provider
import com.google.inject.Provides
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

/**
 * Component test for [FaireProductPushAllContentJobHandler], exercising it directly (no HTTP/Action
 * stack) against a real database. With `startService = false`, Misk's service lifecycle never runs,
 * so [databaseResetter] migrates the schema explicitly before any seeding touches these tables.
 */
@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class FaireProductPushAllContentJobHandlerComponentTest {
    @MiskTestModule
    val module: Module = Modules.override(
        TestBrandsShopifyModule(),
    ).with(
        object : KAbstractModule() {
            @Provides
            @Singleton
            @Named("faireProductPushAllContentBatchSize")
            fun faireProductPushAllContentBatchSize(): Int = 2
        },
    )

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var faireProductPushAllContentJobHandler: FaireProductPushAllContentJobHandler

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifyClient: FakeShopifyClient

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var brandLinkId: Id<DbBrandLink>

    @BeforeEach
    fun setup() {
        databaseResetter.resetDatabase()

        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandLinkId = brandsPosTester.getBrandLinkId()
        brandsPosTester.updateBrandSettings(
            RetailerPosUpdateBrandSettingsRequest(
                brandsPosTester.getBrandSettings().copy(pushPrices = true),
            ),
        )

        brandsPosTester.enableAllContentSyncFields()
    }

    @Test
    fun `job aborts runs when content sync is not enabled for brand`() {
        brandsPosTester.disableContentSync()
        val jobRun = faireProductPushAllContentJobHandler.handle(
            FaireProductPushAllContentJob(brandsPosTester.brandLinkToken!!),
        )
        with(jobRun) {
            assertThat(state).isEqualTo(RunState.SKIPPED)
            assertThat(message).isEqualTo("Job was enqueued but content sync is not enabled for the requested scope")
        }
    }

    @Test
    fun `scoped text backfill does not fan out when the scoped field is disabled before run`() {
        val matchedTestProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts

        brandsPosTester.updateBrandSettings { settings ->
            settings.copy(
                contentSyncFieldSettings = settings.contentSyncFieldSettings!!.copy(pushSku = false),
            )
        }

        jobPublisher.clearContentSyncJobs()

        faireProductPushAllContentJobHandler.handle(
            FaireProductPushAllContentJob(
                brandLinkToken = brandsPosTester.brandLinkToken!!,
                fields = setOf(ContentSyncField.SKU),
            ),
        )

        val posProductIds = fetchPosProductIdsForProductTokens(
            productTokens = matchedTestProducts.map { it.token!!.toToken<PRODUCT>() },
        )
        assertThat(posProductIds).hasSize(2)

        assertThat(jobPublisher.takePublishedJobs<FaireProductScopedContentChangedJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<FaireProductScopedImagesChangedJob>()).isEmpty()
    }

    @Test
    fun `job publishes only content sync jobs when image sync field is disabled`() {
        brandsPosTester.enableContentSyncFields(
            pushNames = true,
            pushDescriptions = true,
            pushImages = false,
            pushSku = true,
            pushUpc = true,
            pushHarmonizedSystemCode = true,
            pushWeight = true,
            pushCountryOfOrigin = true,
        )

        val matchedTestProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts

        jobPublisher.clearContentSyncJobs()

        faireProductPushAllContentJobHandler.handle(FaireProductPushAllContentJob(brandsPosTester.brandLinkToken!!))

        val posProductIds = fetchPosProductIdsForProductTokens(
            productTokens = matchedTestProducts.map { it.token!!.toToken<PRODUCT>() },
        )
        assertThat(posProductIds).hasSize(2)

        assertImageSyncJobsPublished(posProductIds = setOf(), expectedJobCount = 0)
        assertContentSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = 2)
    }

    @Test
    fun `job publishes only image sync jobs when content sync fields are disabled except images`() {
        brandsPosTester.enableContentSyncFields(pushImages = true)

        val matchedTestProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts

        jobPublisher.clearContentSyncJobs()

        faireProductPushAllContentJobHandler.handle(FaireProductPushAllContentJob(brandsPosTester.brandLinkToken!!))

        val posProductIds = fetchPosProductIdsForProductTokens(
            productTokens = matchedTestProducts.map { it.token!!.toToken<PRODUCT>() },
        )
        assertThat(posProductIds).hasSize(2)

        assertContentSyncJobsPublished(posProductIds = setOf(), expectedJobCount = 0)
        assertImageSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = 2)
    }

    @Test
    fun `job publishes both content and image sync jobs for all matches by product`() {
        // Create 2 products with matches on Faire
        val matchedTestProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts

        // Create product with no match on Faire
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 2)

        jobPublisher.clearContentSyncJobs()

        faireProductPushAllContentJobHandler.handle(FaireProductPushAllContentJob(brandsPosTester.brandLinkToken!!))

        val posProductIds = fetchPosProductIdsForProductTokens(
            productTokens = matchedTestProducts.map { it.token!!.toToken<PRODUCT>() },
        )
        assertThat(posProductIds).hasSize(2)

        assertContentSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = 2)
        assertImageSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = 2)
    }

    @Test
    fun `job published by enabling content sync publishes both content and image sync jobs for all matches by product`() {
        brandsPosTester.disableContentSync()
        // Create 2 products with matches on Faire
        val matchedTestProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts

        // Create product with no match on Faire
        brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 2)

        jobPublisher.clearContentSyncJobs()

        brandsPosTester.enableAllContentSyncFields()

        val posProductIds = fetchPosProductIdsForProductTokens(
            productTokens = matchedTestProducts.map { it.token!!.toToken<PRODUCT>() },
        )
        assertThat(posProductIds).hasSize(2)

        assertContentSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = 2)
        assertImageSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = 2)
    }

    @Test
    fun `job only publishes both content and image sync jobs for matches in state MATCHED`() {
        val testProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 3,
            numberOfOptionPairsPerProduct = 1,
        )

        // Mark product as DELETED_FROM_FAIRE
        val faireProductToDelete = testProducts.faireProducts[0]
        serviceEventFixture.deleteProduct(
            brandToken = brandsPosTester.brandToken,
            productToken = faireProductToDelete.token!!.toToken(),
        )
        clock.advance(1, TimeUnit.DAYS)
        brandsPosTester.runFaireBrandPullTasks()
        assertThat(getSingleDbBrandProductOptionMatchIdByMatchStatus(DELETED_FROM_FAIRE)).isNotNull()

        // Mark product as IGNORED
        val faireProductToIgnore = testProducts.faireProducts[1]
        brandsPosTester.matchSingle(
            productOptionToken = faireProductToIgnore.options.single().token!!.toToken(),
            externalOptionId = null,
            matchStatus = ManualMatchStatus.IGNORED,

            releaseConflictingMatches = true,
        )
        assertThat(getSingleDbBrandProductOptionMatchIdByMatchStatus(IGNORED)).isNotNull()

        val matchedOptionMatchId = getSingleDbBrandProductOptionMatchIdByMatchStatus(MATCHED)

        // clear any previous jobs
        jobPublisher.clearContentSyncJobs()

        faireProductPushAllContentJobHandler.handle(FaireProductPushAllContentJob(brandsPosTester.brandLinkToken!!))

        val posProductId = transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries.findById(
                session = session,
                id = matchedOptionMatchId,
            ).pos_product_option?.product?.id
        }
        assertThat(posProductId).isNotNull()

        assertContentSyncJobsPublished(posProductIds = setOf(posProductId!!), expectedJobCount = 1)
        assertImageSyncJobsPublished(posProductIds = setOf(posProductId), expectedJobCount = 1)
    }

    @Test
    fun `job handles pagination correctly when processing both content and image sync jobs`() {
        // Page size is 2 in tests
        val totalProducts = 5
        val matchedTestProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = totalProducts,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts

        // Clear any previous jobs
        jobPublisher.clearContentSyncJobs()

        faireProductPushAllContentJobHandler.handle(FaireProductPushAllContentJob(brandsPosTester.brandLinkToken!!))

        // Fetch all posProductIds for matched products
        val posProductIds = fetchPosProductIdsForProductTokens(
            productTokens = matchedTestProducts.map { it.token!!.toToken<PRODUCT>() },
        )
        assertThat(posProductIds).hasSize(totalProducts)

        assertContentSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = totalProducts)
        assertImageSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = totalProducts)
    }

    @Test
    fun `only one job is published per product for a product with multiple options for both content and image sync`() {
        val matchedProductsWithOptions = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 3,
        ).faireProducts

        jobPublisher.clearContentSyncJobs()

        faireProductPushAllContentJobHandler.handle(FaireProductPushAllContentJob(brandsPosTester.brandLinkToken!!))

        val posProductIds = fetchPosProductIdsForProductTokens(
            productTokens = matchedProductsWithOptions.map { it.token!!.toToken<PRODUCT>() },
        )

        assertThat(posProductIds).hasSize(2)

        assertContentSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = 2)
        assertImageSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = 2)
    }

    @Test
    fun `job with pushImagesOnly=true publishes only image sync jobs`() {
        // Create 2 products with matches on Faire
        val matchedTestProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = 2,
            numberOfOptionPairsPerProduct = 1,
        ).faireProducts

        jobPublisher.clearContentSyncJobs()

        faireProductPushAllContentJobHandler.handle(
            FaireProductPushAllContentJob(brandsPosTester.brandLinkToken!!, pushImagesOnly = true),
        )

        val posProductIds = fetchPosProductIdsForProductTokens(
            productTokens = matchedTestProducts.map { it.token!!.toToken<PRODUCT>() },
        )
        assertThat(posProductIds).hasSize(2)

        // When pushImagesOnly=true, should only publish image jobs, not content jobs
        assertImageSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = 2)
        assertContentSyncJobsPublished(posProductIds = setOf(), expectedJobCount = 0)
    }

    @Test
    fun `pagination orders by posProduct id and includes all products with multiple option matches`() {
        val numProducts = 5
        val shopifyProducts = (1..numProducts).map { index ->
            shopifyClient.addProduct(
                TestShopifyProductFactory.buildShopifyProduct(
                    productIndex = index,
                    numberOfVariants = 1,
                ),
            )
        }

        // Pull the Shopify products into our system (won't auto-match since we disabled it)
        brandsPosTester.runShopifyProductPullTasks()

        // Create 5 Faire products
        val faireProducts = (1..numProducts).map {
            brandShopifyIntegrationTestHelper.seedUnmatchedFaireProduct(brandToken = brandsPosTester.brandToken, numberOfOptions = 1)
        }

        // Pull Faire products into our system
        brandsPosTester.runFaireBrandPullTasks()

        // Manually delete existing matches, and rematch so that the match IDs are in reverse order from the pos product IDs
        transactor.callPrimary { session ->
            val matches = session.createYawnCriteria(DbBrandProductOptionMatchTable).list()
            for (match in matches) {
                session.delete(match)
            }
        }
        for (i in 0..(numProducts - 1)) {
            val faireProduct = faireProducts[i]
            val shopifyProduct = shopifyProducts[(numProducts - 1) - i]
            brandsPosTester.matchSingle(
                productOptionToken = faireProduct.options.single().token!!.toToken(),
                externalOptionId = shopifyProduct.variants.single().id.toString(),
                matchStatus = ManualMatchStatus.MATCHED,

                releaseConflictingMatches = true,
            )
        }

        jobPublisher.clearContentSyncJobs()

        faireProductPushAllContentJobHandler.handle(FaireProductPushAllContentJob(brandsPosTester.brandLinkToken!!))

        val posProductIds = fetchPosProductIdsForProductTokens(
            productTokens = faireProducts.map { it.token!!.toToken() },
        )
        assertThat(posProductIds).hasSize(numProducts)

        // All 5 products should have jobs published
        assertContentSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = numProducts)
        assertImageSyncJobsPublished(posProductIds = posProductIds, expectedJobCount = numProducts)
    }

    private fun getSingleDbBrandProductOptionMatchIdByMatchStatus(matchStatus: MatchStatus): Id<DbBrandProductOptionMatch> {
        return transactor.callPrimaryReadOnlyWithoutIndexChecking { session ->
            BrandProductOptionMatchQueries.findIdsByMatchStatus(
                session = session,
                brandLinkId = brandLinkId,
                matchStatus = matchStatus,
            ).single()
        }
    }

    private fun fetchPosProductIdsForProductTokens(productTokens: List<Token<PRODUCT>>): Set<Id<DbPosProduct>> {
        return transactor.callPrimaryReadOnly { session ->
            val dbProducts = FaireBrandProductQueries.findByTokens(session, productTokens)
            dbProducts.flatMap { product ->
                BrandProductOptionMatchQueries.findByFaireOptionTokens(
                    session = session,
                    brandLinkId = brandLinkId,
                    faireOptionTokens = product.options.map { it.token },
                ).mapNotNull { it.pos_product_option?.product?.id }
            }.toSet()
        }
    }

    private fun assertContentSyncJobsPublished(
        posProductIds: Set<Id<DbPosProduct>>,
        expectedJobCount: Int,
    ) {
        val contentJobs = jobPublisher.takePublishedJobs<FaireProductContentChangedJob>()
        val scopedContentJobs = jobPublisher.takePublishedJobs<FaireProductScopedContentChangedJob>()

        assertThat(contentJobs.size + scopedContentJobs.size).isEqualTo(expectedJobCount)

        if (expectedJobCount > 0) {
            val publishedPosProductIds = contentJobs.map { it.posProductId } +
                scopedContentJobs.map { it.posProductId }
            assertThat(publishedPosProductIds).containsExactlyInAnyOrderElementsOf(posProductIds)
            if (contentJobs.isNotEmpty()) {
                assertThat(contentJobs.map { it.pushAllContent }).containsOnly(true)
                assertThat(contentJobs.map { it.changeSet }).containsOnly(null)
            }
        }
    }

    private fun assertImageSyncJobsPublished(
        posProductIds: Set<Id<DbPosProduct>>,
        expectedJobCount: Int,
    ) {
        val imageJobs = jobPublisher.takePublishedJobs<FaireProductImagesChangedJob>()
        val scopedImageJobs = jobPublisher.takePublishedJobs<FaireProductScopedImagesChangedJob>()

        assertThat(imageJobs.size + scopedImageJobs.size).isEqualTo(expectedJobCount)

        if (expectedJobCount > 0) {
            val publishedPosProductIds = imageJobs.map { it.posProductId } +
                scopedImageJobs.map { it.posProductId }
            assertThat(publishedPosProductIds).containsExactlyInAnyOrderElementsOf(posProductIds)
            if (imageJobs.isNotEmpty()) {
                assertThat(imageJobs.map { it.pushAllImages }).containsOnly(true)
                assertThat(imageJobs.map { it.changeSet }).containsOnly(null)
            }
        }
    }
}
