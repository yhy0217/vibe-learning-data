package com.faire.layout_compiler.events

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.events.ComponentContainerData
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIImmersiveBrandTileFactory
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.BrandHighlightTile
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentContainerDefinition
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.Tile
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.logging.BrandContainerDefinition
import com.faire.proto.logging.BrandContainerVariant
import com.faire.proto.logging.BrandSurfaceContainer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.retailers.free_shipping.ImpressionSetting.LOG_IMPRESSION_RECORDING_SKIPS_ENABLED
import com.faire.settings.Settings
import com.google.gson.Gson
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutImmersiveBrandTileImpressionsTest {

    private val mockActionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>(relaxed = true)
    private val mockClock = mockk<Clock>()
    private val testImpressionsRecorder = TestImpressionsRecorder()
    private val mockSessionDataProvider = mockk<SessionDataProvider>()
    private val mockSettings = mockk<Settings>()
    private val mockGson = mockk<Gson>(relaxed = true)
    private val mockRequest = mockk<Message<*, *>>()
    private val testRequestId = "test-request-id"

    private val layoutImpressionsRecorder = LayoutImpressionsRecorder(
        actionScopedRequestInformation = mockActionScopedRequestInformation,
        clock = mockClock,
        impressionsRecorder = testImpressionsRecorder,
        sessionDataProvider = mockSessionDataProvider,
        settings = mockSettings,
        gson = mockGson,
    )

    @BeforeEach
    fun setUp() {
        every { mockActionScopedRequestInformation.getIfInScope() } returns null
        every { mockClock.currentTimeMillis() } returns Instant.parse("2023-01-01T00:00:00Z").toEpochMilli()
        every { mockSettings.get(LOG_IMPRESSION_RECORDING_SKIPS_ENABLED) } returns true

        val mockSessionData = mockk<SessionData>()
        every { mockSessionData.visitId } returns "visit-123"
        every { mockSessionData.retailerTokenString } returns "retailer-token"
        every { mockSessionDataProvider.get() } returns mockSessionData
    }

    @Test
    fun `recordImpression records immersive brand tiles as brand impressions and product impressions in both containers`() {
        val component = immersiveComponent(brandTokens = listOf("brand-a", "brand-b"))

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.BRAND_PAGE,
            components = listOf(component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.brandImpressions.map { it.brandToken })
            .containsExactly("brand-a", "brand-b")
        assertThat(testImpressionsRecorder.brandImpressions.map { it.dataFetchCandidateId })
            .containsExactly("brand-impression-brand-a", "brand-impression-brand-b")
        assertThat(testImpressionsRecorder.brandImpressions.map { it.position }).containsExactly(1, 2)
        assertThat(testImpressionsRecorder.storedComponentContainerData).containsExactlyInAnyOrder(
            ComponentContainerData.forBrand(
                brandSurfaceContainer = BrandSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_BRAND_CAROUSEL,
                brandContainerVariant = BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY,
            ),
            ComponentContainerData.forProduct(
                productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS,
                productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
            ),
        )
        val productTilesCall = testImpressionsRecorder.productTilesCalls.single()
        assertThat(productTilesCall.productSurfaceContainer)
            .isEqualTo(ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS)
        assertThat(productTilesCall.tiles.map { it.productToken }).containsExactlyElementsOf(
            listOf("brand-a", "brand-b").flatMap { brand -> (1..3).map { "${brand}_p_$it" } },
        )
        assertThat(productTilesCall.tiles.map { it.brandToken }).containsExactlyElementsOf(
            listOf("brand-a", "brand-b").flatMap { brand -> List(3) { brand } },
        )
        assertThat(productTilesCall.productPositions()).containsExactly(1, 2, 3, 4, 5, 6)
    }

    @Test
    fun `duplicate immersive carousel components record identical brand and product rows`() {
        val component = immersiveComponent(brandTokens = listOf("brand-a", "brand-b"))

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.BRAND_PAGE,
            components = listOf(component, component),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            impressionPagination = LayoutImpressionsRecorder.ImpressionPagination(pageNumber = 2, pageSize = 30),
        )

        val expectedBrandRows = listOf(
            BrandImpressionRow(
                requestId = testRequestId,
                brandToken = "brand-a",
                impressionId = "brand-impression-brand-a",
                position = 1,
                path = "/brand-page-carousels/brand_page_byml",
            ),
            BrandImpressionRow(
                requestId = testRequestId,
                brandToken = "brand-b",
                impressionId = "brand-impression-brand-b",
                position = 2,
                path = "/brand-page-carousels/brand_page_byml",
            ),
        )
        assertThat(
            testImpressionsRecorder.brandImpressions.map { impression ->
                BrandImpressionRow(
                    requestId = impression.requestId,
                    brandToken = impression.brandToken,
                    impressionId = impression.dataFetchCandidateId,
                    position = impression.position,
                    path = impression.path,
                )
            },
        ).containsExactlyElementsOf(expectedBrandRows + expectedBrandRows)

        val expectedProductRows = listOf(
            ProductImpressionRow(
                impressionId = "imp_brand-a_p_1",
                productToken = "brand-a_p_1",
                position = 1,
                productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS,
            ),
            ProductImpressionRow(
                impressionId = "imp_brand-a_p_2",
                productToken = "brand-a_p_2",
                position = 2,
                productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS,
            ),
            ProductImpressionRow(
                impressionId = "imp_brand-a_p_3",
                productToken = "brand-a_p_3",
                position = 3,
                productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS,
            ),
            ProductImpressionRow(
                impressionId = "imp_brand-b_p_1",
                productToken = "brand-b_p_1",
                position = 4,
                productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS,
            ),
            ProductImpressionRow(
                impressionId = "imp_brand-b_p_2",
                productToken = "brand-b_p_2",
                position = 5,
                productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS,
            ),
            ProductImpressionRow(
                impressionId = "imp_brand-b_p_3",
                productToken = "brand-b_p_3",
                position = 6,
                productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS,
            ),
        )
        assertThat(testImpressionsRecorder.productTilesCalls).hasSize(2).allSatisfy { call ->
            assertThat(call.containerName).isNull()
            assertThat(
                call.tiles.zip(call.productPositions()) { tile, position ->
                    ProductImpressionRow(
                        impressionId = tile.impressionId,
                        productToken = tile.productToken,
                        position = position,
                        productSurfaceContainer = call.productSurfaceContainer,
                    )
                },
            ).containsExactlyElementsOf(expectedProductRows)
        }
    }

    @Test
    fun `each immersive carousel is numbered from 1 regardless of surface container or path`() {
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.BRAND_PAGE,
            components = listOf(
                immersiveComponent(brandTokens = listOf("brand-a"), impressionPath = "first_path"),
                immersiveComponent(brandTokens = listOf("brand-b"), impressionPath = "second_path"),
                immersiveComponent(
                    brandTokens = listOf("brand-c"),
                    impressionPath = "first_path",
                    brandSurfaceContainer = BrandSurfaceContainer.SEARCH_BRAND_RESULTS_PRIMARY_RESULTS,
                    productSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_PRODUCTS,
                ),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
        )

        assertThat(testImpressionsRecorder.brandImpressions.map { it.brandToken to it.position })
            .containsExactly("brand-a" to 1, "brand-b" to 1, "brand-c" to 1)
        assertThat(testImpressionsRecorder.positionsByImpressionId()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "imp_brand-a_p_1" to 1,
                "imp_brand-a_p_2" to 2,
                "imp_brand-a_p_3" to 3,
                "imp_brand-b_p_1" to 1,
                "imp_brand-b_p_2" to 2,
                "imp_brand-b_p_3" to 3,
                "imp_brand-c_p_1" to 1,
                "imp_brand-c_p_2" to 2,
                "imp_brand-c_p_3" to 3,
            ),
        )
    }

    @Test
    fun `the carousel is numbered from 1 independently of a paginated product grid on page 2`() {
        recordBrandPage(pageNumber = 2)

        assertThat(testImpressionsRecorder.brandImpressions.map { it.brandToken to it.position })
            .containsExactly("brand-a" to 1, "brand-b" to 2)
        assertThat(testImpressionsRecorder.positionsByImpressionId()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "grid-1" to 1,
                "grid-2" to 2,
                "imp_brand-a_p_1" to 1,
                "imp_brand-a_p_2" to 2,
                "imp_brand-a_p_3" to 3,
                "imp_brand-b_p_1" to 4,
                "imp_brand-b_p_2" to 5,
                "imp_brand-b_p_3" to 6,
            ),
        )
    }

    @Test
    fun `the carousel does not change the positions of the product grid`() {
        recordBrandPage(pageNumber = 2)
        val gridPositionsWithCarousel = testImpressionsRecorder.positionsByImpressionId()
            .filterKeys { it.startsWith("grid-") }
        testImpressionsRecorder.productTilesCalls.clear()

        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.BRAND_PAGE,
            components = listOf(productWrapperComponent("grid-1"), productWrapperComponent("grid-2")),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            impressionPagination = LayoutImpressionsRecorder.ImpressionPagination(pageNumber = 2, pageSize = 30),
        )

        assertThat(gridPositionsWithCarousel).isEqualTo(testImpressionsRecorder.positionsByImpressionId())
    }

    @Test
    fun `the carousel is numbered from 1 on the first page of the product grid too`() {
        recordBrandPage(pageNumber = 1)

        assertThat(testImpressionsRecorder.brandImpressions.map { it.position }).containsExactly(1, 2)
        assertThat(testImpressionsRecorder.positionsByImpressionId()).containsEntry("imp_brand-a_p_1", 1)
            .containsEntry("imp_brand-b_p_3", 6)
            .containsEntry("grid-1", 1)
            .containsEntry("grid-2", 2)
    }

    @Test
    fun `immersive and brand highlight products keep their own position sequences`() {
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.BRAND_PAGE,
            components = listOf(
                brandHighlightComponent(brandToken = "highlight-a", count = 2),
                immersiveComponent(brandTokens = listOf("brand-a", "brand-b")),
                brandHighlightComponent(brandToken = "highlight-b", count = 2),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            impressionPagination = LayoutImpressionsRecorder.ImpressionPagination(pageNumber = 2, pageSize = 30),
        )

        assertThat(testImpressionsRecorder.positionsByImpressionId()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "imp_highlight-a_p_1" to 1,
                "imp_highlight-a_p_2" to 2,
                "imp_highlight-b_p_1" to 3,
                "imp_highlight-b_p_2" to 4,
                "imp_brand-a_p_1" to 1,
                "imp_brand-a_p_2" to 2,
                "imp_brand-a_p_3" to 3,
                "imp_brand-b_p_1" to 4,
                "imp_brand-b_p_2" to 5,
                "imp_brand-b_p_3" to 6,
            ),
        )
    }

    private fun recordBrandPage(pageNumber: Int) {
        layoutImpressionsRecorder.recordImpression(
            displayPage = ComponentDisplayPage.BRAND_PAGE,
            components = listOf(
                productWrapperComponent("grid-1"),
                immersiveComponent(brandTokens = listOf("brand-a", "brand-b")),
                productWrapperComponent("grid-2"),
            ),
            categoryPageIdentifier = null,
            request = mockRequest,
            requestId = testRequestId,
            impressionPagination = LayoutImpressionsRecorder.ImpressionPagination(pageNumber = pageNumber, pageSize = 30),
        )
    }

    private fun productWrapperComponent(impressionId: String): Component = Component(
        loggingData = ComponentLoggingData(
            componentType = "TILE_WRAPPER_COMPONENT",
            componentName = "grid_tile",
        ),
        tileWrapperComponent = TileWrapperComponent(
            tile = Tile(
                productTile = Tile.SduiProductTile(
                    product = LeanProductTile(
                        product = LeanProductTile.LeanProduct(token = "p-$impressionId", impressionId = impressionId),
                    ),
                ),
            ),
        ),
    )

    private fun brandHighlightComponent(brandToken: String, count: Int): Component = Component(
        loggingData = ComponentLoggingData(
            componentType = "TILE_WRAPPER_COMPONENT",
            componentName = "complete_your_cart",
            componentContainerDefinition = ComponentContainerDefinition(
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.HOME_COMPLETE_YOUR_CART_PRODUCTS,
                    productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                ),
            ),
        ),
        tileWrapperComponent = TileWrapperComponent(
            tile = Tile(
                brandHighlightTile = BrandHighlightTile(
                    brandInfo = BrandHighlightTile.BrandInfo(
                        brandToken = brandToken,
                        impressionId = "brand-impression-$brandToken",
                    ),
                    productImages = (1..count).map { index ->
                        BrandHighlightTile.ProductTileImage(
                            productToken = "${brandToken}_p_$index",
                            productImage = Image(token = "i_${brandToken}_$index", url = "https://img/$brandToken/$index.jpg"),
                            impressionId = "imp_${brandToken}_p_$index",
                        )
                    },
                ),
            ),
        ),
    )

    private fun immersiveComponent(
        brandTokens: List<String>,
        impressionPath: String? = null,
        brandSurfaceContainer: BrandSurfaceContainer = BrandSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_BRAND_CAROUSEL,
        productSurfaceContainer: ProductSurfaceContainer = ProductSurfaceContainer.BRAND_PAGE_SIMILAR_BRANDS_PRODUCTS,
    ): Component {
        return Component(
            loggingData = ComponentLoggingData(
                componentType = "CAROUSEL_COMPONENT",
                componentName = "brand_page_byml",
                impressionPath = impressionPath,
                componentContainerDefinition = ComponentContainerDefinition(
                    brandContainerDefinition = BrandContainerDefinition(
                        brandSurfaceContainer = brandSurfaceContainer,
                        brandContainerVariant = BrandContainerVariant.BRAND_CONTAINER_VARIANT_EMPTY,
                    ),
                ),
            ),
            carouselComponent = SDUICarouselComponentFactory.buildSlateCarousel(
                itemsPerView = ResponsiveInt(),
                tiles = brandTokens.mapIndexed { position, brandToken ->
                    SDUIImmersiveBrandTileFactory.buildTile(
                        brandTile = BrandTile(),
                        brandToken = brandToken,
                        mainImage = Image(),
                        brandImpressionId = "brand-impression-$brandToken",
                        insiderLabelTexts = listOf(),
                        productImages = (1..3).map { index ->
                            SDUIImmersiveBrandTileFactory.ProductImageInput(
                                productImage = BrandHighlightTile.ProductTileImage(
                                    productToken = "${brandToken}_p_$index",
                                    productImage = Image(token = "i_${brandToken}_$index", url = "https://img/$brandToken/$index.jpg"),
                                    impressionId = "imp_${brandToken}_p_$index",
                                ),
                                formattedPrice = null,
                                formattedDiscountPrice = null,
                            )
                        },
                        productContainerDefinition = ProductContainerDefinition(
                            productSurfaceContainer = productSurfaceContainer,
                            productContainerVariant = ProductContainerVariant.PRODUCT_CONTAINER_VARIANT_EMPTY,
                        ),
                        tilePosition = position,
                        onView = listOf(),
                        onClick = listOf(),
                    )
                },
            ),
        )
    }

    private data class BrandImpressionRow(
        val requestId: String,
        val brandToken: String,
        val impressionId: String?,
        val position: Int,
        val path: String,
    )

    private data class ProductImpressionRow(
        val impressionId: String?,
        val productToken: String,
        val position: Int,
        val productSurfaceContainer: ProductSurfaceContainer?,
    )
}
