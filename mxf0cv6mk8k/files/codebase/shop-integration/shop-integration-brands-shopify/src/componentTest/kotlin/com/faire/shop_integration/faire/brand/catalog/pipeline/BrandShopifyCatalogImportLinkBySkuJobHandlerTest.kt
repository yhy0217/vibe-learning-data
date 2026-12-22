package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.PRODUCT_OPTION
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
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_CATALOG_IMPORT_LINK_BY_SKU_PAGE_SIZE
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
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

private const val PAGE_SIZE = 2
private const val SKU_A = "SKU-A"
private const val SKU_B = "SKU-B"
private const val SKU_ON_TWO_PAGES = "SKU-C"
private val VARIANT_SKUS_BY_SHOPIFY_PRODUCT_ID = mapOf(
    "100" to listOf(SKU_A),
    "200" to listOf(SKU_B),
    "300" to listOf(null, ""),
    "400" to listOf(SKU_ON_TWO_PAGES),
    "500" to listOf(SKU_ON_TWO_PAGES),
)
private val SHOPIFY_PRODUCT_IDS = VARIANT_SKUS_BY_SHOPIFY_PRODUCT_ID.keys.toList()
private val PAGE_CURSORS = SHOPIFY_PRODUCT_IDS.chunked(PAGE_SIZE).map { it.last() }

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandShopifyCatalogImportLinkBySkuJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testHelper: BrandShopifyCatalogImportTestHelper

    @Inject
    private lateinit var brandProductOptionMatcher: BrandProductOptionMatcher

    @Inject
    private lateinit var handler: BrandShopifyCatalogImportLinkBySkuJobHandler

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>
    private lateinit var expectedMatches: Map<Token<PRODUCT_OPTION>, String?>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        jobPublisher.runJobs(false)
        settingsMutator.writeSingleValue(SHOPIFY_CATALOG_IMPORT_LINK_BY_SKU_PAGE_SIZE, PAGE_SIZE)
        testHelper.enableAutomaticProductMatching(brandsPosTester)
        importToken = testHelper.createImport(brandsPosTester)
        testHelper.updateImport(brandsPosTester, importToken) {
            markStarted()
            markPullingFromShopify()
            markPulledFromShopify()
        }
        testHelper.createProgress(importToken) { currentStage = BrandShopifyCatalogImportStage.LINK_BY_SKU }

        val variantIdsByShopifyProductId = VARIANT_SKUS_BY_SHOPIFY_PRODUCT_ID.mapValues { (shopifyProductId, skus) ->
            testHelper.createShopifyProduct(brandsPosTester, shopifyProductId, skus)
        }
        val faireSkus = listOf(SKU_A, SKU_B, SKU_ON_TWO_PAGES)
        val faireOptionsBySku = faireSkus.zip(testHelper.createFaireOptions(brandsPosTester.brandToken, faireSkus)).toMap()
        expectedMatches = mapOf(
            faireOptionsBySku.getValue(SKU_A) to variantIdsByShopifyProductId.getValue(SHOPIFY_PRODUCT_IDS[0]).single(),
            faireOptionsBySku.getValue(SKU_B) to variantIdsByShopifyProductId.getValue(SHOPIFY_PRODUCT_IDS[1]).single(),
        )
    }

    @Test
    fun `one whole-link SKU match on the same fixture produces the expected links`() {
        brandProductOptionMatcher.runAutomaticSkuMatcher(brandsPosTester.getBrandLinkId())

        assertThat(testHelper.findMatchedPosOptionExternalIdsByFaireOption(brandsPosTester)).isEqualTo(expectedMatches)
    }

    @Test
    fun `links one page per job and ends with the same links as one whole-link SKU match`() {
        runToCompletion()

        assertLinkedEveryProductOnce()
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>().map { it.lastShopifyProductId })
            .containsExactlyElementsOf(PAGE_CURSORS)
    }

    @Test
    fun `a worker that dies after writing links but before its checkpoint commits replays that page once`() {
        testHelper.beforeNextCheckpointPublish { error(BrandShopifyCatalogImportTestHelper.WORKER_DIED) }

        assertThatThrownBy { handle(job(lastShopifyProductId = null)) }.hasMessage(BrandShopifyCatalogImportTestHelper.WORKER_DIED)
        assertThat(TestErrorAppender.removeMessagesContaining(BrandShopifyCatalogImportTestHelper.WORKER_DIED)).isTrue()
        assertThat(testHelper.findMatchedPosOptionExternalIdsByFaireOption(brandsPosTester)).isEqualTo(expectedMatches)
        testHelper.readProgress(importToken) {
            assertThat(linkBySkuLastShopifyProductId).isNull()
            assertThat(linkBySkuProductCount).isEqualTo(0)
        }
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>()).isEmpty()

        runToCompletion()

        assertLinkedEveryProductOnce()
    }

    @Test
    fun `a delivery replayed after its checkpoint committed does nothing`() {
        handle(job(lastShopifyProductId = null))

        val replayedRun = handle(job(lastShopifyProductId = null))

        assertThat(replayedRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(testHelper.readProgress(importToken) { linkBySkuProductCount }).isEqualTo(PAGE_SIZE)
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>()).containsExactly(job(PAGE_CURSORS.first()))
    }

    @Test
    fun `the empty terminal page replayed after completion does nothing`() {
        runToCompletion()
        val completedAt = testHelper.readProgress(importToken) { linkBySkuCompletedAt }
        clock.advance(Duration.ofMinutes(1))

        val replayedRun = handle(job(lastShopifyProductId = SHOPIFY_PRODUCT_IDS.last()))

        assertThat(replayedRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(testHelper.readProgress(importToken) { linkBySkuCompletedAt }).isEqualTo(completedAt)
        assertLinkedEveryProductOnce()
    }

    @Test
    fun `a cancelled import stops the job before linking`() {
        brandsPosTester.cancelBrandCatalogImport(importToken)

        val jobRun = handle(job(lastShopifyProductId = null))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(testHelper.findMatchedPosOptionExternalIdsByFaireOption(brandsPosTester)).isEmpty()
        assertThat(testHelper.readProgress(importToken) { linkBySkuLastShopifyProductId }).isNull()
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>()).isEmpty()
    }

    @Test
    fun `two deliveries racing on one checkpoint advance it once`() {
        val deliveries = testHelper.runRacingDeliveries { handle(job(lastShopifyProductId = null)) }

        assertThat(deliveries.second.state).isEqualTo(RunState.DONE)
        val loser = deliveries.first.getOrThrow()
        assertThat(loser.state).isEqualTo(RunState.SKIPPED)
        assertThat(loser.message).isEqualTo("Job cursor null does not match the link by SKU cursor ${PAGE_CURSORS.first()}.")
        assertThat(testHelper.readProgress(importToken) { linkBySkuProductCount }).isEqualTo(PAGE_SIZE)
        assertThat(jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>()).containsExactly(job(PAGE_CURSORS.first()))
        runToCompletion(job(PAGE_CURSORS.first()))
        assertLinkedEveryProductOnce()
    }

    @Test
    fun `dead-lettering fails the stage and the import`() {
        handler.onDeadLettered(
            job(lastShopifyProductId = null),
            JobRun.abort("Job failed after max retries"),
            JobHandler.DeadLetterMetricTags(productArea = ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT, jobPriority = JobPriority.NORMAL),
        )

        assertThat(testHelper.readProgress(importToken) { status }).isEqualTo(BrandShopifyCatalogImportProgressStatus.FAILED)
        assertThat(testHelper.readImport(brandsPosTester, importToken) { state }).isEqualTo(BrandCatalogImportState.FAILED)
    }

    private fun runToCompletion(startJob: BrandShopifyCatalogImportLinkBySkuJob = job(lastShopifyProductId = null)) {
        var job = startJob
        repeat(SHOPIFY_PRODUCT_IDS.size + 2) {
            handle(job)
            if (testHelper.readProgress(importToken) { linkBySkuCompletedAt } != null) return
            job = jobPublisher.publishedJobs<BrandShopifyCatalogImportLinkBySkuJob>().last()
        }
        error("Link by SKU did not finish")
    }

    private fun assertLinkedEveryProductOnce() {
        assertThat(testHelper.findMatchedPosOptionExternalIdsByFaireOption(brandsPosTester)).isEqualTo(expectedMatches)
        testHelper.readProgress(importToken) {
            assertThat(currentStage).isEqualTo(BrandShopifyCatalogImportStage.LINK_BY_SKU)
            assertThat(linkBySkuLastShopifyProductId).isEqualTo(SHOPIFY_PRODUCT_IDS.last())
            assertThat(linkBySkuProductCount).isEqualTo(SHOPIFY_PRODUCT_IDS.size)
            assertThat(linkBySkuCompletedAt).isNotNull()
        }

        brandProductOptionMatcher.runAutomaticSkuMatcher(brandsPosTester.getBrandLinkId())

        assertThat(testHelper.findMatchedPosOptionExternalIdsByFaireOption(brandsPosTester)).isEqualTo(expectedMatches)
    }

    private fun job(lastShopifyProductId: String?): BrandShopifyCatalogImportLinkBySkuJob {
        return BrandShopifyCatalogImportLinkBySkuJob(
            identifierToken = brandsPosTester.brandLinkToken!!,
            importToken = importToken,
            lastShopifyProductId = lastShopifyProductId,
        )
    }

    private fun handle(job: BrandShopifyCatalogImportLinkBySkuJob): JobRun = handler.handle(job)
}
