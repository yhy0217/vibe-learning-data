package com.faire.catalogs.product_listing_quality.real_time_recommendation

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.product_listing_quality.backfill.DescriptionRecommendationBackfill
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.jobqueue.TestJobPublisher
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product.LifecycleState
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DescriptionRecommendationBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: Clock

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        jobPublisher.clearJobs<DescriptionRecommendationJob>()
    }

    @Test
    fun `publishes jobs for published products within time range`() {
        val publishedAfter = clock.currentDateTime().minusDays(1).toString()
        val productToken = createPublishedProduct(brand)
        jobPublisher.clearJobs<DescriptionRecommendationJob>()

        backfila.runBackfill<DescriptionRecommendationBackfill, DescriptionRecommendationBackfill.Params>(
            dryRun = false,
            params = DescriptionRecommendationBackfill.Params(
                brandToken = brand.token.id,
                publishedAfter = publishedAfter,
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<DescriptionRecommendationJob>()
        assertThat(publishedJobs).hasSize(1)
        assertThat(publishedJobs.single().productToken).isEqualTo(productToken)
    }

    @Test
    fun `does not publish jobs for products outside time range`() {
        createPublishedProduct(brand)
        jobPublisher.clearJobs<DescriptionRecommendationJob>()

        val publishedAfter = clock.currentDateTime().plusDays(1).toString()
        val publishedBefore = clock.currentDateTime().plusDays(2).toString()

        backfila.runBackfill<DescriptionRecommendationBackfill, DescriptionRecommendationBackfill.Params>(
            dryRun = false,
            params = DescriptionRecommendationBackfill.Params(
                brandToken = brand.token.id,
                publishedAfter = publishedAfter,
                publishedBefore = publishedBefore,
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<DescriptionRecommendationJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `does not publish jobs for unpublished products`() {
        val publishedAfter = clock.currentDateTime().minusDays(1).toString()

        productBuilderProvider.get()
            .setLifecycleState(LifecycleState.DRAFT)
            .build(brand)
        jobPublisher.clearJobs<DescriptionRecommendationJob>()

        backfila.runBackfill<DescriptionRecommendationBackfill, DescriptionRecommendationBackfill.Params>(
            dryRun = false,
            params = DescriptionRecommendationBackfill.Params(
                brandToken = brand.token.id,
                publishedAfter = publishedAfter,
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<DescriptionRecommendationJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `filters by brand token`() {
        val publishedAfter = clock.currentDateTime().minusDays(1).toString()
        val otherBrand = brandBuilderProvider.get().build()

        createPublishedProduct(brand)
        createPublishedProduct(otherBrand)
        jobPublisher.clearJobs<DescriptionRecommendationJob>()

        backfila.runBackfill<DescriptionRecommendationBackfill, DescriptionRecommendationBackfill.Params>(
            dryRun = false,
            params = DescriptionRecommendationBackfill.Params(
                brandToken = brand.token.id,
                publishedAfter = publishedAfter,
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<DescriptionRecommendationJob>()
        assertThat(publishedJobs).hasSize(1)
    }

    @Test
    fun `dry run does not publish jobs`() {
        val publishedAfter = clock.currentDateTime().minusDays(1).toString()
        createPublishedProduct(brand)
        jobPublisher.clearJobs<DescriptionRecommendationJob>()

        backfila.runBackfill<DescriptionRecommendationBackfill, DescriptionRecommendationBackfill.Params>(
            dryRun = true,
            params = DescriptionRecommendationBackfill.Params(
                brandToken = brand.token.id,
                publishedAfter = publishedAfter,
            ),
        )

        val publishedJobs = jobPublisher.takePublishedJobs<DescriptionRecommendationJob>()
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `validates publishedAfter is before publishedBefore`() {
        val publishedAfter = clock.currentDateTime().plusDays(1).toString()
        val publishedBefore = clock.currentDateTime().minusDays(1).toString()

        assertThatThrownBy {
            backfila.runBackfill<DescriptionRecommendationBackfill, DescriptionRecommendationBackfill.Params>(
                dryRun = false,
                params = DescriptionRecommendationBackfill.Params(
                    brandToken = brand.token.id,
                    publishedAfter = publishedAfter,
                    publishedBefore = publishedBefore,
                ),
            )
        }.isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("publishedAfter must be before publishedBefore")
    }

    private fun createPublishedProduct(brand: BrandEvent): Token<PRODUCT> {
        val product = productBuilderProvider.get()
            .setLifecycleState(LifecycleState.PUBLISHED)
            .build(brand)
        return product.token!!.toToken()
    }
}
