package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.sync.inventory.FaireBrandInventoryPusherJob
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.FaireProductPushAllOutOfStockPoliciesJob
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling.IGNORE
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling.MIRROR_POS
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

private const val CSV_FILE_NAME = "inventory_sync_options.csv"
private const val CSV_HEADER = "brand_token,option,value"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal class InventorySyncOptionsS3BackfillTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Test
    fun `untracked inventory true mirrors the POS and publishes an inventory resync`() {
        val brandsPosTester = createBrandWithInventorySyncEnabled()
        prepareJobAssertions()

        runBackfill(buildCsv("${brandsPosTester.brandToken.id},UNTRACKED_INVENTORY,true"))

        assertThat(loadUntrackedInventoryHandling(brandsPosTester)).isEqualTo(MIRROR_POS)
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>().single().identifierToken)
            .isEqualTo(brandsPosTester.brandToken)
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()).isEmpty()
    }

    @Test
    fun `untracked inventory false ignores untracked inventory without a resync`() {
        val brandsPosTester = createBrandWithInventorySyncEnabled()
        prepareJobAssertions()

        runBackfill(buildCsv("${brandsPosTester.brandToken.id},UNTRACKED_INVENTORY,false"))

        assertThat(loadUntrackedInventoryHandling(brandsPosTester)).isEqualTo(IGNORE)
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
    }

    @Test
    fun `continue selling true enables out of stock policy sync and publishes a policy push`() {
        val brandsPosTester = createBrandWithInventorySyncEnabled()
        prepareJobAssertions()

        runBackfill(buildCsv("${brandsPosTester.brandToken.id},CONTINUE_SELLING_WHEN_OUT_OF_STOCK,true"))

        assertBrandLink(brandsPosTester.getBrandLinkId()) {
            assertThat(outOfStockPolicySync).isTrue()
            assertThat(outOfStockPolicySyncEnabledAt).isNotNull()
            assertThat(untrackedInventoryHandling).isNull()
        }
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>().single().brandLinkToken)
            .isEqualTo(brandsPosTester.brandLinkToken)
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
    }

    @Test
    fun `continue selling false disables out of stock policy sync`() {
        val brandsPosTester = createBrandWithInventorySyncEnabled()
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = true) }
        prepareJobAssertions()

        runBackfill(buildCsv("${brandsPosTester.brandToken.id},CONTINUE_SELLING_WHEN_OUT_OF_STOCK,false"))

        assertBrandLink(brandsPosTester.getBrandLinkId()) {
            assertThat(outOfStockPolicySync).isFalse()
            assertThat(outOfStockPolicySyncEnabledAt).isNull()
        }
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()).isEmpty()
    }

    @Test
    fun `publishes nothing when the option already has the requested value`() {
        val brandsPosTester = createBrandWithInventorySyncEnabled()
        transactor.callPrimary { session ->
            session.load(brandsPosTester.getBrandLinkId()).untrackedInventoryHandling = MIRROR_POS
        }
        prepareJobAssertions()

        runBackfill(buildCsv("${brandsPosTester.brandToken.id},UNTRACKED_INVENTORY,true"))

        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
    }

    @Test
    fun `applies the last row when an option is listed twice for a brand`() {
        val brandsPosTester = createBrandWithInventorySyncEnabled()
        prepareJobAssertions()

        runBackfill(
            buildCsv(
                "${brandsPosTester.brandToken.id},UNTRACKED_INVENTORY,true",
                "${brandsPosTester.brandToken.id},UNTRACKED_INVENTORY,false",
            ),
        )

        assertThat(loadUntrackedInventoryHandling(brandsPosTester)).isEqualTo(IGNORE)
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
    }

    @Test
    fun `rejects a blank csv file name`() {
        assertThatThrownBy {
            backfila.runBackfill<InventorySyncOptionsS3Backfill, InventorySyncOptionsS3Backfill.Parameters>(
                params = InventorySyncOptionsS3Backfill.Parameters(csvFileName = " "),
            )
        }.hasMessageContaining("csvFileName must not be blank")
    }

    @Test
    fun `dry run changes nothing`() {
        val brandsPosTester = createBrandWithInventorySyncEnabled()
        prepareJobAssertions()

        runBackfill(
            buildCsv(
                "${brandsPosTester.brandToken.id},UNTRACKED_INVENTORY,true",
                "${brandsPosTester.brandToken.id},CONTINUE_SELLING_WHEN_OUT_OF_STOCK,true",
            ),
            dryRun = true,
        )

        assertBrandLink(brandsPosTester.getBrandLinkId()) {
            assertThat(untrackedInventoryHandling).isNull()
            assertThat(outOfStockPolicySync).isFalse()
        }
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
        assertThat(jobPublisher.takePublishedJobs<FaireProductPushAllOutOfStockPoliciesJob>()).isEmpty()
    }

    @Test
    fun `skips brands without an active Shopify brand link`() {
        val brandsPosTester = createBrandWithInventorySyncEnabled()
        val brandLinkId = brandsPosTester.getBrandLinkId()
        transactor.callPrimary { session -> session.load(brandLinkId).moveToUnlinkedState() }
        prepareJobAssertions()

        runBackfill(
            buildCsv(
                "${brandsPosTester.brandToken.id},UNTRACKED_INVENTORY,true",
                "${Token.generate<BRAND>().id},UNTRACKED_INVENTORY,true",
            ),
        )

        assertBrandLink(brandLinkId) { assertThat(untrackedInventoryHandling).isNull() }
        assertThat(jobPublisher.takePublishedJobs<FaireBrandInventoryPusherJob>()).isEmpty()
    }

    private fun prepareJobAssertions() {
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
    }

    private fun createBrandWithInventorySyncEnabled(): BrandsPosTester {
        val brandToken = Token.generate<BRAND>()
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(brandToken)
            .shopifyStoreId("shop-${brandToken.id}")
            .completeIntegrationOnboarding()
            .buildBrandTester()
        brandsPosTester.toggleInventorySyncSetting(true)
        brandsPosTester.updateBrandSettings { settings -> settings.copy(outOfStockPolicySync = false) }
        return brandsPosTester
    }

    private fun loadUntrackedInventoryHandling(brandsPosTester: BrandsPosTester) =
        transactor.callPrimaryReadOnly { session ->
            session.load(brandsPosTester.getBrandLinkId()).untrackedInventoryHandling
        }

    private fun assertBrandLink(brandLinkId: Id<DbBrandLink>, assertions: DbBrandLink.() -> Unit) {
        transactor.callPrimaryReadOnly { session -> session.load(brandLinkId).assertions() }
    }

    private fun runBackfill(csv: String, dryRun: Boolean = false) {
        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = CSV_FILE_NAME,
                content = csv,
            )
            backfila.runBackfill<InventorySyncOptionsS3Backfill, InventorySyncOptionsS3Backfill.Parameters>(
                params = InventorySyncOptionsS3Backfill.Parameters(csvFileName = CSV_FILE_NAME),
                dryRun = dryRun,
            )
        }
    }

    private fun buildCsv(vararg rows: String): String {
        return (listOf(CSV_HEADER) + rows).joinToString("\n")
    }
}
