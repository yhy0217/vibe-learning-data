package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.brands.BrandEvent
import com.faire.catalogs.product_listing_quality.createHeroImageSuggestions
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.ProductForEnrichment
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.AnonymousUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProductTileEnrichmentContentSuggestionTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var enrichmentGraph: ProductTileEnrichmentProducerGraph

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    private lateinit var brand: BrandEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(initialProductCount = 0)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carries the product's content suggestion for a retailer, and an empty one for a product without any`() {
        val suggestedImageToken = Token.generate<IMAGE>()
        val suggested = testSetupHelper.createProductForBrand(brand.token).token
        val plain = testSetupHelper.createProductForBrand(brand.token).token
        serviceEventFixture.createHeroImageSuggestions(
            productToken = suggested,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(token = suggestedImageToken.id, url = "https://example.com/swap.jpg"),
            modelVersion = ModelVersion.V3,
            eventState = ListingQualityHeroImageSuggestionState.ACTIVE,
            brandToken = brand.token,
        )

        val tiles = retailerUserTesterFactory.create().inSession {
            enrichmentGraph.produce(
                pageProducts = listOf(suggested, plain).map { ProductForEnrichment(token = it) },
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            ).productTilesByToken
        }

        val heroImage = tiles.getValue(suggested).contentSuggestion!!.heroImage!!
        assertThat(heroImage.image?.token).isEqualTo(suggestedImageToken.id)
        assertThat(heroImage.hisModelVersion).isEqualTo(ModelVersion.V3)
        assertThat(tiles.getValue(plain).contentSuggestion!!.hasNoSuggestion()).isTrue()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carries the content suggestion for a logged-out shopper too`() {
        val suggestedImageToken = Token.generate<IMAGE>()
        val suggested = testSetupHelper.createProductForBrand(brand.token).token
        serviceEventFixture.createHeroImageSuggestions(
            productToken = suggested,
            currentImageToken = testSetupHelper.createImage().token!!.toToken(),
            suggestedImage = Image(token = suggestedImageToken.id, url = "https://example.com/swap.jpg"),
            modelVersion = ModelVersion.V3,
            eventState = ListingQualityHeroImageSuggestionState.ACTIVE,
            brandToken = brand.token,
        )

        val tiles = anonymousUserTesterFactory.create().inSession {
            enrichmentGraph.produce(
                pageProducts = listOf(ProductForEnrichment(token = suggested)),
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            ).productTilesByToken
        }

        assertThat(tiles.getValue(suggested).contentSuggestion!!.heroImage!!.image?.token)
            .isEqualTo(suggestedImageToken.id)
    }
}
