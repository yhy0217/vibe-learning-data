package com.faire.layout.brand_page

import com.faire.address.Country
import com.faire.badges.BadgeTestUtils
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.data.provider.DataProviderTester
import com.faire.layout.OnClickEventNames.GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX
import com.faire.layout.OnClickEventNames.STYLE_QUIZ_STORE_TYPE_BASED_CAROUSEL_SUFFIX
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.badges.Badge.BadgeType.BRAND_BESTSELLER
import com.faire.proto.badges.Badge.BadgeType.FAIRE_BESTSELLER
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.BOTTOM
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.RetailerNuxGeo
import com.faire.restricted_products.AlcoholSetting
import com.faire.retailers.nux.NuxGlobalGoogleStoreTypeProductRecommendationsDataProvider
import com.faire.retailers.nux.NuxGlobalStyleQuizStoreTypeProductRecommendationsDataProvider
import com.faire.retailers.nux.NuxGoogleStoreTypeRecommendationKey
import com.faire.retailers.nux.NuxRetailerGoogleStoreTypeDataProvider
import com.faire.retailers.nux.NuxSetting.RETAILER_NUX_GEO
import com.faire.retailers.nux.NuxStyleQuizStoreTypeRecommendationKey
import com.faire.retailers.style_quiz.StyleQuizStoreTypeData.CLOTHING_STORE
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.BRAND_PAGE)
@MiskTest(startService = true)
internal class BrandPagePopularWithStoresLikeYoursSduiRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var dataProviderTester: DataProviderTester

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var nuxRetailerGoogleStoreTypeDataProvider: NuxRetailerGoogleStoreTypeDataProvider

    @Inject
    private lateinit var nuxGlobalGoogleStoreTypeProductRecommendationsDataProvider:
        NuxGlobalGoogleStoreTypeProductRecommendationsDataProvider

    @Inject
    private lateinit var nuxGlobalStyleQuizStoreTypeProductRecommendationsDataProvider:
        NuxGlobalStyleQuizStoreTypeProductRecommendationsDataProvider

    @Inject
    private lateinit var badgeTestUtils: BadgeTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var brand: Token<TokenType.BRAND>
    private lateinit var retailer: RetailerUserTester
    private lateinit var productTokens: List<Token<PRODUCT>>
    private lateinit var productTokensEu: List<Token<PRODUCT>>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        settingsMutator.writeConfiguration(RETAILER_NUX_GEO) {
            segments {
                countryGroup(CountryGroup.NORTH_AMERICA) { directValue { RetailerNuxGeo.NA } }
                countryGroup(CountryGroup.EUROPE) { directValue { RetailerNuxGeo.EU } }
                default { directValue { RetailerNuxGeo.RETAILER_NUX_GEO_UNKNOWN } }
            }
        }

        brand = testSetupHelper.createBrand().token
        retailer = retailerUserTesterFactory.create()
        productTokens = List(15) { testSetupHelper.createProductForBrand(brand).token }
        productTokensEu = List(15) { testSetupHelper.createProductForBrand(brand).token }

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return null when no recommendations exist`() {
        assertNoCarousel(retailer)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return carousel when Google store type recommendations exist`() {
        setupGoogleStoreTypeRecommendations(retailer.token, productTokens)

        assertCarousel(retailer, productTokens, GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return carousel when only style quiz store type recommendations exist`() {
        val styleQuizRetailer = retailerUserTesterFactory.create(country = Country.USA)

        setupStyleQuizRecommendations(styleQuizRetailer.token, productTokens)

        assertCarousel(styleQuizRetailer, productTokens, STYLE_QUIZ_STORE_TYPE_BASED_CAROUSEL_SUFFIX)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should prefer Google store type recommendations over style quiz recommendations`() {
        val retailerWithBoth = retailerUserTesterFactory.create(country = Country.USA)
        setupGoogleStoreTypeRecommendations(retailerWithBoth.token, productTokens)
        setupStyleQuizRecommendations(retailerWithBoth.token, productTokensEu)

        assertCarousel(retailerWithBoth, productTokens, GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX)
        assertThat(sduiCarousel(retailerWithBoth, STYLE_QUIZ_STORE_TYPE_BASED_CAROUSEL_SUFFIX)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return null when retailer has unknown geo`() {
        val unknownGeoRetailer = retailerUserTesterFactory.create(country = Country.JPN)

        setupGoogleStoreTypeRecommendations(unknownGeoRetailer.token, productTokens)

        assertNoCarousel(unknownGeoRetailer)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Google store type based recommendation is geo-specific`() {
        val usRetailer = retailerUserTesterFactory.create(country = Country.USA)
        val frRetailer = retailerUserTesterFactory.create(country = Country.FRA)

        setupGoogleStoreTypeRecommendationsForGeo(usRetailer.token, productTokens, RetailerNuxGeo.NA)
        assertCarousel(usRetailer, productTokens, GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX)

        setupGoogleStoreTypeRecommendationsForGeo(frRetailer.token, productTokensEu, RetailerNuxGeo.EU)
        assertCarousel(frRetailer, productTokensEu, GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Style quiz store type based recommendation is geo-specific`() {
        val usRetailer = retailerUserTesterFactory.create(country = Country.USA)
        val frRetailer = retailerUserTesterFactory.create(country = Country.FRA)

        setupStyleQuizRecommendationsForGeo(usRetailer.token, productTokens, RetailerNuxGeo.NA)
        assertCarousel(usRetailer, productTokens, STYLE_QUIZ_STORE_TYPE_BASED_CAROUSEL_SUFFIX)

        setupStyleQuizRecommendationsForGeo(frRetailer.token, productTokensEu, RetailerNuxGeo.EU)
        assertCarousel(frRetailer, productTokensEu, STYLE_QUIZ_STORE_TYPE_BASED_CAROUSEL_SUFFIX)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should return null when there are less than 10 recommended products`() {
        val fewProducts = List(6) { testSetupHelper.createProductForBrand(brand).token }

        setupGoogleStoreTypeRecommendationsForGeo(retailer.token, fewProducts, RetailerNuxGeo.NA)

        assertNoCarousel(retailer)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should only use retailer's first GST to check eligibility of the PopularWithStoresLikeYours carousel`() {
        testSetupHelper.createRetailerGooglePlace(
            retailerToken = retailer.token,
            primaryGoogleStoreType = "fashion",
            googleStoreTypes = listOf("fashion", "clothing store"),
        )

        testSetupHelper.createStyleQuiz(
            retailerToken = retailer.token,
            storeType = CLOTHING_STORE.value,
            isDefaultStore = true,
        )

        dataProviderTester.insertIntoDynamo(
            nuxGlobalGoogleStoreTypeProductRecommendationsDataProvider,
            mapOf(NuxGoogleStoreTypeRecommendationKey("clothing store", RetailerNuxGeo.NA) to productTokens),
        )

        dataProviderTester.insertIntoDynamo(
            nuxGlobalStyleQuizStoreTypeProductRecommendationsDataProvider,
            mapOf(NuxStyleQuizStoreTypeRecommendationKey(CLOTHING_STORE.value, RetailerNuxGeo.NA) to productTokens),
        )

        assertCarousel(retailer, productTokens, STYLE_QUIZ_STORE_TYPE_BASED_CAROUSEL_SUFFIX)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should use Google store type from pre-scraped profile when no direct match exists`() {
        testSetupHelper.createStyleQuiz(
            retailerToken = retailer.token,
            storeType = CLOTHING_STORE.value,
            isDefaultStore = true,
        )

        testSetupHelper.createRetailerOfflineIdMapping(mapOf(retailer.token to "abc"))
        testSetupHelper.createPreScrapedRetailerProfile(mapOf("abc" to "clothing store"))

        dataProviderTester.insertIntoDynamo(
            nuxGlobalGoogleStoreTypeProductRecommendationsDataProvider,
            mapOf(NuxGoogleStoreTypeRecommendationKey("clothing store", RetailerNuxGeo.NA) to productTokens),
        )

        assertCarousel(retailer, productTokens, GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should not show restricted products to retailers in alcohol-disabled countries`() {
        val restrictedTaxonomyType = testSetupHelper.createTaxonomyType(name = "Elixir")

        settingsMutator.writeSingleValue(AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES, setOf(Country.NLD))
        settingsMutator.writeSingleValue(AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS, setOf(restrictedTaxonomyType.token))

        val retailerUserCan = retailerUserTesterFactory.create(country = Country.CAN)
        val retailerUserNld = retailerUserTesterFactory.create(country = Country.NLD)

        val alcoholBrand = testSetupHelper.createBrand()
        val beerProduct = testSetupHelper.createProductForBrand(
            brandToken = alcoholBrand.token,
            taxonomyType = restrictedTaxonomyType.name,
            name = "Beer",
            images = listOf(Image(url = "https://cdn.faire.com/beer.jpg", type = Image.Type.HERO)),
        )

        dataProviderTester.insertIntoDynamo(
            nuxRetailerGoogleStoreTypeDataProvider,
            mapOf(
                retailerUserCan.token.id to "grocery store",
                retailerUserNld.token.id to "grocery store",
            ),
        )

        dataProviderTester.insertIntoDynamo(
            nuxGlobalGoogleStoreTypeProductRecommendationsDataProvider,
            mapOf(
                NuxGoogleStoreTypeRecommendationKey("grocery store", RetailerNuxGeo.NA) to productTokens + beerProduct.token,
                NuxGoogleStoreTypeRecommendationKey("grocery store", RetailerNuxGeo.EU) to productTokensEu + beerProduct.token,
            ),
        )

        assertCarousel(retailerUserCan, productTokens, GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX)
        assertCarousel(retailerUserNld, productTokensEu + beerProduct.token, GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel emits renderable tiles with per-tile brand info when the evaluate experiment is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)
        setupGoogleStoreTypeRecommendations(retailer.token, productTokens)

        val carousel = sduiCarousel(retailer, GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX)!!

        assertThat(carousel.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo!!.brandToken).isEqualTo(brand.id)
        }
        assertThat(carousel.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyInAnyOrderElementsOf(productTokens.map { it.id })
        assertThat(carousel.title?.text).isEqualTo("Popular with stores like yours")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `legacy brand-page endpoint keeps LayoutElement tiles when the evaluate experiment is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)
        setupGoogleStoreTypeRecommendations(retailer.token, productTokens)

        with(legacyCarousel(retailer)!!) {
            assertThat(type).isEqualTo(PRODUCT_TILE_CAROUSEL)
            assertThat(layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token!! })
                .containsExactlyInAnyOrderElementsOf(productTokens.map { it.id })
            assertThat(layoutElementData.map { it.leanProductWithBrandTile!!.brand!!.token })
                .containsOnly(brand.id)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `should use discover badge scope`() {
        setupGoogleStoreTypeRecommendations(retailer.token, productTokens)

        clock.advance(45, TimeUnit.DAYS)

        val faireBestsellerProducts = productTokens.subList(0, 5).associateWith { listOf(FAIRE_BESTSELLER) }
        val brandBestsellerProducts = productTokens.subList(5, 10).associateWith { listOf(BRAND_BESTSELLER) }
        badgeTestUtils.putBadgesInDynamoDb(faireBestsellerProducts + brandBestsellerProducts)

        assertCarousel(retailer, productTokens, GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX)

        val productTiles = legacyCarousel(retailer)!!.layoutElementData.map { it.leanProductWithBrandTile!!.product!! }
        val badgeTypesByProductToken = productTiles
            .associate { it.product!!.token!!.toToken<PRODUCT>() to it.badgeList!!.badges.singleOrNull()?.type }

        assertThat(badgeTypesByProductToken.keys).containsExactlyInAnyOrderElementsOf(productTokens)
        assertThat(badgeTypesByProductToken.filter { it.value == FAIRE_BESTSELLER }.keys)
            .containsExactlyInAnyOrderElementsOf(faireBestsellerProducts.keys)
        assertThat(badgeTypesByProductToken.filter { it.value == BRAND_BESTSELLER }).isEmpty()
    }

    private fun assertCarousel(
        retailerUser: RetailerUserTester,
        expectedProducts: List<Token<PRODUCT>>,
        expectedEventSuffix: String,
    ) {
        val componentName = "brand_page_$expectedEventSuffix"
        val carousel = sduiCarousel(retailerUser, expectedEventSuffix)!!
        assertThat(carousel.title?.text).isEqualTo("Popular with stores like yours")
        assertThat(carousel.tiles).allSatisfy { assertThat(it.renderableProductTile).isNull() }
        assertThat(sduiProductTokens(carousel)).containsExactlyInAnyOrderElementsOf(expectedProducts.map { it.id })

        with(legacyCarousel(retailerUser)!!) {
            assertThat(type).isEqualTo(PRODUCT_TILE_CAROUSEL)
            assertThat(placement).isEqualTo(BOTTOM)
            assertThat(mainText).isEqualTo("Popular with stores like yours")
            assertThat(onClickEventName).isEqualTo(componentName)
            assertThat(recommenderClassName).isEqualTo("BrandPagePopularWithStoresLikeYoursSduiRecommender")
            assertThat(layoutElementData.map { it.leanProductWithBrandTile!!.product!!.product!!.token!! })
                .containsExactlyInAnyOrderElementsOf(expectedProducts.map { it.id })
        }
    }

    private fun assertNoCarousel(retailerUser: RetailerUserTester) {
        assertThat(legacyCarousel(retailerUser)).isNull()
        val viewLayout = retailerUser.getBrandPageSDUIComponents(brand)
        assertThat(viewLayout.getComponentByName("brand_page_$GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX")).isNull()
        assertThat(viewLayout.getComponentByName("brand_page_$STYLE_QUIZ_STORE_TYPE_BASED_CAROUSEL_SUFFIX")).isNull()
    }

    private fun sduiCarousel(retailerUser: RetailerUserTester, expectedEventSuffix: String): CarouselComponent? {
        return retailerUser
            .getBrandPageSDUIComponents(brand)
            .getComponentByName("brand_page_$expectedEventSuffix")
            ?.carouselComponent
    }

    private fun sduiProductTokens(carousel: CarouselComponent): List<String> {
        return carousel.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
    }

    private fun legacyCarousel(retailerUser: RetailerUserTester): LayoutElement? {
        return retailerUser.getBrandPage(brand).layoutElements.singleOrNull { element ->
            element.onClickEventName?.contains("popular_with_stores_like_yours") == true
        }
    }

    private fun setupGoogleStoreTypeRecommendations(retailerToken: Token<RETAILER>, products: List<Token<PRODUCT>>) {
        setupGoogleStoreTypeRecommendationsForGeo(retailerToken, products, RetailerNuxGeo.NA)
    }

    private fun setupGoogleStoreTypeRecommendationsForGeo(
        retailerToken: Token<RETAILER>,
        products: List<Token<PRODUCT>>,
        geo: RetailerNuxGeo,
    ) {
        dataProviderTester.insertIntoDynamo(
            nuxRetailerGoogleStoreTypeDataProvider,
            mapOf(retailerToken.id to "clothing store"),
        )
        dataProviderTester.insertIntoDynamo(
            nuxGlobalGoogleStoreTypeProductRecommendationsDataProvider,
            mapOf(NuxGoogleStoreTypeRecommendationKey("clothing store", geo) to products),
        )
    }

    private fun setupStyleQuizRecommendations(retailerToken: Token<RETAILER>, products: List<Token<PRODUCT>>) {
        setupStyleQuizRecommendationsForGeo(retailerToken, products, RetailerNuxGeo.NA)
    }

    private fun setupStyleQuizRecommendationsForGeo(
        retailerToken: Token<RETAILER>,
        products: List<Token<PRODUCT>>,
        geo: RetailerNuxGeo,
    ) {
        testSetupHelper.createStyleQuiz(
            retailerToken = retailerToken,
            storeType = CLOTHING_STORE.value,
            isDefaultStore = true,
        )
        dataProviderTester.insertIntoDynamo(
            nuxGlobalStyleQuizStoreTypeProductRecommendationsDataProvider,
            mapOf(NuxStyleQuizStoreTypeRecommendationKey(CLOTHING_STORE.value, geo) to products),
        )
    }
}
