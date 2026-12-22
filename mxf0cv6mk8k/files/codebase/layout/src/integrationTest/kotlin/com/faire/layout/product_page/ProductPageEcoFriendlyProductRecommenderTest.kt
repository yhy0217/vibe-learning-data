package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.app.AppHeaders
import com.faire.brand.reviews.CoreBrandReviewSettings.MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING
import com.faire.common.DateTimes
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.LayoutServiceSetting.PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106
import com.faire.layout.LayoutSetting.PDP_REC_SUBTITLES_261105
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponentByName
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.product_page.ProductPageEcoFriendlyFixture.Companion.CAROUSEL_TITLE
import com.faire.layout.product_page.ProductPageEcoFriendlyFixture.Companion.ECO_FRIENDLY_CATEGORY_PAGE_URL
import com.faire.layout.product_page.ProductPageEcoFriendlyFixture.Companion.IOS_COMPONENT_NAME
import com.faire.layout.product_page.ProductPageEcoFriendlyFixture.Companion.WEB_COMPONENT_NAME
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.rfc3339.Timestamp
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Real-page coverage for the product-page "eco-friendly products you may like" carousel, served by
 * [ProductPageEcoFriendlySduiProducerRecommender] on the native SDUI product page, including the
 * [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929] tile arm.
 */
@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductPageEcoFriendlyProductRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var fixture: ProductPageEcoFriendlyFixture

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var seeded: ProductPageEcoFriendlyFixture.Seeded

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        settingsMutator.writeSingleValue(PDP_BUY_MODE_JOURNEY_AWARE_MINI_SHOP_261106, false)
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        settingsMutator.writeSingleValue(PDP_REC_SUBTITLES_261105, false)
        retailerUser = retailerUserTesterFactory.create(country = Country.USA)
        seeded = fixture.seed()
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `ecofriendly products carousel displays results with ecofriendly products on SDUI PDP`() {
        val carousel = actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUser.getProductPageSDUIComponents(productToken = seeded.ecoFriendlyProduct.token)
                .getComponentByName(IOS_COMPONENT_NAME)!!
                .carouselComponent!!
        }

        with(carousel) {
            assertThat(titleText()).isEqualTo(CAROUSEL_TITLE)
            assertThat(ctaButton!!.onClick.single().navigate!!.link).isEqualTo(ECO_FRIENDLY_CATEGORY_PAGE_URL)
            assertThat(tiles).hasSize(seeded.otherEcoFriendlyBrandProducts.size)
            assertThat(tiles.mapNotNullToSet { it.productTile?.variant }).containsExactly(DISCOVERY_TILE)

            val brandInfos = tiles.mapNotNull { it.productTile?.brandInfo }
            assertThat(brandInfos).hasSize(seeded.otherEcoFriendlyBrandProducts.size)
            assertThat(brandInfos).allSatisfy { brandInfo ->
                assertThat(brandInfo.token!!.toToken<BRAND>()).isIn(seeded.otherEcoFriendlyBrandProducts.keys)
                assertThat(brandInfo.name).isNotNull()
                assertThat(brandInfo.minimumOrderAmount).isNotNull()
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel emits renderable tiles with per-tile brand info when the evaluate experiment is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)

        val carousel = retailerUser
            .getProductPageSDUIComponents(productToken = seeded.ecoFriendlyProduct.token)
            .getComponentByName(WEB_COMPONENT_NAME)!!
            .carouselComponent!!

        assertThat(carousel.titleText()).isEqualTo(CAROUSEL_TITLE)
        assertThat(carousel.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo!!.brandToken!!.toToken<BRAND>())
                .isIn(seeded.otherEcoFriendlyBrandProducts.keys)
        }
        assertThat(carousel.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyInAnyOrderElementsOf(seeded.otherEcoFriendlyBrandProducts.values.map { it.token.id })
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `ecofriendly product tiles show the brand rating only for brands with enough reviews`() {
        clock.setNow(DateTime(2019, 7, 29, 12, 0, 0, DateTimes.PACIFIC_TIMEZONE))
        settingsMutator.writeSingleValue(MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING, 2)

        val ratedBrandToken = seeded.otherEcoFriendlyBrandProducts.keys.first()
        val tooFewReviewsBrandToken = seeded.otherEcoFriendlyBrandProducts.keys.last()
        testSetupHelper.createBrandReviewSummary(ratedBrandToken, totalReviews = 2, overallRating = 4f)
        testSetupHelper.createBrandReviewSummary(tooFewReviewsBrandToken, totalReviews = 1, overallRating = 4f)

        val ratings = retailerUser.getProductPageSDUIComponents(productToken = seeded.ecoFriendlyProduct.token)
            .carouselNamed(WEB_COMPONENT_NAME)!!
            .brandRatingsByBrandToken()

        assertThat(ratings).containsKeys(*seeded.otherEcoFriendlyBrandProducts.keys.map { it.id }.toTypedArray())
        assertThat(ratings.filterKeys { it != ratedBrandToken.id }.values).containsOnlyNulls()
        assertThat(ratings[ratedBrandToken.id]).isEqualTo("4.0")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `ecofriendly products carousel does not display for non-ecofriendly products`() {
        val viewLayout = retailerUser.getProductPageSDUIComponents(productToken = seeded.nonEcoFriendlyProduct.token)
        assertThat(viewLayout.getComponentByName(WEB_COMPONENT_NAME)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `eco-friendly product carousel displays after recently viewed carousel`() {
        val brand = testSetupHelper.createBrand(isZipCodeProtectionEnabled = false)

        val brand1ProductTokens = (1..5).map {
            testSetupHelper.createProductForBrand(brandToken = brand.token).token
        }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = brand1ProductTokens,
            lastPerformedAt = clock.currentDateTime(),
        )
        streamingFeatureStoreServiceClient.setClickedProducts(
            brand1ProductTokens.map { token ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(productToken = token.id),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )

        val expectedTitles = listOf("Recently viewed", CAROUSEL_TITLE)
        val carouselTitles = retailerUser.getProductPageSDUIComponents(productToken = seeded.ecoFriendlyProduct.token)
            .getComponents()
            .mapNotNull { it.carouselComponent?.titleText() }
            .filter { it in expectedTitles }
        assertThat(carouselTitles).containsExactlyElementsOf(expectedTitles)
    }
}
