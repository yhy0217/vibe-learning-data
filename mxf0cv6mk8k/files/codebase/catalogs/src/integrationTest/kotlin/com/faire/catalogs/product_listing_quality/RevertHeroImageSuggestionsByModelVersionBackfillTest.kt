package com.faire.catalogs.product_listing_quality

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.CatalogsImageFactory
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.backfill.RevertHeroImageSuggestionsByModelVersionBackfill
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUpdater
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.FastlyImageParams
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.APPLIED
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.REVERTED
import com.faire.product_listing_quality.ProductListingQualitySuggestedHeroImageTag
import com.faire.product_listing_quality.auto_crop.data.AutoCropTag
import com.faire.product_listing_quality.isCropTag
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendationHeroImageReview.AutoCropType
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class RevertHeroImageSuggestionsByModelVersionBackfillTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var catalogsImageFactory: CatalogsImageFactory

    @Inject
    private lateinit var imageUpdater: ImageUpdater

    @Inject
    private lateinit var heroImageSuggestionsManager: HeroImageSuggestionsManager

    private lateinit var brand: BrandEvent
    private lateinit var product: Product
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var heroImageToken: Token<IMAGE>
    private lateinit var productImage1Token: Token<IMAGE>
    private lateinit var productImage2Token: Token<IMAGE>
    private lateinit var brandUser: BrandUserTester

    private val fastlyImageParams = mapOf(
        FastlyImageParams.Type.FASTLY_1X1 to FastlyImageParams(
            preCrop = "776,776,x0,y0",
            canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
            bgColor = "FFFFFF",
        ).withModelVersion(
            ModelVersion.FOCUS_V2,
        ),
    )

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        product = productBuilderProvider.get().build(brand)
        productToken = product.token!!.toToken()
        brandUser = brandUserTesterFactory.signUp(brand)

        val imagesToCreate = listOf(
            Image(
                width = 1024,
                height = 768,
                tags = listOf("hero"),
                type = Image.Type.HERO,
                sequence = 1,
                url = "http://test.test/hero.jpg",
            ),
            Image(
                width = 1024,
                height = 768,
                tags = listOf("product"),
                type = Image.Type.PRODUCT,
                sequence = 2,
                url = "http://test.test/product1.jpg",
            ),
            Image(
                width = 1024,
                height = 768,
                tags = listOf("product"),
                type = Image.Type.PRODUCT,
                sequence = 3,
                url = "http://test.test/product2.jpg",
            ),
        )

        val images = catalogsImageFactory.createImages(
            images = imagesToCreate,
            ownerUserToken = brandUser.getOwnerToken(),
        )

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            imageUpdater.updateInSession(
                session,
                dbProduct,
                images,
                brandUser.getOwnerToken(),
            )
        }

        heroImageToken = images[0].token!!.toToken()
        productImage1Token = images[1].token!!.toToken()
        productImage2Token = images[2].token!!.toToken()
    }

    @Test
    fun `backfill reverts SWAP type ACTIVE suggestions with matching model version`() {
        // Given: Create an ACTIVE SWAP suggestion with HIS_V5_BAD
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        // When: Run backfill for HIS_V5_BAD
        backfila.runBackfill<RevertHeroImageSuggestionsByModelVersionBackfill, RevertHeroImageSuggestionsByModelVersionBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByModelVersionBackfill.Params(
                modelVersion = "HIS_V5_BAD",
            ),
        )

        // Then: Suggestion is marked as REVERTED and tag is removed
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            val suggestion = suggestions.first()
            assertThat(suggestion.state).isEqualTo(REVERTED)

            val suggestedImage = ImageQueries.findByToken(session, productImage1Token)
            val suggestionTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(ModelVersion.HIS_V5_BAD)
            assertThat(suggestedImage.tags).doesNotContain(suggestionTag)
        }
    }

    @Test
    fun `backfill reverts CROP type ACTIVE suggestions`() {
        // Given: Create an ACTIVE CROP suggestion with FOCUS_V1
        val cropSuggestions = mapOf(
            AutoCropType.AUTO_CROP_1_1 to AutoCropTag(x = 0, y = 0, width = 100, height = 100),
        )
        heroImageSuggestionsManager.createCropSuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.V4,
            cropSuggestions = cropSuggestions,
            shouldAutoApplySuggestion = false,
        )

        // When: Run backfill for FOCUS_V1
        backfila.runBackfill<RevertHeroImageSuggestionsByModelVersionBackfill, RevertHeroImageSuggestionsByModelVersionBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByModelVersionBackfill.Params(
                modelVersion = "V4",
            ),
        )

        // Then: Suggestion is marked as REVERTED and crop tags are removed
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            val suggestion = suggestions.first()
            assertThat(suggestion.state).isEqualTo(REVERTED)

            val image = ImageQueries.findByToken(session, heroImageToken)
            assertThat(image.tags).noneMatch { it.isCropTag(ModelVersion.V4) }
        }
    }

    @Test
    fun `backfill reverts fastly CROP type ACTIVE suggestions`() {
        // Given: Create an ACTIVE CROP suggestion with FOCUS_V2
        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = fastlyImageParams,
            shouldAutoApplySuggestion = false,
        )

        // When: Run backfill for FOCUS_V2
        backfila.runBackfill<RevertHeroImageSuggestionsByModelVersionBackfill, RevertHeroImageSuggestionsByModelVersionBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByModelVersionBackfill.Params(
                modelVersion = "FOCUS_V2",
            ),
        )

        // Then: Suggestion is marked as REVERTED and crop tags are removed
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            val suggestion = suggestions.first()
            assertThat(suggestion.state).isEqualTo(REVERTED)

            val image = ImageQueries.findByToken(session, heroImageToken)
            assertThat(image.tags).noneMatch { it.isCropTag(ModelVersion.FOCUS_V2) }
        }
    }

    @Test
    fun `backfill skips suggestions with non-matching model versions`() {
        // Given: Create suggestions with different model versions
        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = fastlyImageParams,
            shouldAutoApplySuggestion = false,
        )

        // Create a second product with images
        val product2 = productBuilderProvider.get().build(brand)
        val product2Token = product2.token!!.toToken<PRODUCT>()

        val images2ToCreate = listOf(
            Image(
                width = 1024,
                height = 768,
                tags = listOf("hero"),
                type = Image.Type.HERO,
                sequence = 1,
                url = "http://test.test/hero2.jpg",
            ),
            Image(
                width = 1024,
                height = 768,
                tags = listOf("product"),
                type = Image.Type.PRODUCT,
                sequence = 2,
                url = "http://test.test/product2-1.jpg",
            ),
        )

        val images2 = catalogsImageFactory.createImages(
            images = images2ToCreate,
            ownerUserToken = brandUser.getOwnerToken(),
        )

        transactor.callPrimary { session ->
            val dbProduct2 = ProductQueries.findByToken(session, product2Token)
            imageUpdater.updateInSession(
                session,
                dbProduct2,
                images2,
                brandUser.getOwnerToken(),
            )
        }

        val product2HeroImageToken = images2[0].token!!.toToken<IMAGE>()
        val product2Image1Token = images2[1].token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.create(
            productToken = product2Token,
            currentHeroImageToken = product2HeroImageToken,
            suggestedImageToken = product2Image1Token,
            modelVersion = ModelVersion.V5,
            shouldAutoApplySuggestion = false,
        )

        // When: Run backfill only for FOCUS_V2
        backfila.runBackfill<RevertHeroImageSuggestionsByModelVersionBackfill, RevertHeroImageSuggestionsByModelVersionBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByModelVersionBackfill.Params(
                modelVersion = "FOCUS_V2",
            ),
        )

        // Then: Only FOCUS_V2 suggestion is reverted
        transactor.callPrimaryReadOnly { session ->
            val suggestions1 = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            val suggestions2 = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, product2Token)
            assertThat(suggestions1.first().state).isEqualTo(REVERTED)
            assertThat(suggestions2.first().state).isEqualTo(ACTIVE) // Still ACTIVE
        }
    }

    @Test
    fun `backfill skips APPLIED suggestions`() {
        // Given: Create an APPLIED suggestion
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.V4,
            shouldAutoApplySuggestion = true,
        )

        // When: Run backfill
        backfila.runBackfill<RevertHeroImageSuggestionsByModelVersionBackfill, RevertHeroImageSuggestionsByModelVersionBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByModelVersionBackfill.Params(
                modelVersion = "V4",
            ),
        )

        // Then: Suggestion remains APPLIED (not processed)
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions.first().state).isEqualTo(APPLIED)
        }
    }

    @Test
    fun `dry run does not modify suggestions or tags`() {
        // Given: Create an ACTIVE SWAP suggestion
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.FOCUS_V2,
            shouldAutoApplySuggestion = false,
        )

        // When: Run backfill in dry-run mode
        backfila.runBackfill<RevertHeroImageSuggestionsByModelVersionBackfill, RevertHeroImageSuggestionsByModelVersionBackfill.Params>(
            dryRun = true,
            params = RevertHeroImageSuggestionsByModelVersionBackfill.Params(
                modelVersion = "FOCUS_V2",
            ),
        )

        // Then: Suggestion and tags remain unchanged
        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions.first().state).isEqualTo(ACTIVE) // Still ACTIVE

            val suggestedImage = ImageQueries.findByToken(session, productImage1Token)
            val suggestionTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(ModelVersion.FOCUS_V2)
            assertThat(suggestedImage.tags).contains(suggestionTag) // Tag still present
        }
    }
}
