package com.faire.layout.homepage

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.TestRandoms
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.CoreLayoutSetting.HOMEPAGE_IMPROVED_RELEVANCE_SHUFFLING
import com.faire.layout.LayoutHomeFeedSettings.HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022
import com.faire.layout.OnClickEventNames.RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.getComponentByName
import com.faire.layout.getComponents
import com.faire.layout.retailer_homepage.HomepageLayoutGenerator
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.ComponentRecommenderDataDynamoProvider
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929
import com.faire.proto.data.ConfigurableHomepageImprovedRelevanceShufflingSetting
import com.faire.proto.data.ConfigurableHomepageImprovedRelevanceShufflingSetting.Params
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingCartedProduct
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
import java.time.Duration

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
@MiskTest(startService = true)
internal class RecentlyViewedProductsLayoutRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var randoms: TestRandoms

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var homepageLayoutGenerator: HomepageLayoutGenerator

    @Inject
    private lateinit var componentDynamoDataProvider: ComponentRecommenderDataDynamoProvider

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var testBrands: List<BrandEvent>
    private lateinit var testProducts: List<ProductEvent>
    private lateinit var oldRetailerUser: RetailerUserTester
    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(SDUI_SLATE_CAROUSEL_261006, false)
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_HOME_260929, false)
        settingsMutator.writeSingleValue(HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022, false)

        testBrands = (1..20).map { testSetupHelper.createBrand() }
        testProducts = testBrands.map { testSetupHelper.createProductForBrand(it.token) }

        oldRetailerUser = retailerUserTesterFactory.create()
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `Shuffling is removed`() {
        val visitProducts = testProducts.subList(3, 6)
        setStreamingClickedProducts(visitProducts)

        // Force the shuffling logic to work
        settingsMutator.writeSingleValue(
            HOMEPAGE_IMPROVED_RELEVANCE_SHUFFLING,
            ConfigurableHomepageImprovedRelevanceShufflingSetting(
                productCarousels = Params(2.0, 150.0),
            ),
        )
        randoms.enqueueNextDoubleValues(*DoubleArray(120) { 200.0 - it })

        val firstComponent = oldRetailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)!!

        val firstProductTokens = firstComponent.carouselComponent!!.tiles.map {
            it.productTile!!.product!!.product!!.token
        }
        clock.advance(Duration.ofHours(1))
        val secondComponent = oldRetailerUser.getHomepageSDUIViewLayout()
            .getComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)!!
        val secondProductTokens = secondComponent.carouselComponent!!.tiles.map {
            it.productTile!!.product!!.product!!.token
        }

        // Verify that the order stays the same across multiple calls (shuffling is removed)
        assertThat(firstProductTokens).containsExactlyElementsOf(secondProductTokens)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `Recently viewed carousel reflects clicked products from streaming data store`() {
        oldRetailerUser.inSession {
            homepageLayoutGenerator.generateLayoutElements(
                identifier = oldRetailerUser.token.id,
                isAsyncGeneration = false,
            )
        }
        val dynamoStoredData = componentDynamoDataProvider.list(
            identifier = oldRetailerUser.token.id,
            displayPage = ComponentDisplayPage.HOMEPAGE,
            platforms = setOf(null),
        )
        val recentlyViewedOfflineData = dynamoStoredData.filterIsInstance<RecentlyViewedProductsSduiDataV2>()
        assertThat(recentlyViewedOfflineData).hasSize(1)
        assertThat(recentlyViewedOfflineData.single().recoveryKeys).isEmpty()

        // Without any product clicks/views, this carousel does not show up on homepage
        val layoutElementsWithoutClicks = oldRetailerUser.getHomepageSDUIViewLayout().getComponents()
        assertThat(layoutElementsWithoutClicks.map { it.loggingData!!.componentName }).doesNotContain(
            RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN,
        )

        // Fire some clicked product events
        val visitProducts = testProducts.subList(3, 10).reversed()
        setStreamingClickedProducts(visitProducts)

        // Without running homepage regen, streaming data is reflected but capped at the carousel max (6)
        val layoutElementsWithClicks = oldRetailerUser.getHomepageSDUIViewLayout().getComponents()
        val recentlyViewedComponent = layoutElementsWithClicks.single {
            it.loggingData!!.componentName == RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN
        }
        with(recentlyViewedComponent) {
            assertThat(carouselComponent!!.tiles.map { it.productTile!!.product!!.product!!.token }).isEqualTo(
                visitProducts.take(6).map { it.token.id },
            )
            assertThat(carouselComponent!!.ctaButton!!.text).isEqualTo("Shop all")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `recently ordered products are filtered out when setting is on`() {
        val visitProducts = testProducts.subList(0, 6)
        setStreamingClickedProducts(visitProducts)
        val orderedProductToken = setOrderedProduct(testProducts[4], Timestamp(clock.currentTimeSeconds()))

        val component = retailerUser.getHomepageSDUIViewLayout().getComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)!!
        with(component) {
            assertThat(carouselComponent!!.tiles.map { it.productTile!!.product!!.product!!.token })
                .containsExactlyInAnyOrderElementsOf(visitProducts.map { it.token.toString() } - orderedProductToken)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `if all recently viewed products are recently ordered carousel does not show up`() {
        val retailerUser = retailerUserTesterFactory.create()
        val visitProducts = testProducts.subList(0, 3)
        setStreamingClickedProducts(visitProducts)

        setOrderedProduct(testProducts[0], Timestamp(clock.currentTimeSeconds()))

        assertThat(retailerUser.getHomepageSDUIViewLayout().getComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `ordered products older than 14 days are not filtered out`() {
        val visitProducts = testProducts.subList(0, 6)
        setStreamingClickedProducts(visitProducts)
        setOrderedProduct(testProducts[4], Timestamp(clock.currentTimeSeconds() - 15 * 24 * 3600))

        val component = retailerUser.getHomepageSDUIViewLayout().getComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)!!
        with(component) {
            assertThat(carouselComponent!!.tiles.map { it.productTile!!.product!!.product!!.token })
                .containsExactlyInAnyOrderElementsOf(visitProducts.map { it.token.toString() })
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `streaming clicks can be filtered`() {
        val orderedProductToken = setOrderedProduct(testProducts.first(), Timestamp(clock.currentTimeSeconds()))

        val visitProducts = testProducts.subList(0, 5).reversed()
        setStreamingClickedProducts(visitProducts)
        val visitProductTokens = visitProducts.map { it.token.toString() }

        val component = retailerUser.getHomepageSDUIViewLayout().getComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)!!
        with(component) {
            assertThat(carouselComponent!!.tiles.map { it.productTile!!.product!!.product!!.token })
                .containsExactlyInAnyOrderElementsOf(visitProductTokens - orderedProductToken)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `ordered product not in recently viewed does not affect carousel`() {
        val visitProducts = testProducts.subList(1, 7)
        setStreamingClickedProducts(visitProducts)
        setOrderedProduct(testProducts[0], Timestamp(clock.currentTimeSeconds()))

        val component = retailerUser.getHomepageSDUIViewLayout().getComponentByName(RECENTLY_VISITED_PRODUCTS_JUMP_BACK_IN)!!
        with(component) {
            assertThat(carouselComponent!!.tiles.map { it.productTile!!.product!!.product!!.token })
                .containsExactlyInAnyOrderElementsOf(visitProducts.map { it.token.toString() })
        }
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

    private fun setOrderedProduct(product: ProductEvent, timestamp: Timestamp): String {
        streamingFeatureStoreServiceClient.setCartedProducts(
            listOf(
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = product.token.toString(),
                        taxonomyTypeToken = product.taxonomyTypeToken?.id,
                        isCheckedOut = true,
                    ),
                    timestamp = timestamp,
                ),
            ),
        )
        return product.token.toString()
    }
}
