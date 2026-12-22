package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.app.AppHeaders.APP_OS_ANDROID
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.events.ImpressionTester
import com.faire.layout.OnClickEventNames.PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Image
import com.faire.proto.data.TaxonomyType
import com.faire.restricted_products.AlcoholSetting
import com.faire.retailers.nux.NuxSetting.NUX_SIGNAL_APPLICATIONS_PYMK_SIGNUP_CUTOFF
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

private const val PYMK_WEB_COMPONENT_NAME = "web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX"

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductPageProductsYouMightKnowRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var brand: Token<BRAND>
    private lateinit var products: List<Token<PRODUCT>>
    private lateinit var productTokens: List<Token<PRODUCT>>

    // used for visiting the product page
    private lateinit var brand2: Token<BRAND>
    private lateinit var product: Token<PRODUCT>
    private lateinit var productToken: Token<PRODUCT>

    private lateinit var unrestrictedTaxonomyType: TaxonomyType

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        val brandEvent = testSetupHelper.createBrand()
        brand = brandEvent.token

        val taxonomyTypeEvent = testSetupHelper.createTaxonomyType(name = "Coffee Beans")
        unrestrictedTaxonomyType = TaxonomyType(
            token = taxonomyTypeEvent.token.id,
            name = taxonomyTypeEvent.name,
        )

        products = List(10) {
            testSetupHelper.createProductForBrand(brand, taxonomyType = "Coffee Beans").token
        }
        productTokens = products

        testSetupHelper.createNuxProductsYouMightKnowRecommendations(mapOf("abc" to productTokens))

        val brand2Event = testSetupHelper.createBrand()
        brand2 = brand2Event.token
        product = testSetupHelper.createProductForBrand(brand2).token
        productToken = product

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel is populated properly when there are recommended products`() {
        val retailerUser = retailerUserTesterFactory.create()
        val retailerToken = retailerUser.token

        testSetupHelper.createOfflineIdForRetailers(mapOf(retailerToken to "abc"))

        impressionTester.clear()
        val carousel = retailerUser.getProductPageSDUIComponents(productToken = productToken)
            .carouselNamed(PYMK_WEB_COMPONENT_NAME)!!
        assertThat(carousel.title?.text).isEqualTo("Products you might know")
        assertThat(carousel.productTokens()).containsExactlyInAnyOrderElementsOf(productTokens.map { it.id })
        assertThat(carousel.brandTokens()).containsOnly(brand.id)
        assertPymkImpressionsLogged(componentName = PYMK_WEB_COMPONENT_NAME)

        val mobileComponentName = "android_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX"
        impressionTester.clear()
        actionScopedRequestInformationProvider.asMobileClient(appOs = APP_OS_ANDROID) {
            val mobileCarousel = retailerUser.getProductPageSDUIComponents(productToken = productToken)
                .carouselNamed(mobileComponentName)!!
            assertThat(mobileCarousel.productTokens()).containsExactlyInAnyOrderElementsOf(productTokens.map { it.id })
            assertThat(mobileCarousel.brandTokens()).containsOnly(brand.id)
        }
        assertPymkImpressionsLogged(componentName = mobileComponentName)
    }

    private fun assertPymkImpressionsLogged(componentName: String) {
        val productPageImpressions = impressionTester.getProductImpressions()
            .filter { it.path.startsWith("/product-page-carousels") }
        assertThat(productPageImpressions.map { it.path }).containsOnly("/product-page-carousels/$componentName")
        assertThat(productPageImpressions.map { it.productToken })
            .containsExactlyInAnyOrderElementsOf(productTokens.map { it.id })
        assertThat(impressionTester.getImpressionRequests().single { it.path == "/product-page-carousels" }.request)
            .contains("\"product_token\":\"$productToken\"")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel emits renderable product tiles on the SDUI page when the evaluate gate is on`() {
        val retailerUser = retailerUserTesterFactory.create()

        testSetupHelper.createOfflineIdForRetailers(mapOf(retailerUser.token to "abc"))
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)

        val carousel = retailerUser.getProductPageSDUIComponents(productToken = productToken)
            .getComponents()
            .single { it.loggingData?.componentName == "web_$PRODUCTS_YOU_MIGHT_KNOW_CAROUSEL_SUFFIX" }
            .carouselComponent

        assertThat(carousel!!.title?.text).isEqualTo("Products you might know")
        assertThat(carousel.tiles.mapNotNull { it.renderableProductTile?.metadata?.productToken })
            .containsExactlyInAnyOrderElementsOf(productTokens.map { it.id })
        assertThat(carousel.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `retailers won't see the current product on PDP and previously ordered products`() {
        val retailerUser = retailerUserTesterFactory.create()
        val retailerToken = retailerUser.token

        testSetupHelper.createOfflineIdForRetailers(mapOf(retailerToken to "abc"))

        val currentProductToken = productTokens[0]
        val carousel = retailerUser.getProductPageSDUIComponents(productToken = currentProductToken)
            .carouselNamed(PYMK_WEB_COMPONENT_NAME)!!
        assertThat(carousel.productTokens())
            .containsExactlyInAnyOrderElementsOf((productTokens - currentProductToken).map { it.id })
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `retailers won't see restricted products`() {
        val restrictedTaxonomyType = testSetupHelper.createTaxonomyType(name = "Elixir")

        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS,
            value = setOf(restrictedTaxonomyType.token),
        )

        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES,
            value = setOf(Country.NLD),
        )
        val retailerUserCan = retailerUserTesterFactory.create(country = Country.CAN)
        val retailerUserNld = retailerUserTesterFactory.create(country = Country.NLD)
        val retailerTokenCan = retailerUserCan.token
        val retailerTokenNld = retailerUserNld.token

        testSetupHelper.createOfflineIdForRetailers(mapOf(retailerTokenCan to "bcd-r", retailerTokenNld to "cde-r"))

        val testBrand = testSetupHelper.createBrand()
        val beer = testSetupHelper.createProductForBrand(
            brandToken = testBrand.token,
            taxonomyType = restrictedTaxonomyType.name,
            name = "Beer",
            images = listOf(Image(url = "https://cdn.faire.com/beer.jpg", type = Image.Type.HERO)),
        )
        val beerProductToken = beer.token

        val productTokens2 = List(10) {
            testSetupHelper.createProductForBrand(brand, taxonomyType = "Coffee Beans").token
        }

        testSetupHelper.createNuxProductsYouMightKnowRecommendations(
            mapOf(
                "bcd-r" to productTokens + beerProductToken,
                "cde-r" to productTokens2 + beerProductToken,
            ),
        )

        val carouselCan = retailerUserCan.getProductPageSDUIComponents(productToken = productToken)
            .carouselNamed(PYMK_WEB_COMPONENT_NAME)!!
        assertThat(carouselCan.productTokens()).containsExactlyInAnyOrderElementsOf(productTokens.map { it.id })
        assertThat(carouselCan.brandTokens()).containsOnly(brand.id)

        val carouselNld = retailerUserNld.getProductPageSDUIComponents(productToken = productToken)
            .carouselNamed(PYMK_WEB_COMPONENT_NAME)!!
        assertThat(carouselNld.productTokens())
            .containsExactlyInAnyOrderElementsOf(productTokens2.map { it.id } + beerProductToken.id)
        assertThat(carouselNld.brandTokens()).containsExactlyInAnyOrder(brand.id, testBrand.token.id)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel is not populated when it is expired for a retailer`() {
        val retailerUser = retailerUserTesterFactory.create()
        val retailerToken = retailerUser.token

        testSetupHelper.createOfflineIdForRetailers(mapOf(retailerToken to "abc"))

        assertThat(retailerUser.pymkCarousel()).isNotNull()

        testSetupHelper.expireNuxProductsYouMightKnowForRetailer(retailerToken)

        assertThat(retailerUser.pymkCarousel()).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel is not populated when there are no recommended products`() {
        val retailerUser = retailerUserTesterFactory.create()
        val retailerToken = retailerUser.token

        // there is no corresponding entry in recommendations
        testSetupHelper.createOfflineIdForRetailers(mapOf(retailerToken to "bcd"))

        assertThat(retailerUser.pymkCarousel()).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel is not populated when there are less than 3 recommended products`() {
        // only has 2 recommended products
        val limitedProductTokens = List(2) {
            testSetupHelper.createProductForBrand(brand, taxonomyType = "Coffee Beans").token
        }
        testSetupHelper.createNuxProductsYouMightKnowRecommendations(mapOf("cde" to limitedProductTokens))

        val retailerUser = retailerUserTesterFactory.create()
        val retailerToken = retailerUser.token

        testSetupHelper.createOfflineIdForRetailers(mapOf(retailerToken to "cde"))

        assertThat(retailerUser.pymkCarousel()).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel is not populated when the retailer signs up before NUX_SIGNAL_APPLICATIONS_PYMK_SIGNUP_CUTOFF`() {
        val retailerUser = retailerUserTesterFactory.create()
        val retailerToken = retailerUser.token

        clock.advance(2, TimeUnit.DAYS)
        settingsMutator.writeSingleValue(NUX_SIGNAL_APPLICATIONS_PYMK_SIGNUP_CUTOFF, clock.currentDateTime())

        testSetupHelper.createOfflineIdForRetailers(mapOf(retailerToken to "abc"))

        assertThat(retailerUser.pymkCarousel()).isNull()
    }

    private fun RetailerUserTester.pymkCarousel(): CarouselComponent? =
        getProductPageSDUIComponents(productToken = productToken).carouselNamed(PYMK_WEB_COMPONENT_NAME)
}
