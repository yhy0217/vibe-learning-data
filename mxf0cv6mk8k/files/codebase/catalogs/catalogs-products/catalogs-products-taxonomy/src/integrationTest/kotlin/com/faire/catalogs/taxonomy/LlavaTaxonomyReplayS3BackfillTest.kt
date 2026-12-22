package com.faire.catalogs.taxonomy

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.taxonomy_predictor.ProductTaxonomyTypePredictionJob
import com.faire.catalogs.taxonomy.backfill.LlavaTaxonomyReplayS3Backfill
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.env.Env.Companion.STAGING2
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class LlavaTaxonomyReplayS3BackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var env: FakeEnv

    @Inject
    private lateinit var s3Client: S3Client

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Test
    fun `publishes a prediction job that never overrides the existing taxonomy type`() {
        val productToken = createProduct()

        runBackfill("${productToken.id},extra column")

        val job = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>().single()
        assertThat(job.productToken).isEqualTo(productToken)
        assertThat(job.overrideExistingTaxonomyType).isFalse()
        assertThat(job.source.createdBy).isEqualTo(Product.CreatedBy.BRAND)
        assertThat(job.source.createdWith).isEqualTo(Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS)
        assertThat(job.source.createdByUserToken).isNull()
    }

    @Test
    fun `dry run does not publish jobs`() {
        val productToken = createProduct()

        runBackfill(productToken.id, dryRun = true)

        assertThat(jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()).isEmpty()
    }

    @Test
    fun `skips the header and invalid tokens`() {
        val productToken = createProduct()

        runBackfill("product_token,reason\nnot-a-token\n${productToken.id}")

        val jobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(jobs.map { it.productToken }).containsExactly(productToken)
    }

    @Test
    fun `publishes a job for each of multiple tokens`() {
        val first = createProduct()
        val second = createProduct()

        runBackfill("${first.id}\n${second.id}")

        val jobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(jobs.map { it.productToken }).containsExactlyInAnyOrder(first, second)
    }

    @Test
    fun `publishes jobs for products in any non-deleted lifecycle state`() {
        val published = createProduct()
        val unpublished = createProduct(Product.LifecycleState.UNPUBLISHED)

        runBackfill("${published.id}\n${unpublished.id}")

        val jobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(jobs.map { it.productToken }).containsExactlyInAnyOrder(published, unpublished)
    }

    @Test
    fun `skips non-existent and soft deleted products`() {
        val published = createProduct()
        val softDeleted = createProduct(Product.LifecycleState.SOFT_DELETED)
        val nonExistent = "p_zzzzzzzzzzz".toToken<PRODUCT>()

        runBackfill("${nonExistent.id}\n${softDeleted.id}\n${published.id}")

        val jobs = jobPublisher.takePublishedJobs<ProductTaxonomyTypePredictionJob>()
        assertThat(jobs.map { it.productToken }).containsExactly(published)
    }

    private fun createProduct(
        lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED,
    ): Token<PRODUCT> {
        val brand = brandBuilderProvider.get().build()
        val product = productBuilderProvider.get()
            .setLifecycleState(lifecycleState)
            .build(brand)
        return product.token!!.toToken()
    }

    private fun runBackfill(content: String, dryRun: Boolean = false) {
        env.of(STAGING2) {
            s3Client.put(
                bucketName = S3Buckets.getTempEngineeringBucket(env),
                fileName = LlavaTaxonomyReplayS3Backfill.FILE_NAME,
                content = content,
            )
            backfila.runBackfill<LlavaTaxonomyReplayS3Backfill>(dryRun = dryRun)
        }
    }
}
