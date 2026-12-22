package com.faire.trends.producers

import com.faire.common.subList
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.SDUISectionFactory
import com.faire.layout.generateLayoutID
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.ClientDrivenComponent
import com.faire.proto.data.ClientDrivenComponent.Variant
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.SectionLoggingData
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLoggingData
import com.faire.proto.data.WebClientSize
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TRENDS_BY_THE_NUMBERS = "TRENDS_BY_THE_NUMBERS"
private const val MOBILE_TILES_PER_ROW = 2
private const val TABLET_TILES_PER_ROW = 4
private const val DESKTOP_TILES_PER_ROW = 5
private const val XL_DESKTOP_TILES_PER_ROW = 6
private const val IDEAL_NUM_TILE_ROWS_ABOVE_STATS = 2

@Singleton
internal class TrendDetailsPageViewLayoutProducer @Inject constructor(
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val sessionDataProvider: SessionDataProvider,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        @RequestId requestId: String,
        @ViewInstanceIdentifier viewInstanceIdentifier: String,
        @BannerComponent bannerComponent: Component?,
        @TrendsTileWrapperComponentsProducerQualifier tileWrapperComponents: List<Component>,
    ): ViewLayout {
        val isApp = requestInformationProvider.getIfInScope()?.isMobileApp == true
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        val isGridImmersionEnabled = retailerSessionData?.let {
            settings.get(it, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        } == true

        val statsComponent = Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                requestId = requestId,
                componentType = TRENDS_BY_THE_NUMBERS,
            ),
            clientDrivenComponent = ClientDrivenComponent(variant = Variant.TREND_BY_THE_NUMBERS),
        )

        val tileWrapperComponentsWithProperSpacing = applyContainerStyling(
            tileWrapperComponents = tileWrapperComponents,
            isApp = isApp,
            isGridImmersionEnabled = isGridImmersionEnabled,
        )

        val componentList = listOfNotNull(bannerComponent) + tileWrapperComponentsWithProperSpacing

        return ViewLayout(
            id = generateLayoutID(),
            loggingData = ViewLoggingData(
                viewDisplayPage = DisplayPageType.TREND_DETAILS_PAGE,
                requestId = requestId,
                viewInstanceIdentifier = viewInstanceIdentifier,
            ),
            content = listOf(
                Section(
                    id = generateLayoutID(),
                    isRequiredForInteractivity = true,
                    loggingData = SectionLoggingData(
                        sectionType = LayoutSection::class.java.simpleName,
                        sectionPosition = 1,
                    ),
                    style = SectionStyle(
                        contentWidth = if (isApp) null else ContentWidth.DESKTOP_XLARGE,
                        responsiveHorizontalPadding = ResponsiveSpacing(
                            desktopAndAbove = Spacing.XXL,
                            tabletAndAbove = Spacing.XXL,
                            mobileAndAbove = if (isApp && isGridImmersionEnabled) {
                                Spacing.SPACING_NONE
                            } else {
                                Spacing.R
                            },
                        ),
                    ),
                    layoutSection = LayoutSection(
                        components = componentList + statsComponent,
                        layout = SDUISectionFactory.createFlowLayout(
                            columnSpacing = ResponsiveSpacing(
                                desktopAndAbove = Spacing.R,
                                tabletAndAbove = Spacing.R,
                                mobileAndAbove = Spacing.XS,
                            ),
                            responsiveComponentLayoutConfigs = ResponsiveComponentLayoutConfigs(
                                mobileAndAbove = getLayoutConfigs(componentList, statsComponent, WebClientSize.MOBILE),
                                tabletAndAbove = getLayoutConfigs(componentList, statsComponent, WebClientSize.TABLET),
                                desktopAndAbove = getLayoutConfigs(componentList, statsComponent, WebClientSize.DESKTOP),
                                xLargeAndAbove = getLayoutConfigs(componentList, statsComponent, WebClientSize.XLARGE_DESKTOP),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun getLayoutConfigs(
        bannerAndTileComponents: List<Component>,
        statsComponent: Component,
        viewport: WebClientSize,
    ): List<ResponsiveComponentLayoutConfig> {
        val tileWidth = getTileWidth(viewport)
        val numComponentsBeforeTiles = bannerAndTileComponents.indexOfFirst { it.tileWrapperComponent != null }
        val numTileComponents = bannerAndTileComponents.count { it.tileWrapperComponent != null }
        val indexOfStatsComponent = getIndexOfStatsComponent(
            numComponentsBeforeTiles = numComponentsBeforeTiles,
            numTiles = numTileComponents,
            viewport = viewport,
        )

        val allComponentsToOriginalIndex = (bannerAndTileComponents + listOf(statsComponent)).withIndex()
            .associate { (index, value) -> value to index }

        val allComponents = if (numTileComponents > 0) {
            bannerAndTileComponents.subList(0, indexOfStatsComponent) + statsComponent +
                bannerAndTileComponents.subList(indexOfStatsComponent)
        } else {
            bannerAndTileComponents + statsComponent
        }

        return allComponents.map { component ->
            val width = if (component.tileWrapperComponent != null) tileWidth else ComponentWidths.FULL_WIDTH.width

            ResponsiveComponentLayoutConfig(
                componentWidth = width,
                componentIndex = allComponentsToOriginalIndex.getValue(component), // this is the same list so it must exist
            )
        }
    }

    /**
     * We add the stats component after the first 2 rows of products if > 2 rows, otherwise after a full row if possible.
     * We also ensure that there is at least one tile after the stats component, if possible.
     */
    private fun getIndexOfStatsComponent(numComponentsBeforeTiles: Int, numTiles: Int, viewport: WebClientSize): Int {
        val tilesPerRow = getNumTilesPerRow(viewport)

        // Maximum complete rows that leave at least one tile after stats
        val maxRowsToLeaveOneTileAfter = if (numTiles > 0) {
            (numTiles - 1) / tilesPerRow
        } else {
            0
        }

        // toInt truncates to zero in kotlin
        val numRowsAboveStatsComponent = minOf(
            maxRowsToLeaveOneTileAfter,
            IDEAL_NUM_TILE_ROWS_ABOVE_STATS,
        )

        // 1st component + 2 rows if rows possible, otherwise 1st component + number of complete rows (0 if no complete rows)
        return numComponentsBeforeTiles + (tilesPerRow * numRowsAboveStatsComponent)
    }

    private fun getNumTilesPerRow(viewport: WebClientSize): Int {
        return when (viewport) {
            WebClientSize.MOBILE -> MOBILE_TILES_PER_ROW
            WebClientSize.TABLET -> TABLET_TILES_PER_ROW
            WebClientSize.DESKTOP -> DESKTOP_TILES_PER_ROW
            WebClientSize.XLARGE_DESKTOP -> XL_DESKTOP_TILES_PER_ROW
            WebClientSize.WEB_CLIENT_SIZE_UNKNOWN -> DESKTOP_TILES_PER_ROW
        }
    }

    private fun getTileWidth(viewport: WebClientSize): Float {
        return when (viewport) {
            WebClientSize.MOBILE -> ComponentWidths.ONE_HALF.width
            WebClientSize.TABLET -> ComponentWidths.ONE_QUARTER.width
            WebClientSize.DESKTOP -> ComponentWidths.ONE_FIFTH.width
            WebClientSize.XLARGE_DESKTOP -> ComponentWidths.ONE_SIXTH.width
            WebClientSize.WEB_CLIENT_SIZE_UNKNOWN -> ComponentWidths.ONE_FIFTH.width
        }
    }

    private fun applyContainerStyling(
        tileWrapperComponents: List<Component>,
        isApp: Boolean,
        isGridImmersionEnabled: Boolean,
    ): List<Component> {
        return tileWrapperComponents.map { component ->
            val tileWrapper = component.tileWrapperComponent ?: return@map component
            val tile = tileWrapper.tile ?: return@map component
            val productTile = tile.productTile ?: return@map component
            val product = productTile.product ?: return@map component

            val containerStyle = if (isApp && isGridImmersionEnabled) {
                LeanProductTile.ContainerStyle.IMMERSIVE
            } else {
                LeanProductTile.ContainerStyle.DEFAULT
            }

            component.copy(
                tileWrapperComponent = tileWrapper.copy(
                    tile = tile.copy(
                        productTile = productTile.copy(
                            product = product.copy(containerStyle = containerStyle),
                        ),
                    ),
                ),
            )
        }
    }
}
