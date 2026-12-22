package com.faire.layout.homepage

import com.faire.catalogs.products.ProductEvent
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.LayoutHomeFeedSettings.HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022
import com.faire.layout.OnClickEventNames.RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.carouselCopy
import com.faire.layout.carouselProductTokens
import com.faire.layout.getComponentByName
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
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

/**
 * Integration coverage for [RecentlyViewedProductsSduiRecommenderV2].
 */
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class RecentlyViewedProductsSduiRecommenderIntegrationTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var testProducts: List<ProductEvent>
    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, false)
        settingsMutator.writeSingleValue(HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022, false)

        val testBrands = (1..20).map { testSetupHelper.createBrand() }
        testProducts = testBrands.map { testSetupHelper.createProductForBrand(it.token) }
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `modern path renders recently viewed carousel from streaming clicks`() {
        val visitProducts = testProducts.subList(3, 10).reversed()
        setStreamingClickedProducts(visitProducts)

        val component = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)!!

        assertThat(component.carouselProductTokens())
            .isEqualTo(visitProducts.take(6).map { it.token.id })
        assertThat(component.carouselCopy()["title"]).isNotNull()
        assertThat(component.carouselComponent!!.ctaButton!!.text).isEqualTo("Shop all")
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `carousel emits renderable product tiles when the home experiment is enabled`() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, true)
        val visitProducts = testProducts.subList(3, 10).reversed()
        setStreamingClickedProducts(visitProducts)

        val component = retailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)!!

        val tiles = component.carouselComponent!!.tiles
        assertThat(tiles).allSatisfy { tile ->
            assertThat(tile.productTile).isNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
            assertThat(tile.renderableProductTile!!.brandInfo).isNotNull()
        }
        assertThat(tiles.map { it.renderableProductTile!!.metadata!!.productToken })
            .isEqualTo(visitProducts.take(6).map { it.token.id })
        // Carousel chrome is tile-shape independent.
        assertThat(component.carouselCopy()["title"]).isNotNull()
        assertThat(component.carouselComponent!!.ctaButton!!.text).isEqualTo("Shop all")
    }

    private fun setStreamingClickedProducts(products: List<ProductEvent>) {
        streamingFeatureStoreServiceClient.setClickedProducts(
            products.map { product ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(
                        productToken = product.token.id,
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )
    }
}
