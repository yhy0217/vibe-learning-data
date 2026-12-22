package com.faire.layout.see_more

import com.faire.catalogs.products.ProductEvent
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.LayoutHomeFeedSettings.HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022
import com.faire.layout.OnClickEventNames.RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
import com.faire.layout.OnClickEventNames.SEE_MORE_RECENTLY_VIEWED
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.getComponents
import com.faire.layout.retailer_homepage.HomepageLayoutGenerator
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.proto.data.Spacing
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.rfc3339.Timestamp
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.SEE_MORE_PAGE)
@MiskTest(startService = true)
internal class SeeMoreRecentlyViewedSduiRecommenderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var homepageLayoutGenerator: HomepageLayoutGenerator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, false)
        settingsMutator.writeSingleValue(HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022, false)
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Recently viewed returns an sdui component`() {
        val products = setUpRecentlyViewedProducts(7)
        refreshHomepageForRetailer()

        val component = retailerUser.getSeeMoreViewLayout(
            seeMoreType = SeeMoreRecommenderType.RECENTLY_VIEWED.value.toString(),
        ).getComponents().first()

        assertThat(component.loggingData!!.componentName).isEqualTo(SEE_MORE_RECENTLY_VIEWED)
        assertThat(
            component.gridComponent!!.tiles.map { it.productWithBrandInfoTile!!.product!!.product!!.token },
        ).isEqualTo(products.reversed().map { it.token.id })

        assertCorrectSeeMoreStyling(titleText = "Recently viewed", seeMoreComponent = component)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Recently viewed grid emits renderable product tiles when the home experiment is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, true)
        val products = setUpRecentlyViewedProducts(7)
        refreshHomepageForRetailer()

        val component = retailerUser.getSeeMoreViewLayout(
            seeMoreType = SeeMoreRecommenderType.RECENTLY_VIEWED.value.toString(),
        ).getComponents().first()

        val tiles = component.gridComponent!!.tiles
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo).isNotNull()
        }
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .isEqualTo(products.reversed().map { it.token.id })

        assertCorrectSeeMoreStyling(titleText = "Recently viewed", seeMoreComponent = component)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Recently viewed page reflects all clicked products from streaming data store, but homepage only shows 6`() {
        val products = setUpRecentlyViewedProducts(7)
        val homepageComponent = refreshedAndGetComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)

        with(homepageComponent!!) {
            assertThat(layoutElement).isNull()
            assertThat(carouselComponent!!.title!!.text).isEqualTo("Recently viewed")
            assertThat(carouselComponent!!.tiles).hasSize(6)
            assertThat(carouselComponent!!.tiles.map { it.productTile!!.product!!.product!!.token })
                .containsExactlyElementsOf(products.reversed().take(6).map { it.token.id })
            assertThat(carouselComponent!!.ctaButton!!.text).isEqualTo("Shop all")
        }

        val component = retailerUser.getSeeMoreViewLayout(
            seeMoreType = SeeMoreRecommenderType.RECENTLY_VIEWED.value.toString(),
        ).getComponents().first()

        assertThat(
            component.gridComponent!!.tiles.map { it.productWithBrandInfoTile!!.product!!.product!!.token },
        ).isEqualTo(products.reversed().map { it.token.id })

        assertCorrectSeeMoreStyling(titleText = "Recently viewed", seeMoreComponent = component)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Recently viewed page has default spacing when grid immersion setting is disabled`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, false)
        setUpRecentlyViewedProducts(7)
        refreshedAndGetComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)

        val viewLayout = retailerUser.getSeeMoreViewLayout(
            seeMoreType = SeeMoreRecommenderType.RECENTLY_VIEWED.value.toString(),
        )

        assertThat(
            viewLayout.content.first().style?.responsiveHorizontalPadding,
        ).isEqualTo(
            ResponsiveSpacing(
                desktopAndAbove = Spacing.XXL,
                tabletAndAbove = Spacing.XL,
                mobileAndAbove = Spacing.R,
            ),
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Recently viewed page has reduced spacing when grid immersion setting is enabled`() {
        settingsMutator.writeSingleValue(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103, true)
        setUpRecentlyViewedProducts(7)
        refreshedAndGetComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)

        val viewLayout = retailerUser.getSeeMoreViewLayout(
            seeMoreType = SeeMoreRecommenderType.RECENTLY_VIEWED.value.toString(),
        )

        assertThat(
            viewLayout.content.first().style?.responsiveHorizontalPadding,
        ).isEqualTo(ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE))
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Recently viewed cta not shown if not enough products`() {
        setUpRecentlyViewedProducts(4)
        val homepageComponent = refreshedAndGetComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)

        with(homepageComponent!!) {
            assertThat(carouselComponent!!.ctaButton).isNull()
        }

        val components = retailerUser.getSeeMoreViewLayout(
            seeMoreType = SeeMoreRecommenderType.RECENTLY_VIEWED.value.toString(),
        ).getComponents()

        assertThat(components).isEmpty()
    }

    private fun setUpRecentlyViewedProducts(numProducts: Int): List<ProductEvent> {
        val products = buildProducts(numProducts)
        streamingFeatureStoreServiceClient.setClickedProducts(
            products.reversed().map { product ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )
        return products
    }

    private fun buildProducts(numProducts: Int): List<ProductEvent> {
        return (1..numProducts).map {
            val brand = testSetupHelper.createBrand()
            testSetupHelper.createProductForBrand(brand.token)
        }
    }

    private fun refreshHomepageForRetailer() {
        retailerUser.inSession {
            homepageLayoutGenerator.generateLayoutElements(
                identifier = retailerUser.token.id,
                isAsyncGeneration = false,
            )
        }
        clock.advance(2, TimeUnit.MINUTES)
    }

    private fun refreshedAndGetComponentByName(componentName: String): Component? {
        refreshHomepageForRetailer()
        return retailerUser.getHomepageSDUIViewLayout().getComponentByName(componentName)
    }

    private fun assertCorrectSeeMoreStyling(titleText: String, seeMoreComponent: Component) {
        with(seeMoreComponent.style!!) {
            assertThat(backgroundColor).isNull()
            assertThat(topSpacing).isNull()
            assertThat(bottomSpacing).isNull()
            assertThat(horizontalSpacing).isNull()
            assertThat(contentWidth).isEqualTo(ContentWidth.DESKTOP_XLARGE)
        }
        with(seeMoreComponent.gridComponent!!) {
            assertThat(style!!.rowSpacing).isEqualTo(Spacing.L)
            assertThat(style!!.columnSpacing).isEqualTo(Spacing.R)
            assertThat(title!!.text).isEqualTo(titleText)
            assertThat(ctaElement).isNull()
        }
    }
}
