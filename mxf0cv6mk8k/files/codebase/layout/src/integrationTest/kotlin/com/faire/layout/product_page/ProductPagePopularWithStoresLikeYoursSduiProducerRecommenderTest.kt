package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.OnClickEventNames.GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.pdp.ProductPageSetting.PDP_CAROUSEL_TILE_PARITY_XP_261022
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.Component
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.RetailerNuxGeo
import com.faire.proto.data.Spacing
import com.faire.retailers.nux.NuxSetting.RETAILER_NUX_GEO
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val COMPONENT_NAME = "product_page_$GOOGLE_STORE_TYPE_BASED_CAROUSEL_SUFFIX"
private const val GOOGLE_STORE_TYPE = "clothing store"

/**
 * Real-page coverage for [ProductPagePopularWithStoresLikeYoursSduiProducerRecommender] on the
 * native SDUI product page: the carousel chrome and the
 * [ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929] tile arm, which is only reachable through
 * this producer path.
 */
@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductPagePopularWithStoresLikeYoursSduiProducerRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brandToken: String
    private lateinit var currentProductToken: Token<PRODUCT>
    private lateinit var recommendedProductTokens: List<Token<PRODUCT>>

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        settingsMutator.writeSingleValue(PDP_CAROUSEL_TILE_PARITY_XP_261022, false)
        settingsMutator.writeConfiguration(RETAILER_NUX_GEO) {
            segments {
                countryGroup(CountryGroup.NORTH_AMERICA) { directValue { RetailerNuxGeo.NA } }
                default { directValue { RetailerNuxGeo.RETAILER_NUX_GEO_UNKNOWN } }
            }
        }

        val brand = testSetupHelper.createBrand()
        brandToken = brand.token.id
        recommendedProductTokens = List(12) { testSetupHelper.createProductForBrand(brand.token).token }
        testSetupHelper.createNuxGoogleStoreTypeRecommendations(
            mapOf(GOOGLE_STORE_TYPE to mapOf(RetailerNuxGeo.NA to recommendedProductTokens)),
        )

        currentProductToken = testSetupHelper.createProductForBrand(testSetupHelper.createBrand().token).token

        retailerUser = retailerUserTesterFactory.create(country = Country.USA)
        testSetupHelper.createRetailerGoogleStoreTypeMapping(mapOf(retailerUser.token.id to GOOGLE_STORE_TYPE))

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `renders the carousel on the SDUI product page with the product-page chrome`() {
        val component = sduiComponent()!!
        val carousel = component.carouselComponent!!

        assertThat(carousel.title?.text).isEqualTo("Popular with stores like yours")
        assertThat(legacyProductTokens(carousel))
            .containsExactlyInAnyOrderElementsOf(recommendedProductTokens.map { it.id })
        assertThat(carousel.style?.navigationControl)
            .isEqualTo(NavigationControl.DEFAULT_PRIMARY_NAVIGATION_CONTROL)
        assertThat(carousel.style?.tileWidth?.fractional?.responsiveTilesPerSlide?.xLargeAndAbove).isNull()
        assertThat(component.style?.responsiveHorizontalSpacing?.tabletAndAbove).isEqualTo(Spacing.R)
        assertThat(component.style?.responsiveHorizontalSpacing?.desktopAndAbove).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel emits renderable tiles with per-tile brand info when the evaluate experiment is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, true)

        val carousel = sduiComponent()!!.carouselComponent!!

        assertThat(carousel.tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo!!.brandToken).isEqualTo(brandToken)
        }
        assertThat(carousel.tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .containsExactlyInAnyOrderElementsOf(recommendedProductTokens.map { it.id })
        assertThat(carousel.title?.text).isEqualTo("Popular with stores like yours")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel is not rendered when fewer than ten products are recommended`() {
        testSetupHelper.createNuxGoogleStoreTypeRecommendations(
            mapOf(GOOGLE_STORE_TYPE to mapOf(RetailerNuxGeo.NA to recommendedProductTokens.take(6))),
        )

        assertThat(sduiComponent()).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel leaves out the product being viewed`() {
        val viewedRecommendation = recommendedProductTokens.first()

        val carousel = sduiComponent(productToken = viewedRecommendation)!!.carouselComponent!!

        assertThat(legacyProductTokens(carousel))
            .isNotEmpty()
            .doesNotContain(viewedRecommendation.id)
            .containsExactlyInAnyOrderElementsOf(recommendedProductTokens.drop(1).map { it.id })
    }

    private fun sduiComponent(productToken: Token<PRODUCT> = currentProductToken): Component? {
        return retailerUser
            .getProductPageSDUIComponents(productToken = productToken)
            .getComponentByName(COMPONENT_NAME)
    }

    private fun legacyProductTokens(carousel: CarouselComponent): List<String> {
        return carousel.tiles.mapNotNull { tile ->
            tile.productWithBrandInfoTile?.product?.product?.token ?: tile.productTile?.product?.product?.token
        }
    }
}
