package com.faire.catalogs.product_listing_quality

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.CatalogsImageFactory
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ImageQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.backfill.RevertHeroImageSuggestionsByTaxonomyTypeBackfill
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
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
internal class RevertHeroImageSuggestionsByTaxonomyTypeBackfillTest {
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
    private lateinit var taxonomyTypeToken: Token<TAXONOMY_TYPE>
    private lateinit var heroImageToken: Token<IMAGE>
    private lateinit var productImage1Token: Token<IMAGE>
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
        taxonomyTypeToken = product.taxonomyType!!.token!!.toToken()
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
    }

    @Test
    fun `backfill reverts ACTIVE SWAP suggestion when taxonomy type matches`() {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        backfila.runBackfill<RevertHeroImageSuggestionsByTaxonomyTypeBackfill, RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params(
                modelVersion = "HIS_V5_BAD",
                taxonomyTypeTokens = taxonomyTypeToken.id,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).first()
            assertThat(suggestion.state).isEqualTo(REVERTED)

            val suggestedImage = ImageQueries.findByToken(session, productImage1Token)
            val suggestionTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(ModelVersion.HIS_V5_BAD)
            assertThat(suggestedImage.tags).doesNotContain(suggestionTag)
        }
    }

    @Test
    fun `backfill reverts APPLIED SWAP suggestion when taxonomy type matches`() {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.V4,
            shouldAutoApplySuggestion = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).first()
            assertThat(suggestion.state).isEqualTo(APPLIED)
        }

        backfila.runBackfill<RevertHeroImageSuggestionsByTaxonomyTypeBackfill, RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params(
                modelVersion = "V4",
                taxonomyTypeTokens = taxonomyTypeToken.id,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).first()
            assertThat(suggestion.state).isEqualTo(REVERTED)

            val suggestedImage = ImageQueries.findByToken(session, productImage1Token)
            val suggestionTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(ModelVersion.V4)
            assertThat(suggestedImage.tags).doesNotContain(suggestionTag)
        }
    }

    @Test
    fun `backfill reverts CROP suggestion and removes crop tags`() {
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

        backfila.runBackfill<RevertHeroImageSuggestionsByTaxonomyTypeBackfill, RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params(
                modelVersion = "V4",
                taxonomyTypeTokens = taxonomyTypeToken.id,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).first()
            assertThat(suggestion.state).isEqualTo(REVERTED)

            val image = ImageQueries.findByToken(session, heroImageToken)
            assertThat(image.tags).noneMatch { it.isCropTag(ModelVersion.V4) }
        }
    }

    @Test
    fun `backfill reverts fastly CROP suggestion and removes crop tags`() {
        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = fastlyImageParams,
            shouldAutoApplySuggestion = false,
        )

        backfila.runBackfill<RevertHeroImageSuggestionsByTaxonomyTypeBackfill, RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params(
                modelVersion = "FOCUS_V2",
                taxonomyTypeTokens = taxonomyTypeToken.id,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).first()
            assertThat(suggestion.state).isEqualTo(REVERTED)

            val image = ImageQueries.findByToken(session, heroImageToken)
            assertThat(image.tags).noneMatch { it.isCropTag(ModelVersion.FOCUS_V2) }
        }
    }

    @Test
    fun `backfill skips suggestion when product taxonomy type does not match`() {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        val otherProduct = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(brand)
        val otherTaxonomyTypeToken = otherProduct.taxonomyType!!.token!!.toToken<TAXONOMY_TYPE>()

        backfila.runBackfill<RevertHeroImageSuggestionsByTaxonomyTypeBackfill, RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params(
                modelVersion = "HIS_V5_BAD",
                taxonomyTypeTokens = otherTaxonomyTypeToken.id,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).first()
            assertThat(suggestion.state).isEqualTo(ACTIVE)
        }
    }

    @Test
    fun `backfill skips suggestion with non-matching model version`() {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        backfila.runBackfill<RevertHeroImageSuggestionsByTaxonomyTypeBackfill, RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params(
                modelVersion = "FOCUS_V2",
                taxonomyTypeTokens = taxonomyTypeToken.id,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).first()
            assertThat(suggestion.state).isEqualTo(ACTIVE)
        }
    }

    @Test
    fun `backfill reverts suggestions for products in multiple taxonomy types`() {
        val product2 = productBuilderProvider.get().setTaxonomyType("Bath Caddy").build(brand)
        val product2Token = product2.token!!.toToken<PRODUCT>()
        val taxonomyTypeToken2 = product2.taxonomyType!!.token!!.toToken<TAXONOMY_TYPE>()

        val images2 = catalogsImageFactory.createImages(
            images = listOf(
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
            ),
            ownerUserToken = brandUser.getOwnerToken(),
        )

        transactor.callPrimary { session ->
            val dbProduct2 = ProductQueries.findByToken(session, product2Token)
            imageUpdater.updateInSession(session, dbProduct2, images2, brandUser.getOwnerToken())
        }

        val product2HeroImageToken = images2[0].token!!.toToken<IMAGE>()
        val product2Image1Token = images2[1].token!!.toToken<IMAGE>()

        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )
        heroImageSuggestionsManager.create(
            productToken = product2Token,
            currentHeroImageToken = product2HeroImageToken,
            suggestedImageToken = product2Image1Token,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        backfila.runBackfill<RevertHeroImageSuggestionsByTaxonomyTypeBackfill, RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params>(
            dryRun = false,
            params = RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params(
                modelVersion = "HIS_V5_BAD",
                taxonomyTypeTokens = "${taxonomyTypeToken.id},${taxonomyTypeToken2.id}",
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestion1 = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).first()
            val suggestion2 = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, product2Token).first()
            assertThat(suggestion1.state).isEqualTo(REVERTED)
            assertThat(suggestion2.state).isEqualTo(REVERTED)
        }
    }

    @Test
    fun `dry run leaves suggestion state and tags unchanged`() {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImage1Token,
            modelVersion = ModelVersion.FOCUS_V2,
            shouldAutoApplySuggestion = false,
        )

        backfila.runBackfill<RevertHeroImageSuggestionsByTaxonomyTypeBackfill, RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params>(
            dryRun = true,
            params = RevertHeroImageSuggestionsByTaxonomyTypeBackfill.Params(
                modelVersion = "FOCUS_V2",
                taxonomyTypeTokens = taxonomyTypeToken.id,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestion = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken).first()
            assertThat(suggestion.state).isEqualTo(ACTIVE)

            val suggestedImage = ImageQueries.findByToken(session, productImage1Token)
            val suggestionTag = ProductListingQualitySuggestedHeroImageTag.getImageTag(ModelVersion.FOCUS_V2)
            assertThat(suggestedImage.tags).contains(suggestionTag)
        }
    }
}
