package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.app.AppHeaders
import com.faire.brand.reviews.CoreBrandReviewSettings.MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.events.ImpressionTester
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.AdminUserTester
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.Tile.ProductTileVariant.DISCOVERY_TILE
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.languages.Language
import com.faire.proto.logging.ProductSurfaceContainer.PRODUCT_RECENTLY_VIEWED_PRODUCTS
import com.faire.proto.rfc3339.Timestamp
import com.faire.restricted_products.AlcoholSetting
import com.faire.retailers.insider.MembershipEligibility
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

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductPageRecentlyViewedProductsRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    private lateinit var adminUser: AdminUserTester

    private lateinit var restrictedAlcoholRetailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        setUpAlcoholTestScenario()
        adminUser = adminUserTesterFactory.create()
        restrictedAlcoholRetailerUser = retailerUserTesterFactory.create()

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed products carousel is displayed`() {
        val brand1Event = testSetupHelper.createBrand()
        val productEvent = testSetupHelper.createProductForBrand(brand1Event.token)
        val retailerUser = retailerUserTesterFactory.create()
        val brand1ProductTokens = (1..5).map {
            testSetupHelper.createProductForBrand(brand1Event.token).token
        }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = brand1ProductTokens.map { it.id.toToken<TokenType.PRODUCT>() },
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(brand1ProductTokens.map { it.id })

        assertThat(retailerUser.webRecentlyViewedCarousel(productEvent.token)).isNotNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed products carousel is populated correctly and similarProducts is empty`() {
        val brand1Event = testSetupHelper.createBrand()
        val productEvent = testSetupHelper.createProductForBrand(brand1Event.token)
        val retailerUser = retailerUserTesterFactory.create()

        // setup recently viewed
        val brand1ProductTokens = (1..5).map {
            testSetupHelper.createProductForBrand(brand1Event.token).token
        }
        val brandEvent = testSetupHelper.createBrand()
        val deactivatedBrandProductEvent = testSetupHelper.createProductForBrand(brandEvent.token)
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = brand1ProductTokens.map { it.id.toToken<TokenType.PRODUCT>() } + listOf(
                deactivatedBrandProductEvent.token,
            ),
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(brand1ProductTokens.map { it.id } + listOf(deactivatedBrandProductEvent.token.id))

        // make sure deactivated brand isn't shown
        testSetupHelper.updateBrand(brandEvent.token) {
            it.copy(active = false)
        }

        val viewLayout = retailerUser.getProductPageSDUIComponents(productToken = productEvent.token)

        assertThat(viewLayout.carouselNamed(ProductPageSduiCarousels.WEB_RECENTLY_VIEWED_PRODUCTS)!!.productTokens())
            .containsExactlyInAnyOrderElementsOf(brand1ProductTokens.map { it.id })
        assertThat(viewLayout.getComponentByName(ProductPageSduiCarousels.WEB_SIMILAR_PRODUCTS)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed products carousel is populated correctly for SDUI product page`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)

        val brand1Event = testSetupHelper.createBrand()
        val productEvent = testSetupHelper.createProductForBrand(brand1Event.token)
        val retailerUser = retailerUserTesterFactory.create()

        // setup recently viewed
        val brand1ProductTokens = (1..5).map {
            testSetupHelper.createProductForBrand(brand1Event.token).token
        }

        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = brand1ProductTokens.map { it.id.toToken() },
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(brand1ProductTokens.map { it.id })

        val recentlyViewed = fetchRecentlyViewedCarousel(productEvent.token, retailerUser)

        val renderableTiles = recentlyViewed.tiles.mapNotNull { it.renderableProductTile }
        assertThat(renderableTiles.mapNotNull { it.metadata?.productToken })
            .containsExactlyInAnyOrderElementsOf(brand1ProductTokens.map { it.id })
        assertThat(renderableTiles).allSatisfy { tile ->
            assertThat(tile.brandInfo!!.brandToken).isEqualTo(brand1Event.token.id)
            assertThat(tile.brandInfo!!.variant!!.mobileAndAbove!!.standard!!.name!!.brandName)
                .isEqualTo(brand1Event.name)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed products carousel serves SDUI product tiles while the renderable tile XP is off`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)

        val brand1Event = testSetupHelper.createBrand()
        val productEvent = testSetupHelper.createProductForBrand(brand1Event.token)
        val retailerUser = retailerUserTesterFactory.create()

        val brand1ProductTokens = (1..5).map {
            testSetupHelper.createProductForBrand(brand1Event.token).token
        }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = brand1ProductTokens.map { it.id.toToken() },
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(brand1ProductTokens.map { it.id })

        val recentlyViewed = fetchRecentlyViewedCarousel(productEvent.token, retailerUser)

        assertThat(recentlyViewed.tiles.map { it.productTile!!.product!!.product!!.token })
            .containsExactlyInAnyOrderElementsOf(brand1ProductTokens.map { it.id })
        assertThat(recentlyViewed.tiles.mapNotNullToSet { it.productTile?.variant }).containsExactly(DISCOVERY_TILE)

        val brandInfos = recentlyViewed.tiles.mapNotNull { it.productTile?.brandInfo }
        assertThat(brandInfos).hasSize(5)
        assertThat(brandInfos).allSatisfy { brandInfo ->
            assertThat(brandInfo.token).isEqualTo(brand1Event.token.id)
            assertThat(brandInfo.name).isEqualTo(brand1Event.name)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed products carousel filters out alcohol for alcohol restricted retailer`() {
        val brandEvent = testSetupHelper.createBrand()
        val productEvent = testSetupHelper.createProductForBrand(brandEvent.token)

        val coffeeProducts = (1..5).map {
            testSetupHelper.createProductForBrand(brandEvent.token, taxonomyType = "Coffee Beans")
        }
        val alcoholProduct = testSetupHelper.createProductForBrand(
            brandEvent.token,
            taxonomyType = "Elixir",
        )

        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = restrictedAlcoholRetailerUser.token,
            productTokens = coffeeProducts.map { it.token } + listOf(alcoholProduct.token),
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(coffeeProducts.map { it.token.id } + listOf(alcoholProduct.token.id))

        assertThat(restrictedAlcoholRetailerUser.webRecentlyViewedCarousel(productEvent.token)!!.productTokens())
            .containsExactlyInAnyOrderElementsOf(coffeeProducts.map { it.token.id })
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed products carousel includes alcohol for alcohol enabled retailer`() {
        val brandEvent = testSetupHelper.createBrand()
        val productEvent = testSetupHelper.createProductForBrand(brandEvent.token)
        val unrestrictedRetailerUser = retailerUserTesterFactory.create(country = Country.NLD)

        val coffeeProducts = (1..4).map {
            testSetupHelper.createProductForBrand(brandEvent.token, taxonomyType = "Coffee Beans")
        }
        val alcoholProduct = testSetupHelper.createProductForBrand(
            brandEvent.token,
            taxonomyType = "Elixir",
        )
        val allProducts = coffeeProducts + listOf(alcoholProduct)

        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = unrestrictedRetailerUser.token,
            productTokens = allProducts.map { it.token },
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(allProducts.map { it.token.id })

        assertThat(unrestrictedRetailerUser.webRecentlyViewedCarousel(productEvent.token)!!.productTokens())
            .containsExactlyInAnyOrderElementsOf(allProducts.map { it.token.id })
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed has sentence case names`() {
        val brand1Event = testSetupHelper.createBrand()
        val productEvent = testSetupHelper.createProductForBrand(brand1Event.token)
        val retailerUser = retailerUserTesterFactory.create()

        // setup recently viewed
        val brand1ProductTokens = (1..5).map {
            testSetupHelper.createProductForBrand(brand1Event.token).token
        }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = brand1ProductTokens,
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(brand1ProductTokens.map { it.id })

        assertThat(retailerUser.webRecentlyViewedCarousel(productEvent.token)!!.titleText()).isEqualTo(
            stringTranslator.get("layout.api.product.recently-viewed.title-sentence-case"),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed carousel has localized sentence case names`() {
        val brand1Event = testSetupHelper.createBrand()
        val productEvent = testSetupHelper.createProductForBrand(brand1Event.token)
        val portugueseRetailerUser = retailerUserTesterFactory.create(language = Language.POR)

        // setup recently viewed
        val brand1ProductTokens = (1..5).map {
            testSetupHelper.createProductForBrand(brand1Event.token).token
        }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = portugueseRetailerUser.token,
            productTokens = brand1ProductTokens,
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(brand1ProductTokens.map { it.id })

        assertThat(portugueseRetailerUser.webRecentlyViewedCarousel(productEvent.token)!!.titleText()).isEqualTo(
            stringTranslator.get(
                localeKey = LocaleKey.PORTUGUESE,
                key = "layout.api.product.recently-viewed.title-sentence-case",
            ),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed carousel has brand ratings on tiles`() {
        clock.setNow(DateTime(2019, 7, 29, 12, 0, 0, DateTimes.PACIFIC_TIMEZONE))
        settingsMutator.writeSingleValue(MINIMUM_BRAND_REVIEW_COUNT_FOR_RATING, 2)

        val ratedBrand = testSetupHelper.createBrand(isZipCodeProtectionEnabled = false)
        val unratedBrand = testSetupHelper.createBrand(isZipCodeProtectionEnabled = false)
        val productEvent = testSetupHelper.createProductForBrand(ratedBrand.token)
        val retailerUser = retailerUserTesterFactory.create()
        testSetupHelper.createBrandReviewSummary(ratedBrand.token, totalReviews = 2, overallRating = 4f)
        testSetupHelper.createBrandReviewSummary(unratedBrand.token, totalReviews = 1, overallRating = 4f)

        val brandProductTokens = listOf(ratedBrand, unratedBrand).flatMap { brand ->
            (1..3).map { testSetupHelper.createProductForBrand(brand.token).token }
        }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = retailerUser.token,
            productTokens = brandProductTokens,
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(brandProductTokens.map { it.id })

        val expectedRatingsByBrandToken = mapOf(ratedBrand.token.id to "4.0", unratedBrand.token.id to null)
        for (renderableTilesEnabled in listOf(false, true)) {
            settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, renderableTilesEnabled)
            val carousel = retailerUser.webRecentlyViewedCarousel(productEvent.token)!!
            assertThat(carousel.tiles).allSatisfy { assertThat(it.renderableProductTile != null).isEqualTo(renderableTilesEnabled) }
            assertThat(carousel.brandRatingsByBrandToken()).containsExactlyInAnyOrderEntriesOf(expectedRatingsByBrandToken)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed impressions are logged with insider badges`() {
        val brandEvent = testSetupHelper.createBrand()
        val productEvent = testSetupHelper.createProductForBrand(brandEvent.token)
        val insiderRetailerUser = retailerUserTesterFactory.create()
        membershipTestUtils.enrollInInsider(
            retailerToken = insiderRetailerUser.token,
            bucketCode = MembershipEligibility.NAM_V3_1999,
        )
        testSetupHelper.addInsiderBenefitsForRetailer(
            retailerToken = insiderRetailerUser.token,
            brandToken = brandEvent.token,
            freeShippingReason = FreeShippingInformation.FreeShippingReason.INSIDER_FBF_FREE_SHIPPING_THRESHOLD_WAIVED,
        )

        val brandProductTokens = (1..5).map {
            testSetupHelper.createProductForBrand(brandEvent.token).token
        }
        testSetupHelper.createRetailerProductsVisitData(
            retailerToken = insiderRetailerUser.token,
            productTokens = brandProductTokens,
            lastPerformedAt = clock.currentDateTime(),
        )
        setUpSfsRecentlyViewed(brandProductTokens.map { it.id })
        impressionTester.clear()

        assertThat(insiderRetailerUser.webRecentlyViewedCarousel(productEvent.token)!!.productTokens())
            .containsExactlyInAnyOrderElementsOf(brandProductTokens.map { it.id })

        val recentlyViewedPath = "/product-page-carousels/${ProductPageSduiCarousels.WEB_RECENTLY_VIEWED_PRODUCTS}"
        val impressions = impressionTester.getProductImpressions().filter { it.path == recentlyViewedPath }
        assertThat(impressions.map { it.productToken })
            .containsExactlyInAnyOrderElementsOf(brandProductTokens.map { it.id })
        assertThat(impressions.map { it.badgesJson }).allSatisfy { json ->
            assertThat(json).isEqualTo(
                "{\"insider_free_shipping\":true,\"insider_no_threshold_free_shipping\":true," +
                    "\"insider_threshold_free_shipping\":false," +
                    "\"opening_order_discount_impression_type\":\"OPENING_ORDER_DISCOUNT_IMPRESSION_TYPE_UNKNOWN\"," +
                    "\"badges\":[]}",
            )
        }
        val impressionRequest = impressionTester.getImpressionRequests().single { it.path == "/product-page-carousels" }
        assertThat(impressionRequest.request).contains("\"product_token\":\"${productEvent.token}\"")
        assertThat(impressionRequest.productSurfaceContainers).contains(PRODUCT_RECENTLY_VIEWED_PRODUCTS.name)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently viewed products carousel is sorted by most recently viewed first`() {
        val brand1Event = testSetupHelper.createBrand()
        val productEvent = testSetupHelper.createProductForBrand(brand1Event.token)
        val retailerUser = retailerUserTesterFactory.create()

        val baseTime = clock.currentDateTime()
        val products = (1..5).map {
            testSetupHelper.createProductForBrand(brand1Event.token)
        }
        // products[0] is oldest (baseTime+1), products[4] is newest (baseTime+5)
        val recencyOrderedTokenIds = products.reversed().map { it.token.id }
        streamingFeatureStoreServiceClient.setClickedProducts(
            products.mapIndexed { index, product ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(productToken = product.token.id),
                    timestamp = Timestamp(baseTime.plusMinutes(index + 1).millis / 1000),
                )
            },
        )

        assertThat(retailerUser.webRecentlyViewedCarousel(productEvent.token)!!.productTokens())
            .containsExactlyElementsOf(recencyOrderedTokenIds)
    }

    private fun fetchRecentlyViewedCarousel(
        productToken: Token<TokenType.PRODUCT>,
        retailerUser: RetailerUserTester,
    ): CarouselComponent {
        return actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            retailerUser.getProductPageSDUIComponents(productToken = productToken)
                .getComponents()
                .single { it.carouselComponent?.header_?.title == "Recently viewed" }
                .carouselComponent!!
        }
    }

    private fun RetailerUserTester.webRecentlyViewedCarousel(productToken: Token<TokenType.PRODUCT>): CarouselComponent? =
        getProductPageSDUIComponents(productToken = productToken)
            .carouselNamed(ProductPageSduiCarousels.WEB_RECENTLY_VIEWED_PRODUCTS)

    private fun setUpSfsRecentlyViewed(productTokenIds: List<String>) {
        streamingFeatureStoreServiceClient.setClickedProducts(
            productTokenIds.map { tokenId ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(productToken = tokenId),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )
    }

    fun setUpAlcoholTestScenario() {
        val restrictedTaxonomyType = testSetupHelper.createTaxonomyType(name = "Elixir")

        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES,
            value = setOf(Country.NLD),
        )

        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS,
            value = setOf(restrictedTaxonomyType.token),
        )
    }
}
