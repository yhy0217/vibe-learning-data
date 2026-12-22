package com.faire.trends.producers

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.TileWrapperComponent
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRENDS)
internal class TrendDetailsPageViewLayoutProducerTest {
    private lateinit var producer: TrendDetailsPageViewLayoutProducer
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>>()
    private val sessionDataProvider = mockk<SessionDataProvider>(relaxed = true)
    private val settings = mockk<Settings>()

    @BeforeEach
    fun setup() {
        every { actionScopedRequestInformation.getIfInScope()?.isMobileApp } returns false
        every {
            settings.get(
                ofType<RetailerSessionData>(),
                eq(MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103),
            )
        } returns false
        producer = TrendDetailsPageViewLayoutProducer(
            requestInformationProvider = actionScopedRequestInformation,
            sessionDataProvider = sessionDataProvider,
            settings = settings,
        )
    }

    @Test
    fun `stats component is at correct index for mobile viewport and tiles are correct width`() {
        val bannerComponent = createMockBannerComponent()
        val tileComponents = createMockTileComponents(15)

        val result = producer.produces(
            requestId = "test-request-id",
            viewInstanceIdentifier = "test-view-id",
            bannerComponent = bannerComponent,
            tileWrapperComponents = tileComponents,
        )

        val layoutConfigs = result.content.first().layoutSection!!.layout!!.flowLayout!!
            .responsiveComponentLayoutConfigs!!.mobileAndAbove

        // Banner + 4 tiles + stats + 11 tiles = 17 total components
        assertThat(layoutConfigs).hasSize(17)

        // Stats component should be at index 5 (0-indexed: banner + 4 tiles)
        val statsComponentConfig = layoutConfigs[5]
        assertThat(statsComponentConfig.componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width)

        // Tile components should have mobile width (1/2)
        val tileConfigs = layoutConfigs.filter { it.componentWidth == ComponentWidths.ONE_HALF.width }
        assertThat(tileConfigs).hasSize(15) // 15 tile components

        // Banner should have full width
        val bannerConfig = layoutConfigs[0]
        assertThat(bannerConfig.componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width)
    }

    @Test
    fun `produces layout with stats component at correct index for tablet viewport`() {
        val bannerComponent = createMockBannerComponent()
        val tileComponents = createMockTileComponents(20)

        val result = producer.produces(
            requestId = "test-request-id",
            viewInstanceIdentifier = "test-view-id",
            bannerComponent = bannerComponent,
            tileWrapperComponents = tileComponents,
        )

        val layoutConfigs = result.content.first().layoutSection!!.layout!!.flowLayout!!
            .responsiveComponentLayoutConfigs!!.tabletAndAbove

        // Banner + 8 tiles + stats + 12 tiles = 22 total components
        assertThat(layoutConfigs).hasSize(22)

        // Stats component should be at index 10 (0-indexed: banner + 8 tiles)
        val statsComponentConfig = layoutConfigs[9]
        assertThat(statsComponentConfig.componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width)

        // Tile components should have tablet width (1/4)
        val tileConfigs = layoutConfigs.filter { it.componentWidth == ComponentWidths.ONE_QUARTER.width }
        assertThat(tileConfigs).hasSize(20) // 20 tile components
    }

    @Test
    fun `produces layout with stats component at correct index for desktop viewport`() {
        val bannerComponent = createMockBannerComponent()
        val tileComponents = createMockTileComponents(25)

        val result = producer.produces(
            requestId = "test-request-id",
            viewInstanceIdentifier = "test-view-id",
            bannerComponent = bannerComponent,
            tileWrapperComponents = tileComponents,
        )

        val layoutConfigs = result.content.first().layoutSection!!.layout!!.flowLayout!!
            .responsiveComponentLayoutConfigs!!.desktopAndAbove

        // Banner + 10 tiles + stats + 15 tiles = 28 total components
        assertThat(layoutConfigs).hasSize(27)

        // Stats component should be at index 11 (0-indexed: banner + 10 tiles)
        val statsComponentConfig = layoutConfigs[11]
        assertThat(statsComponentConfig.componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width)

        // Tile components should have desktop width (1/5)
        val tileConfigs = layoutConfigs.filter { it.componentWidth == ComponentWidths.ONE_FIFTH.width }
        assertThat(tileConfigs).hasSize(25) // 25 tile components
    }

    @Test
    fun `produces layout with stats component at correct index for xlarge desktop viewport`() {
        val bannerComponent = createMockBannerComponent()
        val tileComponents = createMockTileComponents(30)

        val result = producer.produces(
            requestId = "test-request-id",
            viewInstanceIdentifier = "test-view-id",
            bannerComponent = bannerComponent,
            tileWrapperComponents = tileComponents,
        )

        val layoutConfigs = result.content.first().layoutSection!!.layout!!.flowLayout!!
            .responsiveComponentLayoutConfigs!!.xLargeAndAbove

        // Banner + 12 tiles + stats + 18 tiles = 32 total components
        assertThat(layoutConfigs).hasSize(32)

        // Stats component should be at index 13 (0-indexed: banner + 12 tiles)
        val statsComponentConfig = layoutConfigs[13]
        assertThat(statsComponentConfig.componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width)

        // Tile components should have xlarge desktop width (1/6)
        val tileConfigs = layoutConfigs.filter { it.componentWidth == ComponentWidths.ONE_SIXTH.width }
        assertThat(tileConfigs).hasSize(30) // 30 tile components
    }

    @Test
    fun `handles empty tile components list`() {
        val bannerComponent = createMockBannerComponent()

        val result = producer.produces(
            requestId = "test-request-id",
            viewInstanceIdentifier = "test-view-id",
            bannerComponent = bannerComponent,
            tileWrapperComponents = listOf(),
        )

        val mobileConfigs = result.content.first().layoutSection!!.layout!!.flowLayout!!
            .responsiveComponentLayoutConfigs!!.mobileAndAbove

        // Should have banner + stats component (at index 1 since no tiles to move past)
        assertThat(mobileConfigs).hasSize(2)
        assertThat(mobileConfigs[0].componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width) // banner
        assertThat(mobileConfigs[1].componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width) // stats
    }

    @Test
    fun `handles null banner component`() {
        val tileComponents = createMockTileComponents(10)

        val result = producer.produces(
            requestId = "test-request-id",
            viewInstanceIdentifier = "test-view-id",
            bannerComponent = null,
            tileWrapperComponents = tileComponents,
        )

        val mobileConfigs = result.content.first().layoutSection!!.layout!!.flowLayout!!
            .responsiveComponentLayoutConfigs!!.mobileAndAbove

        val indexOfStatsComponent = result.content.first().layoutSection!!.components.indexOfFirst { it.clientDrivenComponent != null }

        // Should have 4 tiles + stats + 6 tiles = 11 components (no banner)
        assertThat(mobileConfigs[4].componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width)
        assertThat(mobileConfigs[4].componentIndex).isEqualTo(indexOfStatsComponent)
        assertThat(mobileConfigs).hasSize(11)
    }

    @Test
    fun `stats component placement works with fewer tiles than threshold`() {
        val bannerComponent = createMockBannerComponent()
        val tileComponents = createMockTileComponents(3) // Only 3 tiles, less than mobile threshold of 5

        val result = producer.produces(
            requestId = "test-request-id",
            viewInstanceIdentifier = "test-view-id",
            bannerComponent = bannerComponent,
            tileWrapperComponents = tileComponents,
        )

        val mobileConfigs = result.content.first().layoutSection!!.layout!!.flowLayout!!
            .responsiveComponentLayoutConfigs!!.mobileAndAbove

        // Should have banner + 3 tiles + stats = 5 components
        assertThat(mobileConfigs).hasSize(5)

        // Stats component should be at index 3 (0-indexed: banner + 2 tiles)
        val statsComponentConfig = mobileConfigs[3]
        assertThat(statsComponentConfig.componentWidth).isEqualTo(ComponentWidths.FULL_WIDTH.width)
    }

    private fun createMockBannerComponent(): Component {
        return Component(
            loggingData = ComponentLoggingData(
                requestId = "test-request-id",
                componentType = "BANNER",
            ),
        )
    }

    private fun createMockTileComponents(count: Int): List<Component> {
        return (1..count).map { index ->
            val mockTileWrapperComponent = mockk<TileWrapperComponent>()
            every { mockTileWrapperComponent.toString() } returns "TileWrapperComponent-$index"
            every { mockTileWrapperComponent.tile } returns null

            Component(
                loggingData = ComponentLoggingData(
                    requestId = "test-request-id",
                    componentType = "TILE_WRAPPER",
                ),
                tileWrapperComponent = mockTileWrapperComponent,
            )
        }
    }
}
