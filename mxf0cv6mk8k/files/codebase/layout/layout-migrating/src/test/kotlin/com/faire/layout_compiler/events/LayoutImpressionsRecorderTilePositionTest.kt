package com.faire.layout_compiler.events

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.events.BrandImpression
import com.faire.events.ImpressionsRecorder
import com.faire.events.RecordableProductTile
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.BrandTile
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.Tile
import com.faire.proto.data.TileWrapperComponent
import com.squareup.wire.Message
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BRAND_COMPONENT_NAME = "brand_grid"
private const val OTHER_BRAND_COMPONENT_NAME = "other_brand_carousel"
private const val PAGE_NUMBER = 2
private const val PAGE_SIZE = 30

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class LayoutImpressionsRecorderTilePositionTest {
    private val recordedBrandImpressions = mutableListOf<BrandImpression>()
    private val recordedProductPositions = mutableListOf<Pair<String?, Int?>>()
    private val impressionsRecorder = mockk<ImpressionsRecorder>(relaxed = true) {
        every { filterAndRecordBrandImpressions(any()) } answers {
            recordedBrandImpressions.addAll(firstArg<List<BrandImpression>>())
        }
        every {
            recordProductTileImpressions(
                tiles = any(),
                recordedImpressionRequest = any(),
                containerName = any(),
                overridePositionsByImpressionId = any(),
                productSurfaceContainer = any(),
                productContainerVariant = any(),
                originatingDataFetchIdByImpressionId = any(),
                originatingDataFetchV2IdByImpressionId = any(),
                postSlottingCandidateSetIdByImpressionId = any(),
            )
        } answers {
            val positions = arg<Map<String, Int>>(3)
            recordedProductPositions.addAll(
                firstArg<List<RecordableProductTile>>().map { it.impressionId to positions[it.impressionId] },
            )
        }
    }
    private val sessionData = mockk<SessionData>(relaxed = true)

    private val layoutImpressionsRecorder = LayoutImpressionsRecorder(
        actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
            every { getIfInScope() } returns null
        },
        clock = mockk<Clock> { every { currentTimeMillis() } returns 0L },
        impressionsRecorder = impressionsRecorder,
        sessionDataProvider = mockk<SessionDataProvider> { every { get() } returns sessionData },
        settings = mockk(relaxed = true),
        gson = mockk(relaxed = true),
    )

    @Test
    fun `brand tiles are numbered across the components of a container`() {
        record(
            components = listOf(
                brandTileWrapperComponent("b_1"),
                brandTileWrapperComponent("b_2"),
                brandCarouselComponent(listOf("b_3", "b_4")),
            ),
        )

        assertThat(recordedBrandImpressions.map { it.brandToken to it.position })
            .containsExactly("b_1" to 1, "b_2" to 2, "b_3" to 3, "b_4" to 4)
    }

    @Test
    fun `brand positions restart for each container`() {
        record(
            components = listOf(
                brandCarouselComponent(listOf("b_1", "b_2")),
                brandCarouselComponent(listOf("b_3", "b_4"), componentName = OTHER_BRAND_COMPONENT_NAME),
            ),
        )

        assertThat(recordedBrandImpressions.map { it.brandToken to it.position })
            .containsExactly("b_1" to 1, "b_2" to 2, "b_3" to 1, "b_4" to 2)
    }

    @Test
    fun `product and brand tiles in a container are numbered separately`() {
        record(
            components = listOf(
                productTileWrapperComponent("p_1"),
                brandTileWrapperComponent("b_1"),
                productTileWrapperComponent("p_2"),
                brandCarouselComponent(listOf("b_2", "b_3")),
            ),
        )

        assertThat(recordedProductPositions).containsExactly("impression_p_1" to 1, "impression_p_2" to 2)
        assertThat(recordedBrandImpressions.map { it.brandToken to it.position })
            .containsExactly("b_1" to 1, "b_2" to 2, "b_3" to 3)
    }

    @Test
    fun `a chunked product grid counts throughout while each brand carousel between chunks counts from 1`() {
        record(
            components = listOf(
                productTileWrapperComponent("p_1"),
                productTileWrapperComponent("p_2"),
                brandCarouselComponent(listOf("b_1", "b_2")),
                brandCarouselComponent(listOf("b_3", "b_4"), componentName = OTHER_BRAND_COMPONENT_NAME),
                productTileWrapperComponent("p_3"),
                productTileWrapperComponent("p_4"),
            ),
        )

        assertThat(recordedProductPositions).containsExactly(
            "impression_p_1" to 1,
            "impression_p_2" to 2,
            "impression_p_3" to 3,
            "impression_p_4" to 4,
        )
        assertThat(recordedBrandImpressions.map { it.brandToken to it.position })
            .containsExactly("b_1" to 1, "b_2" to 2, "b_3" to 1, "b_4" to 2)
    }

    @Test
    fun `repeated brand impression ids in a container keep their first position`() {
        val viewportCopy = brandCarouselComponent(listOf("b_1", "b_2"))

        record(components = listOf(viewportCopy, viewportCopy, brandTileWrapperComponent("b_3")))

        assertThat(recordedBrandImpressions.map { it.brandToken to it.position })
            .containsExactly("b_1" to 1, "b_2" to 2, "b_1" to 1, "b_2" to 2, "b_3" to 3)
    }

    @Test
    fun `brand tiles without an impression id keep their position within the component`() {
        record(components = listOf("b_1", "b_2").map { brandTileWrapperComponent(it, impressionId = null) })

        assertThat(recordedBrandImpressions.map { it.brandToken to it.position })
            .containsExactly("b_1" to 1, "b_2" to 1)
    }

    @Test
    fun `home feed numbers products across the feed from the page offset and leaves brand positions per component`() {
        record(
            displayPage = ComponentDisplayPage.HOMEPAGE,
            components = listOf(
                productTileWrapperComponent("p_1"),
                brandCarouselComponent(listOf("b_1", "b_2")),
                productTileWrapperComponent("p_2"),
                brandCarouselComponent(listOf("b_3"), componentName = OTHER_BRAND_COMPONENT_NAME),
            ),
        )

        assertThat(recordedProductPositions).containsExactly("impression_p_1" to 31, "impression_p_2" to 32)
        assertThat(recordedBrandImpressions.map { it.brandToken to it.position })
            .containsExactly("b_1" to 1, "b_2" to 2, "b_3" to 1)
    }

    private fun record(
        components: List<Component>,
        displayPage: ComponentDisplayPage = ComponentDisplayPage.CATEGORY_PAGE,
    ) {
        layoutImpressionsRecorder.recordImpression(
            displayPage = displayPage,
            components = components,
            categoryPageIdentifier = null,
            request = mockk<Message<*, *>>(),
            requestId = "request-id",
            impressionPagination = LayoutImpressionsRecorder.ImpressionPagination(
                pageNumber = PAGE_NUMBER,
                pageSize = PAGE_SIZE,
            ),
        )
    }

    private fun brandCarouselComponent(
        brandTokens: List<String>,
        componentName: String = BRAND_COMPONENT_NAME,
    ): Component {
        return Component(
            loggingData = ComponentLoggingData(componentType = "CAROUSEL_COMPONENT", componentName = componentName),
            carouselComponent = SDUICarouselComponentFactory.buildSlateCarousel(
                itemsPerView = ResponsiveInt(),
                tiles = brandTokens.map { Tile(brandTile = Tile.SduiBrandTile(brand = brandTile(it))) },
            ),
        )
    }

    private fun brandTileWrapperComponent(
        brandToken: String,
        impressionId: String? = "impression_$brandToken",
    ): Component {
        return tileWrapperComponent(
            Tile(brandTile = Tile.SduiBrandTile(brand = brandTile(brandToken, impressionId))),
        )
    }

    private fun productTileWrapperComponent(productToken: String): Component {
        return tileWrapperComponent(
            Tile(
                productTile = Tile.SduiProductTile(
                    product = LeanProductTile(
                        product = LeanProductTile.LeanProduct(
                            token = productToken,
                            impressionId = "impression_$productToken",
                        ),
                    ),
                ),
            ),
        )
    }

    private fun tileWrapperComponent(tile: Tile): Component {
        return Component(
            loggingData = ComponentLoggingData(
                componentType = "TILE_WRAPPER_COMPONENT",
                componentName = BRAND_COMPONENT_NAME,
            ),
            tileWrapperComponent = TileWrapperComponent(tile = tile),
        )
    }

    private fun brandTile(brandToken: String, impressionId: String? = "impression_$brandToken"): BrandTile {
        return BrandTile(token = brandToken, impressionId = impressionId)
    }
}
