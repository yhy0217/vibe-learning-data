package com.faire.shop_integration.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.sync.variant_import.TriggerBrandPosProductOptionImportJob
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeShopifyClient
import com.faire.test.shop_integration.integration.ShopifyIntegrationTester
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CSV_FILE_NAME = "rerun_shopify_variant_imports.csv"
private const val CSV_HEADER = "brand_link_token,pos_product_id"

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class RerunShopifyVariantImportsS3BackfillTest {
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
    private lateinit var shopifyClient: FakeShopifyClient

    @Inject
    private lateinit var shopifyIntegrationTester: ShopifyIntegrationTester

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
    }

    @Test
    fun `publishes a variant import trigger for each listed POS product`() {
        val posProductIds = createPosProducts(1, 2)
        val firstId = posProductIds.first()
        val secondId = posProductIds.last()
        prepareJobAssertions()

        runBackfill(buildCsv(row(firstId), row(secondId), row(firstId)))

        assertThat(jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()).containsExactlyInAnyOrder(
            triggerJob(firstId),
            triggerJob(secondId),
        )
    }

    @Test
    fun `dry run publishes nothing`() {
        val posProductId = createPosProducts(1).single()
        prepareJobAssertions()

        runBackfill(buildCsv(row(posProductId)), dryRun = true)

        assertThat(jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `skips deleted POS products and ids that are not on the brand link`() {
        val posProductIds = createPosProducts(1, 2)
        val deletedId = posProductIds.first()
        val liveId = posProductIds.last()
        transactor.callPrimary { session -> session.load(deletedId).deleted = true }
        prepareJobAssertions()

        runBackfill(buildCsv(row(deletedId), row(liveId), row(Id.of(liveId.id + 1_000_000))))

        assertThat(jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>())
            .containsExactly(triggerJob(liveId))
    }

    @Test
    fun `skips rows for brand links that are inactive or missing`() {
        val posProductId = createPosProducts(1).single()
        val unlinkedRow = row(posProductId)
        transactor.callPrimary { session -> session.load(brandsPosTester.getBrandLinkId()).moveToUnlinkedState() }
        prepareJobAssertions()

        runBackfill(
            buildCsv(
                unlinkedRow,
                "${Token.generate<RETAILER_POS_BRAND_LINK>().id},${posProductId.id}",
            ),
        )

        assertThat(jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `skips a POS product listed under another brand's link`() {
        val posProductId = createPosProducts(1).single()
        val otherBrandToken = Token.generate<BRAND>()
        val otherBrandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get()
            .brand(otherBrandToken)
            .shopifyStoreId("shop-${otherBrandToken.id}")
            .completeIntegrationOnboarding()
            .buildBrandTester()
        prepareJobAssertions()

        runBackfill(buildCsv("${otherBrandsPosTester.brandLinkToken!!.id},${posProductId.id}"))

        assertThat(jobPublisher.takePublishedJobs<TriggerBrandPosProductOptionImportJob>()).isEmpty()
    }

    @Test
    fun `rejects a blank csv file name`() {
        assertThatThrownBy {
            backfila.runBackfill<RerunShopifyVariantImportsS3Backfill, RerunShopifyVariantImportsS3Backfill.Parameters>(
                params = RerunShopifyVariantImportsS3Backfill.Parameters(csvFileName = " "),
            )
        }.hasMessageContaining("csvFileName must not be blank")
    }

    private fun createPosProducts(vararg shopifyProductIds: Long): List<Id<DbPosProduct>> {
        for (shopifyProductId in shopifyProductIds) {
            shopifyClient.addProduct(TestShopifyProducts.buildValidShopifyProduct(productId = shopifyProductId))
        }
        shopifyIntegrationTester.runPullTasks()
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbPosProductTable) { posProducts ->
                addEq(posProducts.pos_link_id, brandsPosTester.posLinkId!!)
                project(posProducts.id)
            }.list().sortedBy { it.id }
        }
    }

    private fun row(posProductId: Id<DbPosProduct>): String = "${brandsPosTester.brandLinkToken!!.id},${posProductId.id}"

    private fun triggerJob(posProductId: Id<DbPosProduct>): TriggerBrandPosProductOptionImportJob = TriggerBrandPosProductOptionImportJob(
        posProductId = posProductId,
        brandLinkToken = brandsPosTester.brandLinkToken!!,
    )

    private fun prepareJobAssertions() {
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
    }

    private fun runBackfill(csv: String, dryRun: Boolean = false) {
        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = CSV_FILE_NAME,
                content = csv,
            )
            backfila.runBackfill<RerunShopifyVariantImportsS3Backfill, RerunShopifyVariantImportsS3Backfill.Parameters>(
                params = RerunShopifyVariantImportsS3Backfill.Parameters(csvFileName = CSV_FILE_NAME),
                dryRun = dryRun,
            )
        }
    }

    private fun buildCsv(vararg rows: String): String {
        return (listOf(CSV_HEADER) + rows).joinToString("\n")
    }
}
