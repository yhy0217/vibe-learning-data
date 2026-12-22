package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.fromJson
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.email.EmailTemplate
import com.faire.email.client.FakeInternalOutgoingEmailServiceApi
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.retailers.internal_service.BrandCatalogImportFailed
import com.faire.retailers.internal_service.BrandCatalogImportFailed.FailurePoint
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.faire.brand.catalog.pipeline.BrandShopifyCatalogImportStageTracker.StageLoadResult
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val FAILURE_MESSAGE = "All retries failed"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandShopifyCatalogImportStageTrackerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var internalOutgoingEmailServiceApi: FakeInternalOutgoingEmailServiceApi

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var testHelper: BrandShopifyCatalogImportTestHelper

    @Inject
    private lateinit var tracker: BrandShopifyCatalogImportStageTracker

    private lateinit var brandsPosTester: BrandsPosTester
    private lateinit var importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        jobPublisher.runJobs(false)
        importToken = testHelper.createImport(brandsPosTester)
        testHelper.updateImport(brandsPosTester, importToken) {
            markStarted()
            markPullingFromShopify()
            markPulledFromShopify()
        }
        testHelper.createProgress(importToken) { currentStage = BrandShopifyCatalogImportStage.LINK_BY_SKU }
    }

    @Test
    fun `proceeds when the import is running at the expected stage`() {
        val result = load(BrandShopifyCatalogImportStage.LINK_BY_SKU) as StageLoadResult.Proceed

        with(result) {
            assertThat(dbImport.token).isEqualTo(importToken)
            assertThat(dbProgress.brandCatalogImportToken).isEqualTo(importToken)
        }
    }

    @Test
    fun `stops when the import has no progress row`() {
        testHelper.updateImport(brandsPosTester, importToken) { markCancelled() }
        val otherImportToken = testHelper.createImport(brandsPosTester)

        val result = brandsPosTester.inBrandLinkScope {
            transactor.callPrimaryReadOnly { session ->
                tracker.load(session, otherImportToken, BrandShopifyCatalogImportStage.PULL_PRODUCTS)
            }
        }

        assertThat(result).isEqualTo(StageLoadResult.Stop("Import $otherImportToken has no progress row."))
    }

    @Test
    fun `stops when the import is cancelled`() {
        testHelper.updateImport(brandsPosTester, importToken) { markCancelled() }

        val result = load(BrandShopifyCatalogImportStage.LINK_BY_SKU)

        assertThat(result).isEqualTo(StageLoadResult.Stop("Import $importToken is CANCELLED."))
    }

    @Test
    fun `stops when the progress row is not running`() {
        testHelper.updateProgress(importToken) { status = BrandShopifyCatalogImportProgressStatus.FAILED }

        val result = load(BrandShopifyCatalogImportStage.LINK_BY_SKU)

        assertThat(result).isEqualTo(StageLoadResult.Stop("Import $importToken progress is FAILED."))
    }

    @Test
    fun `stops when the import is at another stage`() {
        val result = load(BrandShopifyCatalogImportStage.PULL_PRODUCTS)

        assertThat(result).isEqualTo(
            StageLoadResult.Stop("Import $importToken is at stage LINK_BY_SKU, not PULL_PRODUCTS."),
        )
    }

    @Test
    fun `marking the stage failed fails the progress row and the import and emails the brand`() {
        markStageFailed(BrandShopifyCatalogImportStage.LINK_BY_SKU)

        testHelper.readProgress(importToken) {
            assertThat(status).isEqualTo(BrandShopifyCatalogImportProgressStatus.FAILED)
            assertThat(lastFailureMessage).isEqualTo(FAILURE_MESSAGE)
        }
        testHelper.readImport(brandsPosTester, importToken) {
            assertThat(state).isEqualTo(BrandCatalogImportState.FAILED)
            assertThat(failure!!.message).isEqualTo(FAILURE_MESSAGE)
        }
        assertThat(failureEmailPoints()).containsExactly(FailurePoint.FAIRE_PUSH)
    }

    @Test
    fun `marking the pull stage failed reports a Shopify pull failure`() {
        testHelper.updateProgress(importToken) { currentStage = BrandShopifyCatalogImportStage.PULL_PRODUCTS }

        markStageFailed(BrandShopifyCatalogImportStage.PULL_PRODUCTS)

        assertThat(failureEmailPoints()).containsExactly(FailurePoint.SHOPIFY_PULL)
    }

    @Test
    fun `marking the stage failed does nothing once the import is cancelled`() {
        testHelper.updateImport(brandsPosTester, importToken) { markCancelled() }

        markStageFailed(BrandShopifyCatalogImportStage.LINK_BY_SKU)

        assertThat(testHelper.readProgress(importToken) { status }).isEqualTo(BrandShopifyCatalogImportProgressStatus.RUNNING)
        assertThat(testHelper.readImport(brandsPosTester, importToken) { state }).isEqualTo(BrandCatalogImportState.CANCELLED)
        assertThat(internalOutgoingEmailServiceApi.outgoingEmails).isEmpty()
    }

    private fun load(expectedStage: BrandShopifyCatalogImportStage): StageLoadResult {
        return brandsPosTester.inBrandLinkScope {
            transactor.callPrimaryReadOnly { session -> tracker.load(session, importToken, expectedStage) }
        }
    }

    private fun markStageFailed(stage: BrandShopifyCatalogImportStage) {
        brandsPosTester.inBrandLinkScope { tracker.markStageFailed(importToken, stage, FAILURE_MESSAGE) }
    }

    private fun failureEmailPoints(): List<FailurePoint?> {
        return internalOutgoingEmailServiceApi.outgoingEmails
            .filter { it.template == EmailTemplate.BRAND_CATALOG_IMPORT_FAILURE_NOTIFICATION.name }
            .map { gson.fromJson<BrandCatalogImportFailed>(it.data_!!).failurePoint }
    }
}
