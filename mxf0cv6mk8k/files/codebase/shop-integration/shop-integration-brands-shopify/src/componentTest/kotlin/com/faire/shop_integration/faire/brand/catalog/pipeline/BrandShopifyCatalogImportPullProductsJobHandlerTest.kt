package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.jobqueue.amazonsqs.JobPriority
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCTS_REQUEST_LIMIT
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

private const val PAGE_SIZE = 2
private const val TIED_PRODUCT_COUNT = 7L

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandShopifyCatalogImportPullProductsJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var productsGraphQLClient: FakeProductsGraphQLClient

    @Inject
    private lateinit var testHelper: BrandShopifyCatalogImportTestHelper

    @Inject
    private lateinit var handler: BrandShopifyCatalogImportPullProductsJobHandler

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>
    private lateinit var tiedUpdatedAt: Instant

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        jobPublisher.runJobs(false)
        settingsMutator.writeSingleValue(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCTS_REQUEST_LIMIT, PAGE_SIZE)
        importToken = testHelper.createImport(brandsPosTester)
        testHelper.createProgress(importToken)
        productsGraphQLClient.getProductsRequests.clear()
        tiedUpdatedAt = clock.currentInstant()
    }

    @Test
    fun `pulls one page per job, then finishes with every product and one link by SKU job`() {
        addTiedProducts()

        runPullToCompletion()

        assertPulledEveryTiedProductOnce()
        assertThat(requestedCursors()).isEqualTo(pageCursors())
    }

    @Test
    fun `a Shopify failure before a page commits resumes at the same cursor`() {
        addTiedProducts()
        handle(firstJob())
        handle(nextJob())
        productsGraphQLClient.failOnGetProductsPage = 3

        assertThatThrownBy { handle(nextJob()) }.isInstanceOfSatisfying(ApiFailureException::class.java) {
            assertThat(it.failure.reason).isEqualTo(ApiFailureReason.SERVICE_UNAVAILABLE_ERROR)
        }
        assertThat(TestErrorAppender.removeMessagesContaining(ApiFailureReason.SERVICE_UNAVAILABLE_ERROR.name)).isTrue()
        productsGraphQLClient.failOnGetProductsPage = null
        runPullToCompletion(nextJob())

        assertPulledEveryTiedProductOnce()
        val cursors = pageCursors()
        assertThat(requestedCursors().filterNot { it == cursors[2] }).containsExactly(cursors[0], cursors[1], cursors[3])
        assertThat(requestedCursors().count { it == cursors[2] }).isGreaterThan(1)
    }

    @Test
    fun `a worker that dies after saving a page but before its checkpoint commits replays only that page`() {
        addTiedProducts()
        handle(firstJob())
        val secondJob = nextJob()
        testHelper.beforeNextCheckpointPublish { error(BrandShopifyCatalogImportTestHelper.WORKER_DIED) }

        assertThatThrownBy { handle(secondJob) }.hasMessage(BrandShopifyCatalogImportTestHelper.WORKER_DIED)
        assertThat(TestErrorAppender.removeMessagesContaining(BrandShopifyCatalogImportTestHelper.WORKER_DIED)).isTrue()
        assertThat(pulledExternalIds()).containsExactlyInAnyOrder("1", "2", "3", "4")
        assertThat(testHelper.readProgress(importToken) { pullProductsProductCount }).isEqualTo(PAGE_SIZE)
        assertThat(testHelper.readProgress(importToken) { pullProductsShopifyCursor }).isEqualTo(secondJob.shopifyCursor)
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportPullProductsJob>()).containsExactly(secondJob)

        runPullToCompletion(secondJob)

        assertPulledEveryTiedProductOnce()
    }

    @Test
    fun `a delivery replayed after its checkpoint committed does nothing`() {
        addTiedProducts()
        handle(firstJob())
        handle(nextJob())

        val replayedRun = handle(firstJob())
        runPullToCompletion(nextJob())
        val iteratorAfterCompletion = testHelper.storeIteratorNextMinTime(brandsPosTester)
        val replayedTerminalRun = handle(jobPublisher.publishedJobs<BrandShopifyCatalogImportPullProductsJob>().last())

        assertThat(replayedRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(replayedTerminalRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(testHelper.storeIteratorNextMinTime(brandsPosTester)).isEqualTo(iteratorAfterCompletion)
        assertPulledEveryTiedProductOnce()
        assertThat(requestedCursors()).isEqualTo(pageCursors())
    }

    @Test
    fun `the store iterator does not move until the last page is saved`() {
        addTiedProducts()

        pullAllPagesExceptLast()

        assertThat(testHelper.storeIteratorNextMinTime(brandsPosTester)).isNull()
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>()).isEmpty()
    }

    @Test
    fun `an empty first page finishes the stage without moving the store iterator`() {
        val jobRun = handle(firstJob())

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        testHelper.readProgress(importToken) {
            assertThat(currentStage).isEqualTo(BrandShopifyCatalogImportStage.LINK_BY_SKU)
            assertThat(pullProductsProductCount).isEqualTo(0)
        }
        assertThat(testHelper.storeIteratorNextMinTime(brandsPosTester)).isNull()
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>()).containsExactly(firstLinkBySkuJob())
    }

    @Test
    fun `an empty last page after a full page finishes the stage without stepping the iterator past its coverage`() {
        testHelper.moveStoreIteratorTo(brandsPosTester, tiedUpdatedAt)
        val iteratorBeforeImport = testHelper.storeIteratorNextMinTime(brandsPosTester)
        addProducts(1L..(PAGE_SIZE + 1))
        handle(firstJob())
        productsGraphQLClient.deleteProduct(brandsPosTester.posMerchantId, productId = PAGE_SIZE + 1L)

        val lastRun = handle(nextJob())

        assertThat(lastRun.state).isEqualTo(RunState.DONE)
        assertThat(testHelper.readProgress(importToken) { currentStage }).isEqualTo(BrandShopifyCatalogImportStage.LINK_BY_SKU)
        assertThat(testHelper.storeIteratorNextMinTime(brandsPosTester)).isEqualTo(iteratorBeforeImport)
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>()).containsExactly(firstLinkBySkuJob())
    }

    @Test
    fun `a store sync that moved the iterator further during the import is not moved back`() {
        addTiedProducts()
        pullAllPagesExceptLast()
        val laterSyncUpdatedAt = tiedUpdatedAt.plus(Duration.ofHours(1))
        testHelper.moveStoreIteratorTo(brandsPosTester, laterSyncUpdatedAt)

        handle(nextJob())

        assertThat(testHelper.storeIteratorNextMinTime(brandsPosTester))
            .isEqualTo(laterSyncUpdatedAt.minus(TimestampIteratorManager.MIN_LAG_INTERVAL))
    }

    @Test
    fun `a cancelled import stops before fetching the next page and leaves the store iterator alone`() {
        addTiedProducts()
        handle(firstJob())
        brandsPosTester.cancelBrandCatalogImport(importToken)

        val jobRun = handle(nextJob())

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(requestedCursors()).hasSize(1)
        assertThat(testHelper.storeIteratorNextMinTime(brandsPosTester)).isNull()
        assertThat(testHelper.readImport(brandsPosTester, importToken) { state }).isEqualTo(BrandCatalogImportState.CANCELLED)
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>()).isEmpty()
    }

    @Test
    fun `two deliveries racing on one checkpoint advance it once`() {
        addTiedProducts()
        handle(firstJob())
        val secondJob = nextJob()

        val deliveries = testHelper.runRacingDeliveries { handle(secondJob) }

        assertThat(deliveries.second.state).isEqualTo(RunState.DONE)
        val thirdJob = nextJob()
        val loser = deliveries.first.getOrThrow()
        assertThat(loser.state).isEqualTo(RunState.SKIPPED)
        assertThat(loser.message)
            .isEqualTo("Job cursor ${secondJob.shopifyCursor} does not match the pull products cursor ${thirdJob.shopifyCursor}.")
        assertThat(testHelper.readProgress(importToken) { pullProductsProductCount }).isEqualTo(2 * PAGE_SIZE)
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportPullProductsJob>()).containsExactly(secondJob, thirdJob)
        runPullToCompletion(thirdJob)
        assertPulledEveryTiedProductOnce()
    }

    @Test
    fun `dead-lettering fails the stage and the import`() {
        handler.onDeadLettered(
            firstJob(),
            JobRun.abort("Job failed after max retries"),
            JobHandler.DeadLetterMetricTags(productArea = ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT, jobPriority = JobPriority.NORMAL),
        )

        assertThat(testHelper.readProgress(importToken) { status }).isEqualTo(BrandShopifyCatalogImportProgressStatus.FAILED)
        assertThat(testHelper.readImport(brandsPosTester, importToken) { state }).isEqualTo(BrandCatalogImportState.FAILED)
    }

    private fun addTiedProducts() = addProducts(1L..TIED_PRODUCT_COUNT)

    private fun pullAllPagesExceptLast() {
        handle(firstJob())
        handle(nextJob())
        handle(nextJob())
    }

    private fun addProducts(productIds: LongRange) {
        for (productId in productIds) {
            val shopifyProduct = TestShopifyProducts.buildValidShopifyProduct(productId = productId)
            brandsPosTester.getShopifyClient().addProduct(shopifyProduct, enrich = false)
        }
    }

    private fun runPullToCompletion(startJob: BrandShopifyCatalogImportPullProductsJob = firstJob()) {
        var job = startJob
        repeat(TIED_PRODUCT_COUNT.toInt() + 1) {
            handle(job)
            if (jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>().isNotEmpty()) return
            job = nextJob()
        }
        error("Pull did not finish")
    }

    private fun assertPulledEveryTiedProductOnce() {
        assertThat(pulledExternalIds()).containsExactlyInAnyOrderElementsOf((1..TIED_PRODUCT_COUNT).map { it.toString() })
        testHelper.readProgress(importToken) {
            assertThat(currentStage).isEqualTo(BrandShopifyCatalogImportStage.LINK_BY_SKU)
            assertThat(status).isEqualTo(BrandShopifyCatalogImportProgressStatus.RUNNING)
            assertThat(pullProductsProductCount).isEqualTo(TIED_PRODUCT_COUNT.toInt())
            assertThat(pullProductsCompletedAt).isEqualTo(clock.currentDateTime())
        }
        assertThat(testHelper.readImport(brandsPosTester, importToken) { state }).isEqualTo(BrandCatalogImportState.PULLED_FROM_SHOPIFY)
        assertThat(testHelper.storeIteratorNextMinTime(brandsPosTester))
            .isEqualTo(tiedUpdatedAt.minus(TimestampIteratorManager.MIN_LAG_INTERVAL))
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>()).containsExactly(firstLinkBySkuJob())
    }

    private fun pageCursors(): List<String?> {
        return listOf(null) + jobPublisher.publishedJobs<BrandShopifyCatalogImportPullProductsJob>().map { it.shopifyCursor }.distinct()
    }

    private fun requestedCursors(): List<String?> = productsGraphQLClient.getProductsRequests.map { it.endCursor }

    private fun pulledExternalIds(): List<String> {
        return testHelper.findNonDeletedPosProductExternalIds(brandsPosTester, (1..TIED_PRODUCT_COUNT).map { it.toString() })
    }

    private fun firstJob(): BrandShopifyCatalogImportPullProductsJob {
        return BrandShopifyCatalogImportPullProductsJob(
            identifierToken = brandsPosTester.brandLinkToken!!,
            importToken = importToken,
            shopifyCursor = null,
        )
    }

    private fun nextJob(): BrandShopifyCatalogImportPullProductsJob {
        return jobPublisher.publishedJobs<BrandShopifyCatalogImportPullProductsJob>().last()
    }

    private fun firstLinkBySkuJob(): BrandShopifyCatalogImportLinkBySkuJob {
        return BrandShopifyCatalogImportLinkBySkuJob(
            identifierToken = brandsPosTester.brandLinkToken!!,
            importToken = importToken,
            lastShopifyProductId = null,
        )
    }

    private fun handle(job: BrandShopifyCatalogImportPullProductsJob): JobRun = handler.handle(job)
}
