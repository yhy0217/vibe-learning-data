package com.faire.catalogs.product_listing_quality

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.replicated.entities.DbCatalogImage.Companion.asServiceEntity
import com.faire.catalogs.product_listing_quality.jobs.MarkHeroImageSuggestionStaleJob
import com.faire.catalogs.product_listing_quality.jobs.ProcessNewHeroImageSuggestionJob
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
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.STALE
import com.faire.proto.data.Image
import com.faire.proto.data.Product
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
internal class MarkHeroImageSuggestionStaleJobHandlerTest {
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
    private lateinit var processNewHeroImageSuggestionJobHandler: ProcessNewHeroImageSuggestionJobHandler

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var heroImageToken: Token<IMAGE>
    private lateinit var productImage1Token: Token<IMAGE>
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

        // Get the actual image tokens that were created
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            heroImageToken = dbProduct.images.first { it.type == Image.Type.HERO }.token
            productImage1Token = dbProduct.images.first { it.url == "http://test.test/product1.jpg" }.token
            productImage2Token = dbProduct.images.first { it.url == "http://test.test/product2.jpg" }.token
        }

        jobPublisher.clearJobs<MarkHeroImageSuggestionStaleJob>()
    }

    private fun createActiveSuggestion(
        suggestedImageToken: Token<IMAGE>,
        currentImageToken: Token<IMAGE>,
    ) {
        // Use the job handler to create a suggestion (it handles replicated entity writes properly)
        processNewHeroImageSuggestionJobHandler.handle(
            ProcessNewHeroImageSuggestionJob(
                productToken = productToken.id,
                currentHeroImageToken = currentImageToken.id,
                suggestedHeroImageToken = suggestedImageToken.id,
                modelVersion = ModelVersion.V3,
                shouldAutoApplySuggestion = false, // Don't auto-apply, we just want to create the suggestion
            ),
        )
    }

    @Test
    @RunJobs
    fun `suggestion marked stale when suggested image is deleted`() {
        // Create an active suggestion
        createActiveSuggestion(
            suggestedImageToken = productImage1Token,
            currentImageToken = heroImageToken,
        )

        // Verify suggestion is active
        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(session, productToken).single()
            assertThat(suggestion.state).isEqualTo(ACTIVE)
        }

        // Simulate that the suggested image was deleted from the product by directly removing it
        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val imageToRemove = dbProduct.images.first { it.token == productImage1Token }
            dbProduct.images.remove(imageToRemove)
        }

        // Publish the job to mark stale
        jobPublisher.publish(MarkHeroImageSuggestionStaleJob(productToken = productToken.id))
        jobPublisher.processJobsOfType<MarkHeroImageSuggestionStaleJob>()

        // Verify suggestion is now stale
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)
            assertThat(suggestions.first().state).isEqualTo(STALE)
        }
    }

    @Test
    @RunJobs
    fun `suggestion marked stale when hero image changes`() {
        // Create an active suggestion
        createActiveSuggestion(
            suggestedImageToken = productImage1Token,
            currentImageToken = heroImageToken,
        )

        // Verify suggestion is active
        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(session, productToken).single()
            assertThat(suggestion.state).isEqualTo(ACTIVE)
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
        jobPublisher.publish(MarkHeroImageSuggestionStaleJob(productToken = productToken.id))
        jobPublisher.processJobsOfType<MarkHeroImageSuggestionStaleJob>()

        // Verify suggestion is now stale
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)
            assertThat(suggestions.first().state).isEqualTo(STALE)
        }
    }

    @Test
    @RunJobs
    fun `suggestion remains active when images unchanged`() {
        // Create an active suggestion
        createActiveSuggestion(
            suggestedImageToken = productImage1Token,
            currentImageToken = heroImageToken,
        )

        // Verify suggestion is active
        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(session, productToken).single()
            assertThat(suggestion.state).isEqualTo(ACTIVE)
        }

        // Publish the job without changing anything
        jobPublisher.publish(MarkHeroImageSuggestionStaleJob(productToken = productToken.id))
        jobPublisher.processJobsOfType<MarkHeroImageSuggestionStaleJob>()

        // Verify suggestion is still active (hero and suggested images unchanged)
        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(session, productToken).single()
            assertThat(suggestion.state).isEqualTo(ACTIVE)
        }
    }

    @Test
    @RunJobs
    fun `job skipped when no active suggestion exists`() {
        // Verify no suggestions exist
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).isEmpty()
        }

        // Publish the job (should skip gracefully)
        jobPublisher.publish(MarkHeroImageSuggestionStaleJob(productToken = productToken.id))
        jobPublisher.processJobsOfType<MarkHeroImageSuggestionStaleJob>()

        // Verify still no suggestions (no error thrown)
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).isEmpty()
        }
    }
}
