package com.faire.layout.actions

import com.faire.catalogs.products.ProductEvent
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.events.ImpressionTester
import com.faire.inference.features.FakeStreamingFeatureStoreServiceClient
import com.faire.layout.OnClickEventNames
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.GetLayoutRecommendationSectionRequest
import com.faire.proto.data.LayoutRecommendationSurface
import com.faire.proto.data.Tile
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.rfc3339.Timestamp
import com.faire.search.TestSearchServiceClient
import com.faire.settings.SettingsMutator
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import com.faire.proto.data.RpcProduct as RpcProductProto

@MiskTest(startService = true)
@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class GetLayoutV3RecommendationsSectionActionTest {

    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var streamingFeatureStoreServiceClient: FakeStreamingFeatureStoreServiceClient

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var searchServiceClient: TestSearchServiceClient

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `unknown surface returns view layout with unknown display page`() {
        val response = retailerUser.getLayoutRecommendationsSection(
            GetLayoutRecommendationSectionRequest(
                recommendationSurface = LayoutRecommendationSurface.LAYOUT_RECOMMENDATION_SURFACE_UNKNOWN,
            ),
        )

        assertThat(response.viewLayout).isNotNull()
        assertThat(response.viewLayout!!.loggingData!!.viewDisplayPage)
            .isEqualTo(DisplayPageType.DISPLAY_PAGE_TYPE_UNKNOWN)
    }

    @Test
    fun `orders surface returns empty view when fewer than 3 recently viewed products`() {
        val response = retailerUser.getLayoutRecommendationsSection(
            GetLayoutRecommendationSectionRequest(
                recommendationSurface = LayoutRecommendationSurface.ORDERS,
            ),
        )

        assertThat(response.viewLayout).isNotNull()
        assertThat(response.viewLayout!!.content).isEmpty()
        assertThat(response.viewLayout!!.loggingData!!.viewDisplayPage)
            .isEqualTo(DisplayPageType.SDUI_ORDERS_PAGE)
    }

    @Test
    fun `orders surface does not return recently viewed carousel or record impressions`() {
        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        setClickedProducts(products)

        val response = retailerUser.getLayoutRecommendationsSection(
            GetLayoutRecommendationSectionRequest(
                recommendationSurface = LayoutRecommendationSurface.ORDERS,
            ),
        )

        val viewLayout = response.viewLayout!!
        assertThat(viewLayout.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.SDUI_ORDERS_PAGE)
        assertThat(viewLayout.content).isEmpty()
        assertThat(impressionTester.getImpressionRequests()).isEmpty()
        assertThat(impressionTester.getProductImpressions()).isEmpty()
    }

    @Test
    fun `carts surface returns empty view when fewer than 3 recently viewed products`() {
        val response = retailerUser.getLayoutRecommendationsSection(
            GetLayoutRecommendationSectionRequest(
                recommendationSurface = LayoutRecommendationSurface.CARTS,
            ),
        )

        with(response.viewLayout!!) {
            assertThat(content).isEmpty()
            assertThat(loggingData!!.viewDisplayPage)
                .isEqualTo(DisplayPageType.CART_PAGE)
        }
    }

    @Test
    fun `carts surface returns recently viewed carousel when enough recently viewed products`() {
        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        setClickedProducts(products)

        val response = retailerUser.getLayoutRecommendationsSection(
            GetLayoutRecommendationSectionRequest(
                recommendationSurface = LayoutRecommendationSurface.CARTS,
            ),
        )

        val viewLayout = response.viewLayout!!
        assertThat(viewLayout.loggingData!!.viewDisplayPage).isEqualTo(DisplayPageType.CART_PAGE)
        assertThat(viewLayout.content).hasSize(1)
        val component = viewLayout.content.single().layoutSection!!.components.single()
        with(component) {
            assertThat(loggingData!!.componentName)
                .isEqualTo(OnClickEventNames.CART_PAGE_RECENTLY_VIEWED_PRODUCTS_CAROUSEL)
            assertThat(loggingData!!.componentContainerDefinition!!.productContainerDefinition!!.productSurfaceContainer)
                .isEqualTo(ProductSurfaceContainer.CART_PAGE_RECENTLY_VIEWED_CAROUSEL)
            val tileTokens = carouselComponent!!.tiles
                .map { it.productWithBrandInfoTile!!.product!!.product!!.token }
            assertThat(tileTokens).containsExactlyElementsOf(products.map { it.token.id })
        }
    }

    @Test
    fun `carts surface records impressions`() {
        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        setClickedProducts(products)

        val response = retailerUser.getLayoutRecommendationsSection(
            GetLayoutRecommendationSectionRequest(
                recommendationSurface = LayoutRecommendationSurface.CARTS,
            ),
        )

        val requestId = response.viewLayout!!.loggingData!!.requestId
        assertThat(requestId).isNotNull()

        val impressionRequests = impressionTester.getImpressionRequests()
        assertThat(impressionRequests).hasSize(1)
        with(impressionRequests.single()) {
            assertThat(path).isEqualTo("layout-v3-recommendations-section")
            assertThat(retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(this.requestId).isEqualTo(requestId)
        }

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).hasSize(3)
        assertThat(productImpressions).allSatisfy { impression ->
            assertThat(impression.requestId).isEqualTo(requestId)
            assertThat(impression.retailerToken).isEqualTo(retailerUser.token.id)
            assertThat(impression.path).isEqualTo("layout-v3-recommendations-section")
            assertThat(impression.productSurfaceContainer)
                .isEqualTo(ProductSurfaceContainer.CART_PAGE_RECENTLY_VIEWED_CAROUSEL)
        }
    }

    @ParameterizedTest
    @EnumSource(value = LayoutRecommendationSurface::class, names = ["ORDERS", "CARTS", "POST_ORDER_CONFIRMATION"])
    fun `surface emits renderable product tiles when the renderable tile gate is on`(
        surface: LayoutRecommendationSurface,
    ) {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014, true)

        val tiles = getCarouselTilesForRetailerWithOrders(surface)

        assertThat(tiles).isNotEmpty().allSatisfy { tile ->
            assertThat(tile.renderableProductTile).isNotNull()
            assertThat(tile.productWithBrandInfoTile).isNull()
        }
    }

    @ParameterizedTest
    @EnumSource(value = LayoutRecommendationSurface::class, names = ["ORDERS", "CARTS", "POST_ORDER_CONFIRMATION"])
    fun `surface emits legacy product tiles when the renderable tile gate is off`(
        surface: LayoutRecommendationSurface,
    ) {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_REST_OF_SDUI_261014, false)

        val tiles = getCarouselTilesForRetailerWithOrders(surface)

        assertThat(tiles).isNotEmpty().allSatisfy { tile ->
            assertThat(tile.productWithBrandInfoTile).isNotNull()
            assertThat(tile.renderableProductTile).isNull()
        }
    }

    private fun getCarouselTilesForRetailerWithOrders(surface: LayoutRecommendationSurface): List<Tile> {
        val retailerWithOrders = retailerUserTesterFactory.create(firstOrderAt = clock.currentDateTime().minusDays(7))
        val brand = testSetupHelper.createBrand()
        val products = List(3) { testSetupHelper.createProductForBrand(brand.token) }
        setClickedProducts(products)
        searchServiceClient.addRecommendedRpcProducts(
            products.map { RpcProductProto(token = it.token.id) },
        )

        val response = retailerWithOrders.getLayoutRecommendationsSection(
            GetLayoutRecommendationSectionRequest(recommendationSurface = surface),
        )

        return response.viewLayout!!.content
            .flatMap { it.layoutSection!!.components }
            .flatMap { it.carouselComponent!!.tiles }
    }

    private fun setClickedProducts(products: List<ProductEvent>) {
        streamingFeatureStoreServiceClient.setClickedProducts(
            products.map { product ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(
                        productToken = product.token.id,
                    ),
                    timestamp = Timestamp(clock.currentTimeSeconds()),
                )
            },
        )
    }
}
