package com.faire.catalogs.product_listing_quality

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage.Companion.asServiceEntity
import com.faire.catalogs.product_listing_quality.jobs.MarkAutoCropRecommendationStaleJob
import com.faire.catalogs.product_listing_quality.service.MigratingProductListingQualityRecommendationCreator
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class MarkAutoCropRecommendationStaleJobHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var recommendationCreator: MigratingProductListingQualityRecommendationCreator

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var heroImageToken: Token<IMAGE>
    private lateinit var productImage2Token: Token<IMAGE>

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()

        val heroImage = Image(
            width = 1024,
            height = 768,
            tags = listOf("hero"),
            type = Image.Type.HERO,
            sequence = 1,
            url = "http://test.test/hero.jpg",
        )

        val productImage1 = Image(
            width = 1024,
            height = 768,
            tags = listOf("product"),
            type = Image.Type.PRODUCT,
            sequence = 2,
            url = "http://test.test/product1.jpg",
        )

        val productImage2 = Image(
            width = 1024,
            height = 768,
            tags = listOf("product"),
            type = Image.Type.PRODUCT,
            sequence = 3,
            url = "http://test.test/product2.jpg",
        )

        product = productBuilderProvider.get()
            .setImages(listOf(heroImage, productImage1, productImage2))
            .build(brand)

        productToken = product.token!!.toToken()
        heroImageToken = product.images.first { it.type == Image.Type.HERO }.token!!.toToken()
        productImage2Token = product.images.first { it.url == "http://test.test/product2.jpg" }.token!!.toToken()

        jobPublisher.clearJobs<MarkAutoCropRecommendationStaleJob>()
    }

    @Test
    @RunJobs
    fun `recommendation marked stale when hero image changes`() {
        // Create an active auto-crop recommendation
        createActiveAutoCropRecommendation(
            recommendedImageToken = heroImageToken,
            replacedImageToken = heroImageToken,
        )

        // Verify recommendation is NEW
        transactor.callPrimaryReadOnly { session ->
            val recommendations = ProductListingQualityRecommendationQueries
                .findExistingInProgressHeroImageRecommendations(session, productToken)
            assertThat(recommendations).hasSize(1)
            assertThat(recommendations.first().state).isEqualTo(ProductListingQualityRecommendationState.NEW)
        }

        // Simulate hero image change by updating the image types
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            // Make the original hero a product image
            val originalHero = dbProduct.images.first { it.token == heroImageToken }.asServiceEntity()
            originalHero.setType(Image.Type.PRODUCT)
            originalHero.sequence = 10

            // Make productImage2 the new hero
            val newHero = dbProduct.images.first { it.token == productImage2Token }.asServiceEntity()
            newHero.setType(Image.Type.HERO)
            newHero.sequence = 1
        }

        // Publish the job to mark stale
        jobPublisher.publish(MarkAutoCropRecommendationStaleJob(productToken = productToken))

        // Verify recommendation is now stale (no longer in-progress)
        transactor.callPrimaryReadOnly { session ->
            val inProgressRecommendations = ProductListingQualityRecommendationQueries
                .findExistingInProgressHeroImageRecommendations(session, productToken)
            assertThat(inProgressRecommendations).isEmpty()

            // Verify there's a stale recommendation
            val staleTypes = ProductListingQualityRecommendationQueries
                .findAllRecommendationTypesByProductToken(session, productToken, ProductListingQualityRecommendationState.STALE)
            assertThat(staleTypes).contains(ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP)
        }
    }

    @Test
    @RunJobs
    fun `recommendation remains NEW when hero image unchanged`() {
        // Create an active auto-crop recommendation
        createActiveAutoCropRecommendation(
            recommendedImageToken = heroImageToken,
            replacedImageToken = heroImageToken,
        )

        // Verify recommendation is NEW
        transactor.callPrimaryReadOnly { session ->
            val recommendations = ProductListingQualityRecommendationQueries
                .findExistingInProgressHeroImageRecommendations(session, productToken)
            assertThat(recommendations).hasSize(1)
            assertThat(recommendations.first().state).isEqualTo(ProductListingQualityRecommendationState.NEW)
        }

        // Publish the job without changing anything
        jobPublisher.publish(MarkAutoCropRecommendationStaleJob(productToken = productToken))

        // Verify recommendation is still NEW (hero image unchanged)
        transactor.callPrimaryReadOnly { session ->
            val recommendations = ProductListingQualityRecommendationQueries
                .findExistingInProgressHeroImageRecommendations(session, productToken)
            assertThat(recommendations).hasSize(1)
            assertThat(recommendations.first().state).isEqualTo(ProductListingQualityRecommendationState.NEW)
        }
    }

    @Test
    @RunJobs
    fun `job skipped when no active recommendation exists`() {
        // Verify no recommendations exist
        transactor.callPrimaryReadOnly { session ->
            val recommendations = ProductListingQualityRecommendationQueries
                .findExistingInProgressHeroImageRecommendations(session, productToken)
            assertThat(recommendations).isEmpty()
        }

        // Publish the job (should skip gracefully)
        jobPublisher.publish(MarkAutoCropRecommendationStaleJob(productToken = productToken))

        // Verify still no recommendations (no error thrown)
        transactor.callPrimaryReadOnly { session ->
            val recommendations = ProductListingQualityRecommendationQueries
                .findExistingInProgressHeroImageRecommendations(session, productToken)
            assertThat(recommendations).isEmpty()
        }
    }

    private fun createActiveAutoCropRecommendation(
        recommendedImageToken: Token<IMAGE>,
        replacedImageToken: Token<IMAGE>,
    ) {
        recommendationCreator.createForHeroImage(
            productToken = productToken,
            recommendedHeroImageToken = recommendedImageToken,
            replacedHeroImageToken = replacedImageToken,
            recommendationType = ProductListingQualityRecommendation.Type.HERO_IMAGE_AUTO_CROP,
            creationSource = ProductListingQualityRecommendationCreationSource.REAL_TIME,
            state = ProductListingQualityRecommendationState.NEW,
            modelVersion = ModelVersion.V5,
        )
    }
}
