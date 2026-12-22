package com.faire.catalogs.product_listing_quality

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.CatalogsImageFactory
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUpdater
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.FastlyImageParams
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType.CROP
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@MiskTest(startService = true)
internal class FastlyTransformationSuggestionHandlerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsImageFactory: CatalogsImageFactory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var imageUpdater: ImageUpdater

    @Inject
    private lateinit var handler: FastlyTransformationSuggestionHandler

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var heroImage: Image

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
        val brandUser = brandUserTesterFactory.signUp(brand)

        val imagesToCreate = listOf(
            Image(
                width = 1024,
                height = 768,
                tags = listOf("hero"),
                type = Image.Type.HERO,
                sequence = 1,
                url = "http://test.test/hero.jpg",
            ),
        )

        val images = catalogsImageFactory.createImages(
            images = imagesToCreate,
            ownerUserToken = brandUser.getOwnerToken(),
        )

        product = productBuilderProvider.get()
            .build(brand)

        productToken = product.token!!.toToken()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            imageUpdater.updateInSession(session, dbProduct, images, brandUser.getOwnerToken())
        }

        heroImage = images.first()
    }

    @Test
    fun `successfully creates fastly transformation suggestion`() {
        // Given
        val job = FastlyTransformationSuggestionJob(
            productToken = productToken.id,
            imageToken = heroImage.token!!,
            modelVersion = ModelVersion.V3,
            shouldAutoApplySuggestion = false,
            params1x1 = FastlyImageParams("120,120,10p,10p", "1:1", "FFFFFF", "FOCUS_V2"),
            params3x4 = FastlyImageParams("120,160,10p,20p", "3:4", "FFFFFF", "FOCUS_V2"),
        )

        // When
        val result = handler.handle(job)

        // Then
        assertThat(result).isEqualTo(JobRun.done("Fastly transformation suggestion created successfully."))

        // Verify suggestion was created
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)

            val suggestion = suggestions.first()
            assertThat(suggestion.productToken).isEqualTo(productToken)
            assertThat(suggestion.suggestedImageToken).isEqualTo(heroImage.token!!.toToken<IMAGE>())
            assertThat(suggestion.currentImageToken).isEqualTo(heroImage.token!!.toToken<IMAGE>())
            assertThat(suggestion.modelVersion).isEqualTo(ModelVersion.V3)
            assertThat(suggestion.type).isEqualTo(CROP)
            assertThat(suggestion.state).isEqualTo(ACTIVE)
        }

        // Verify fastly tags were added to image
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val image = dbProduct.images.first { it.token == heroImage.token!!.toToken<IMAGE>() }

            val fastlyTags = image.tags.filter { it.startsWith("xp_fastly_") }
            assertThat(fastlyTags).hasSize(2)
            assertThat(image.tags).anyMatch { it.startsWith("xp_fastly_1x1") }
            assertThat(image.tags).anyMatch { it.startsWith("xp_fastly_3x4") }
        }
    }

    @Test
    fun `skips when hero image has changed`() {
        // Given - create a different image as hero
        val brandUser = brandUserTesterFactory.signUp(brand)
        val newHeroImage = catalogsImageFactory.createImages(
            images = listOf(
                Image(
                    width = 1024,
                    height = 768,
                    tags = listOf("new_hero"),
                    type = Image.Type.HERO,
                    sequence = 1,
                    url = "http://test.test/new_hero.jpg",
                ),
            ),
            ownerUserToken = brandUser.getOwnerToken(),
        ).first()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            imageUpdater.updateInSession(session, dbProduct, listOf(newHeroImage), brandUser.getOwnerToken())
        }

        val job = FastlyTransformationSuggestionJob(
            productToken = productToken.id,
            imageToken = heroImage.token!!, // Old hero image
            modelVersion = ModelVersion.V3,
            shouldAutoApplySuggestion = false,
            params1x1 = FastlyImageParams("120,120,10p,10p", "1:1", "FFFFFF", "FOCUS_V2"),
            params3x4 = FastlyImageParams("120,160,10p,20p", "3:4", "FFFFFF", "FOCUS_V2"),
        )

        // When
        val result = handler.handle(job)

        // Then
        assertThat(result.state).isEqualTo(RunState.SKIPPED)
        assertThat(result.message).contains("Skipping")

        // Verify no suggestion was created
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).isEmpty()
        }
    }

    @Test
    fun `updates existing suggestion with new fastly params`() {
        // Given - create initial suggestion
        val initialJob = FastlyTransformationSuggestionJob(
            productToken = productToken.id,
            imageToken = heroImage.token!!,
            modelVersion = ModelVersion.V3,
            shouldAutoApplySuggestion = false,
            params1x1 = FastlyImageParams("120,120,10p,10p", "1:1", "FFFFFF", "FOCUS_V2"),
            params3x4 = FastlyImageParams("120,160,10p,20p", "3:4", "FFFFFF", "FOCUS_V2"),
        )
        handler.handle(initialJob)

        // When - create new suggestion with different params
        val updatedJob = FastlyTransformationSuggestionJob(
            productToken = productToken.id,
            imageToken = heroImage.token!!,
            modelVersion = ModelVersion.V3,
            shouldAutoApplySuggestion = false,
            params1x1 = FastlyImageParams("240,240,20p,20p", "1:1", "000000", "FOCUS_V2"),
            params3x4 = FastlyImageParams("240,320,20p,30p", "3:4", "000000", "FOCUS_V2"),
        )
        val result = handler.handle(updatedJob)

        // Then
        assertThat(result).isEqualTo(JobRun.done("Fastly transformation suggestion created successfully."))

        // Verify fastly tags were updated
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            val image = dbProduct.images.first { it.token == heroImage.token!!.toToken<IMAGE>() }

            // Verify new params are present
            assertThat(image.tags).anyMatch { it.contains("240,240,20p,20p") }
            assertThat(image.tags).anyMatch { it.contains("240,320,20p,30p") }
        }
    }
}
