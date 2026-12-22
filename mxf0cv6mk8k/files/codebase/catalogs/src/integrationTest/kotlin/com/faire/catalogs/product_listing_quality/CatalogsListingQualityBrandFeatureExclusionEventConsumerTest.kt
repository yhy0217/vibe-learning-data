package com.faire.catalogs.product_listing_quality

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityBrandFeatureExclusionQueries
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RemoveAutoCropsForBrandJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RevertFocusCropsForBrandJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RevertHeroImageSwapsForBrandJob
import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.proto.product_listing_quality.BrandFeatureExclusionState
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CatalogsListingQualityBrandFeatureExclusionEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Test
    fun `upserting brand feature exclusions replicate correctly`() {
        val brandToken = "b_123".toToken<TokenType.BRAND>()
        val featureType = BrandFeatureExclusionType.DESCRIPTION_RECOMMENDATIONS

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = featureType,
            state = BrandFeatureExclusionState.ACTIVE,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbEntry = ListingQualityBrandFeatureExclusionQueries.getOrNull(
                session,
                brandToken,
                featureType,
            )!!
            with(dbEntry) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.featureType).isEqualTo(featureType)
                assertThat(state).isEqualTo(BrandFeatureExclusionState.ACTIVE)
                assertThat(sourceVersion).isEqualTo(1L)
            }
        }

        serviceEventFixture.updateListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = featureType,
        ) { existingEvent ->
            existingEvent.copy(
                version = 2L,
                state = BrandFeatureExclusionState.INACTIVE,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbEntry = ListingQualityBrandFeatureExclusionQueries.getOrNull(
                session,
                brandToken,
                featureType,
            )!!
            with(dbEntry) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.featureType).isEqualTo(featureType)
                assertThat(state).isEqualTo(BrandFeatureExclusionState.INACTIVE)
                assertThat(sourceVersion).isEqualTo(2L)
            }
            // Since there's only one exclusion per (brand, feature) pair, we don't need to check for null
        }
    }

    @Test
    fun `publishes RemoveAutoCropsForBrandJob when auto crop exclusion is activated`() {
        val brandToken = "b_autocrop_test".toToken<TokenType.BRAND>()

        // Should publish job for REAL_TIME_AUTO_CROP_RECOMMENDATIONS
        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = BrandFeatureExclusionType.REAL_TIME_AUTO_CROP_RECOMMENDATIONS,
            state = BrandFeatureExclusionState.ACTIVE,
        )

        val jobs = jobPublisher.publishedJobs<RemoveAutoCropsForBrandJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.first().brandToken).isEqualTo(brandToken)
    }

    @Test
    fun `publishes RevertFocusCropsForBrandJob when focus auto crop exclusion is activated`() {
        val brandToken = "b_focus_crop_test".toToken<TokenType.BRAND>()

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = BrandFeatureExclusionType.FOCUS_AUTO_CROP,
            state = BrandFeatureExclusionState.ACTIVE,
        )

        val jobs = jobPublisher.publishedJobs<RevertFocusCropsForBrandJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.first().brandToken).isEqualTo(brandToken)
    }

    @Test
    fun `publishes RevertHeroImageSwapsForBrandJob when hero image swap exclusion is activated`() {
        val brandToken = "b_hero_image_swap_test".toToken<TokenType.BRAND>()

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = BrandFeatureExclusionType.HERO_IMAGE_SWAP,
            state = BrandFeatureExclusionState.ACTIVE,
        )

        val jobs = jobPublisher.publishedJobs<RevertHeroImageSwapsForBrandJob>()
        assertThat(jobs).hasSize(1)
        assertThat(jobs.first().brandToken).isEqualTo(brandToken)
    }

    @Test
    fun `does not publish RevertHeroImageSwapsForBrandJob for inactive exclusion`() {
        val brandToken = "b_hero_image_swap_inactive_test".toToken<TokenType.BRAND>()

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = BrandFeatureExclusionType.HERO_IMAGE_SWAP,
            state = BrandFeatureExclusionState.INACTIVE,
        )

        assertThat(jobPublisher.publishedJobs<RevertHeroImageSwapsForBrandJob>()).isEmpty()
    }

    @Test
    fun `does not publish RemoveAutoCropsForBrandJob for inactive exclusion`() {
        val brandToken = "b_inactive_test".toToken<TokenType.BRAND>()

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = BrandFeatureExclusionType.REAL_TIME_AUTO_CROP_RECOMMENDATIONS,
            state = BrandFeatureExclusionState.INACTIVE,
        )

        val jobs = jobPublisher.publishedJobs<RemoveAutoCropsForBrandJob>()
        assertThat(jobs).isEmpty()
    }

    @Test
    fun `does not publish RemoveAutoCropsForBrandJob for non-auto-crop feature types`() {
        val brandToken = "b_description_test".toToken<TokenType.BRAND>()

        serviceEventFixture.createListingQualityBrandFeatureExclusion(
            brandToken = brandToken,
            featureType = BrandFeatureExclusionType.DESCRIPTION_RECOMMENDATIONS,
            state = BrandFeatureExclusionState.ACTIVE,
        )

        val jobs = jobPublisher.publishedJobs<RemoveAutoCropsForBrandJob>()
        assertThat(jobs).isEmpty()
    }
}
