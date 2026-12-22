package com.faire.catalogs.product_listing_quality.real_time_recommendation.images

import com.faire.brand.createBrand
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.images.CatalogsImageFactory
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityHeroImageSuggestionQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.product_listing_quality.service.HeroImageSuggestionsManager
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageUpdater
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product_listing_quality.FastlyImageParams
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.APPLIED
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.REVERTED
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType.CROP
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType.SWAP
import com.faire.proto.data.Image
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
internal class RevertFocusCropsForBrandJobHandlerTest {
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
    private lateinit var heroImageSuggestionsManager: HeroImageSuggestionsManager

    @Inject
    private lateinit var handler: RevertFocusCropsForBrandJobHandler

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var heroImageToken: Token<IMAGE>
    private lateinit var productImageToken: Token<IMAGE>

    private val fastlyParams = mapOf(
        FastlyImageParams.Type.FASTLY_1X1 to FastlyImageParams(
            preCrop = "776,776,x0,y0",
            canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
            bgColor = "FFFFFF",
        ).withModelVersion(ModelVersion.FOCUS_V2),
    )

    @BeforeEach
    fun setup() {
        brand = serviceEventFixture.createBrand()
        brandToken = brand.token

        val brandUser = brandUserTesterFactory.signUp(brand)

        val images = catalogsImageFactory.createImages(
            images = listOf(
                Image(
                    width = 1024,
                    height = 1024,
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
                    url = "http://test.test/product.jpg",
                ),
            ),
            ownerUserToken = brandUser.getOwnerToken(),
        )

        val product = productBuilderProvider.get().build(brand)
        productToken = product.token!!.toToken()

        transactor.callPrimary { session ->
            val dbProduct = ProductQueries.findByToken(session, productToken)
            imageUpdater.updateInSession(session, dbProduct, images, brandUser.getOwnerToken())
        }

        heroImageToken = images[0].token!!.toToken()
        productImageToken = images[1].token!!.toToken()
    }

    @Test
    fun `active FOCUS crop suggestions are reverted when brand exclusion job is handled`() {
        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = fastlyParams,
            shouldAutoApplySuggestion = false,
        )

        val result = handler.handle(RevertFocusCropsForBrandJob(brandToken))

        assertThat(result.state).isEqualTo(RunState.DONE)

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)
            assertThat(suggestions.first().state).isEqualTo(REVERTED)
            assertThat(suggestions.first().type).isEqualTo(CROP)
        }
    }

    @Test
    fun `applied FOCUS crop suggestions are reverted when brand exclusion job is handled`() {
        heroImageSuggestionsManager.createFastlySuggestion(
            productToken = productToken,
            heroImageToken = heroImageToken,
            modelVersion = ModelVersion.FOCUS_V2,
            params = fastlyParams,
            shouldAutoApplySuggestion = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions.first().state).isEqualTo(APPLIED)
        }

        val result = handler.handle(RevertFocusCropsForBrandJob(brandToken))

        assertThat(result.state).isEqualTo(RunState.DONE)

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)
            assertThat(suggestions.first().state).isEqualTo(REVERTED)
        }
    }

    @Test
    fun `SWAP suggestions are not reverted when brand exclusion job is handled`() {
        heroImageSuggestionsManager.create(
            productToken = productToken,
            currentHeroImageToken = heroImageToken,
            suggestedImageToken = productImageToken,
            modelVersion = ModelVersion.HIS_V5_BAD,
            shouldAutoApplySuggestion = false,
        )

        handler.handle(RevertFocusCropsForBrandJob(brandToken))

        transactor.callPrimaryReadOnly { session ->
            val suggestions = ListingQualityHeroImageSuggestionQueries.findByProductToken(session, productToken)
            assertThat(suggestions).hasSize(1)
            assertThat(suggestions.first().state).isEqualTo(ACTIVE)
            assertThat(suggestions.first().type).isEqualTo(SWAP)
        }
    }

    @Test
    fun `no FOCUS crop suggestions — job completes without error`() {
        val result = handler.handle(RevertFocusCropsForBrandJob(brandToken))

        assertThat(result.state).isEqualTo(RunState.DONE)
    }
}
