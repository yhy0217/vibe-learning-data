package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import app.cash.backfila.embedded.createDryRun
import app.cash.backfila.embedded.createWetRun
import com.faire.common.mapNotNullToSet
import com.faire.core.logging.LogLevel
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.NOT_STARTED
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.faire.brand.BrandShopifyIntegrationTestHelper
import com.faire.shop_integration.faire.brand.catalog.sync.CreateFaireBrandProductJob
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatcher
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.ShopifyPosProductValidationResultsQueries
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class RepublishStrandedAutoCreationBackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var brandShopifyIntegrationTestHelper: BrandShopifyIntegrationTestHelper

    @Inject
    private lateinit var brandProductOptionMatcher: BrandProductOptionMatcher

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brandsPosTester: BrandsPosTester

    private var previousFilterLogLevel = Logger.filterLogLevel

    @BeforeEach
    fun setUp() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        previousFilterLogLevel = Logger.filterLogLevel
        Logger.filterLogLevel = LogLevel.INFO
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        TestInfoAppender.reset()
    }

    @AfterEach
    fun tearDown() {
        Logger.filterLogLevel = previousFilterLogLevel
    }

    @Test
    fun `dry run logs the eligible products and publishes nothing`() {
        val posProductIds = seedUnmatchedProducts(numberOfProducts = 2)
        val matchedId = posProductIds[0]
        val unmatchedId = posProductIds[1]
        matchBySku(matchedId)
        prepareRun()

        backfila.createDryRun<RepublishStrandedAutoCreationBackfill>(parameters = params()).execute()

        assertThat(publishedJobs()).isEmpty()
        val summary = TestInfoAppender.takeEntries()
            .single { it.message == "[dry-run] would republish CreateFaireBrandProductJob for stranded POS products" }
            .metadata
        assertThat(summary["eligibleCount"].toString()).isEqualTo("1")
        assertThat(summary["eligiblePosProductIds"].toString()).isEqualTo(unmatchedId.toString())
    }

    @Test
    fun `wet run publishes a job for each unmatched product and none for a matched one`() {
        val posProductIds = seedUnmatchedProducts(numberOfProducts = 2)
        val matchedId = posProductIds[0]
        val unmatchedId = posProductIds[1]
        matchBySku(matchedId)
        prepareRun()

        backfila.createWetRun<RepublishStrandedAutoCreationBackfill>(parameters = params()).execute()

        val jobs = publishedJobs()
        assertThat(jobs.map { it.posProductId }).containsExactly(unmatchedId)
        assertThat(jobs.map { it.brandLinkToken }).containsOnly(brandsPosTester.brandLinkToken!!)
    }

    @Test
    fun `only republishes the listed POS products when posProductIds is set`() {
        val listedId = seedUnmatchedProducts(numberOfProducts = 2).first()
        prepareRun()

        backfila.createWetRun<RepublishStrandedAutoCreationBackfill>(
            parameters = params().copy(posProductIds = listedId.longValue().toString()),
        ).execute()

        assertThat(publishedJobs().map { it.posProductId }).containsExactly(listedId)
    }

    @Test
    fun `skips a link without an import lifecycle state`() {
        seedUnmatchedProducts(numberOfProducts = 2)
        prepareRun()
        updateBrandLink { _, dbBrandLink -> dbBrandLink.importProductsToFaireAs = null }

        backfila.createWetRun<RepublishStrandedAutoCreationBackfill>(parameters = params()).execute()

        assertThat(publishedJobs()).isEmpty()
    }

    @Test
    fun `skips a link that has not finished integration onboarding`() {
        seedUnmatchedProducts(numberOfProducts = 2)
        prepareRun()
        updateBrandLink { _, dbBrandLink -> dbBrandLink.integrationOnboardingStage = NOT_STARTED }

        backfila.createWetRun<RepublishStrandedAutoCreationBackfill>(parameters = params()).execute()

        assertThat(publishedJobs()).isEmpty()
    }

    @Test
    fun `publishes the rest of the batch and then fails when one publish fails`() {
        val posProductIds = seedUnmatchedProducts(numberOfProducts = 2)
        prepareRun()
        jobPublisher.beforeNextPublish { error("queue unavailable") }

        assertThatThrownBy {
            backfila.createWetRun<RepublishStrandedAutoCreationBackfill>(parameters = params()).execute()
        }.hasStackTraceContaining("Failed to publish CreateFaireBrandProductJob for posProductId=")

        val publishedPosProductIds = publishedJobs().map { it.posProductId }
        assertThat(publishedPosProductIds).hasSize(1)
        assertThat(posProductIds).containsAll(publishedPosProductIds)
    }

    @Test
    fun `skips a link with automatic matching off`() {
        seedUnmatchedProducts(numberOfProducts = 2)
        prepareRun()
        updateBrandLink { _, dbBrandLink -> dbBrandLink.disableAutomaticProductMatching() }

        backfila.createWetRun<RepublishStrandedAutoCreationBackfill>(parameters = params()).execute()

        assertThat(publishedJobs()).isEmpty()
    }

    @Test
    fun `republishes on a link with automatic matching off when the run allows it`() {
        val posProductIds = seedUnmatchedProducts(numberOfProducts = 2)
        prepareRun()
        updateBrandLink { _, dbBrandLink -> dbBrandLink.disableAutomaticProductMatching() }

        backfila.createWetRun<RepublishStrandedAutoCreationBackfill>(
            parameters = params().copy(allowWithoutAutomaticMatching = true),
        ).execute()

        assertThat(publishedJobs().map { it.posProductId }).containsExactlyInAnyOrderElementsOf(posProductIds)
    }

    private fun params(): RepublishStrandedAutoCreationBackfill.Params = RepublishStrandedAutoCreationBackfill.Params(
        brandLinkToken = brandsPosTester.brandLinkToken!!.id,
    )

    private fun seedUnmatchedProducts(numberOfProducts: Int): List<Id<DbPosProduct>> {
        val shopifyProducts = brandShopifyIntegrationTestHelper.seedSkuMatchedProducts(
            brandsPosTester = brandsPosTester,
            numberOfProductPairs = numberOfProducts,
            numberOfOptionPairsPerProduct = 1,
        ).shopifyProducts
        return transactor.callPrimary { session ->
            BrandProductOptionMatchQueries.findByBrandLinkId(session, brandsPosTester.getBrandLinkId())
                .forEach { session.delete(it) }
            shopifyProducts.map { shopifyProduct ->
                val posProductId = PosProductQueries.singleByExternalId(
                    session = session,
                    posLinkId = brandsPosTester.posLinkId!!,
                    externalId = shopifyProduct.id.toString(),
                ).id
                ShopifyPosProductValidationResultsQueries.findByPosProductId(session, posProductId)
                    ?.let { session.delete(it) }
                posProductId
            }
        }
    }

    private fun matchBySku(posProductId: Id<DbPosProduct>) {
        updateBrandLink { _, dbBrandLink -> dbBrandLink.enableAutomaticProductMatching() }
        val skus = transactor.callPrimaryReadOnly { session ->
            session.load(posProductId).options.mapNotNullToSet { it.sku }
        }
        brandProductOptionMatcher.runAutomaticSkuMatcher(
            brandLinkId = brandsPosTester.getBrandLinkId(),
            skusToMatch = skus,
        )
    }

    private fun prepareRun() {
        updateBrandLink { _, dbBrandLink ->
            dbBrandLink.importProductsToFaireAs = ProductCreationLifecycleState.PUBLISHED
            dbBrandLink.integrationOnboardingStage = PREFERENCES_SAVED
            dbBrandLink.enableAutomaticProductMatching()
        }
        clock.advance(3, TimeUnit.HOURS)
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
    }

    private fun updateBrandLink(update: (WriteSession, DbBrandLink) -> Unit) {
        transactor.callPrimary { session ->
            val dbBrandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            update(session, dbBrandLink)
            session.update(dbBrandLink)
        }
    }

    private fun publishedJobs(): List<CreateFaireBrandProductJob> {
        return jobPublisher.takePublishedJobs<CreateFaireBrandProductJob>()
    }
}
