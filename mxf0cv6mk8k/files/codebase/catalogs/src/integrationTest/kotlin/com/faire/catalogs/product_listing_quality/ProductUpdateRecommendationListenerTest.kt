package com.faire.catalogs.product_listing_quality

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.CatalogsCRUDApiHelper
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.product_listing_quality.queries.ProductListingQualityRecommendationQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.jobs.ProcessNewHeroImageSuggestionJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.DescriptionRecommendationJob
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_LISTING_QUALITY_RECOMMENDATION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.product_listing_quality.ProductListingQualityRecommendationState
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.TaxonomyType
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

private const val ORIGINAL_DESCRIPTION = "Original product description"
private const val FORMATTED_DESCRIPTION = "Beautifully formatted product description"

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class ProductUpdateRecommendationListenerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsCRUDApiHelper: CatalogsCRUDApiHelper

    @Inject
    private lateinit var processNewHeroImageSuggestionJobHandler: ProcessNewHeroImageSuggestionJobHandler

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var categoryTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Nested
    inner class ImageRecommendation {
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
                assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            }

            // Remove the suggested image from the product (keep only hero image and one product image)
            val updatedImages = product.images.filter { it.url != "http://test.test/product1.jpg" }
            catalogsCRUDApiHelper.updateProduct(product.toBrandProductUpdate().copy(images = updatedImages))

            // Verify suggestion is now stale
            transactor.callPrimaryReadOnly { session ->
                val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
                assertThat(suggestions).hasSize(1)
                assertThat(suggestions.first().state).isEqualTo(ListingQualityHeroImageSuggestionState.STALE)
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
                assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            }

            // Change the hero image by removing the original hero and making productImage2 the new hero
            // This simulates the brand deleting their hero image and setting a new one
            val updatedImages = product.images
                .filter { it.url != "http://test.test/hero.jpg" } // Remove original hero
                .map { image ->
                    if (image.url == "http://test.test/product2.jpg") {
                        image.copy(type = Image.Type.HERO, sequence = 1) // Make product2 the new hero
                    } else {
                        image
                    }
                }
            catalogsCRUDApiHelper.updateProduct(product.toBrandProductUpdate().copy(images = updatedImages))

            // Verify suggestion is now stale
            transactor.callPrimaryReadOnly { session ->
                val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
                assertThat(suggestions).hasSize(1)
                assertThat(suggestions.first().state).isEqualTo(ListingQualityHeroImageSuggestionState.STALE)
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
                assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            }

            // Update product description (not images)
            catalogsCRUDApiHelper.updateProduct(
                product.toBrandProductUpdate().copy(description = "Updated description"),
            )

            // Verify suggestion is still active (hero and suggested images unchanged)
            transactor.callPrimaryReadOnly { session ->
                val suggestion = ListingQualityHeroImageSuggestionQueries.findActiveByProductToken(session, productToken).single()
                assertThat(suggestion.state).isEqualTo(ListingQualityHeroImageSuggestionState.ACTIVE)
            }
        }

        @Test
        @RunJobs
        fun `no action when no active suggestion exists`() {
            // Verify no suggestions exist
            transactor.callPrimaryReadOnly { session ->
                val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
                assertThat(suggestions).isEmpty()
            }

            // Update images (remove one)
            val updatedImages = product.images.filter { it.url != "http://test.test/product2.jpg" }
            catalogsCRUDApiHelper.updateProduct(product.toBrandProductUpdate().copy(images = updatedImages))

            // Verify still no suggestions (no error thrown)
            transactor.callPrimaryReadOnly { session ->
                val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
                assertThat(suggestions).isEmpty()
            }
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
    }

    @Nested
    inner class DescriptionRecommendation {
        private lateinit var brand: BrandEvent
        private lateinit var product: Product
        private lateinit var productToken: Token<PRODUCT>
        private lateinit var brandUserTester: BrandUserTester

        @BeforeEach
        fun setup() {
            brand = brandBuilderProvider.get().build()
            brandUserTester = brandUserTesterFactory.signUp(brand = brand)
            product = productBuilderProvider.get()
                .setDescription(ORIGINAL_DESCRIPTION)
                .build(brand)
            productToken = product.token!!.toToken()

            jobPublisher.clearJobs<ProcessDescriptionFormattingRecommendationJob>()
            jobPublisher.clearJobs<MarkDescriptionFormattingRecommendationStaleJob>()
        }

        @Test
        @RunJobs
        fun `recommendation marked stale when description changes`() {
            val recommendationToken = createRecommendation()

            // Verify recommendation is active
            transactor.callPrimaryReadOnly { session ->
                val recommendation = ProductListingQualityRecommendationQueries
                    .findByToken(session, recommendationToken)
                assertThat(recommendation.state).isEqualTo(ProductListingQualityRecommendationState.IS_EXPERIMENT)
            }

            brandUserTester.updateProduct(
                product.copy(description = "Updated description"),
            )

            // Verify recommendation is now stale
            transactor.callPrimaryReadOnly { session ->
                val recommendation = ProductListingQualityRecommendationQueries
                    .findByToken(session, recommendationToken)
                assertThat(recommendation.state).isEqualTo(ProductListingQualityRecommendationState.STALE)
            }
        }

        @Test
        @RunJobs
        fun `recommendation remains active when description unchanged`() {
            val recommendationToken = createRecommendation()

            // Verify recommendation is active
            transactor.callPrimaryReadOnly { session ->
                val recommendation = ProductListingQualityRecommendationQueries
                    .findByToken(session, recommendationToken)
                assertThat(recommendation.state).isEqualTo(ProductListingQualityRecommendationState.IS_EXPERIMENT)
            }

            // Update product name (not description)
            brandUserTester.updateProduct(
                product.copy(name = "Updated product name"),
            )

            // Verify recommendation is still active
            transactor.callPrimaryReadOnly { session ->
                val recommendation = ProductListingQualityRecommendationQueries
                    .findByToken(session, recommendationToken)
                assertThat(recommendation.state).isEqualTo(ProductListingQualityRecommendationState.IS_EXPERIMENT)
            }
        }

        private fun createRecommendation(): Token<PRODUCT_LISTING_QUALITY_RECOMMENDATION> {
            jobPublisher.publish(
                ProcessDescriptionFormattingRecommendationJob(
                    productToken = productToken.id,
                    formattedDescription = FORMATTED_DESCRIPTION,
                    originalDescription = ORIGINAL_DESCRIPTION,
                ),
            )
            return transactor.callPrimaryReadOnly { session ->
                ProductListingQualityRecommendationQueries
                    .findExistingIsExperimentDescriptionFormattingRecommendation(session, productToken)!!
                    .token
            }
        }
    }

    @Test
    fun `description job published when taxonomy type set on published product`() {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setLifecycleState(LifecycleState.PUBLISHED)
            .publishWithoutDefaultTaxonomyType()
            .build(brand)

        jobPublisher.clearJobs<DescriptionRecommendationJob>()

        catalogsCRUDApiHelper.updateProduct(
            product.toBrandProductUpdate().copy(
                taxonomyType = TaxonomyType(
                    token = categoryTestUtils.createTaxonomyTypeWithName("Test Type").id,
                ),
            ),
        )

        val descriptionJobs = jobPublisher.publishedJobs<DescriptionRecommendationJob>()
        assertThat(descriptionJobs).hasSize(1)
    }

    @Test
    fun `description job not published when taxonomy type set on non-published product`() {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setLifecycleState(LifecycleState.DRAFT)
            .build(brand)

        jobPublisher.clearJobs<DescriptionRecommendationJob>()

        catalogsCRUDApiHelper.updateProduct(
            product.toBrandProductUpdate().copy(
                taxonomyType = TaxonomyType(
                    token = categoryTestUtils.createTaxonomyTypeWithName("Test Type").id,
                ),
            ),
        )

        val descriptionJobs = jobPublisher.publishedJobs<DescriptionRecommendationJob>()
        assertThat(descriptionJobs).isEmpty()
    }

    @Test
    fun `description job not published when taxonomy type changes from non-null to different non-null`() {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setLifecycleState(LifecycleState.PUBLISHED)
            .build(brand)

        jobPublisher.clearJobs<DescriptionRecommendationJob>()

        catalogsCRUDApiHelper.updateProduct(
            product.toBrandProductUpdate().copy(
                taxonomyType = TaxonomyType(
                    token = categoryTestUtils.createTaxonomyTypeWithName("Different Type").id,
                ),
            ),
        )

        val descriptionJobs = jobPublisher.publishedJobs<DescriptionRecommendationJob>()
        assertThat(descriptionJobs).isEmpty()
    }

    private fun setupAndCreateProduct(): List<DescriptionRecommendationJob> {
        val brand = serviceEventFixture.createBrand()
        val product = productBuilderProvider.get()
            .setLifecycleState(LifecycleState.PUBLISHED)
            .publishWithoutDefaultTaxonomyType()
            .build(brand)

        jobPublisher.clearJobs<DescriptionRecommendationJob>()

        catalogsCRUDApiHelper.updateProduct(
            product.toBrandProductUpdate().copy(
                taxonomyType = TaxonomyType(
                    token = categoryTestUtils.createTaxonomyTypeWithName("Test Type").id,
                ),
            ),
        )

        return jobPublisher.publishedJobs<DescriptionRecommendationJob>()
    }
}
