package com.faire.layout.home_feed

import com.faire.core.env.Env
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.LayoutSectionEnums.ComponentWidths
import com.faire.layout.LayoutSectionEnums.ComponentWidths.FULL_WIDTH
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_FIFTH
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_HALF
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_QUARTER
import com.faire.layout.LayoutSectionEnums.ComponentWidths.ONE_SIXTH
import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.FlowSectionBuilder
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.display
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.product_tiles.ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.HomeFeedLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.roundToInt

/**
 * Grid tile caps per platform, mirroring the slot counts of the retired homepage feed row
 * templates; they cover every production HOMEFEED_FPS_PAGE_SIZE value (web 30, iOS 12, Android 6).
 */
private const val WEB_GRID_TILE_CAP = 30
private const val APP_GRID_TILE_CAP = 12
private const val GRID_ROWS_BEFORE_STORES_LIKE_YOURS = 2

private const val NUM_TILES_REQUIRED_FOR_INTERACTIVITY_MOBILE = 4
private const val NUM_TILES_REQUIRED_FOR_INTERACTIVITY_TEST = 3
private const val NUM_TILES_REQUIRED_FOR_INTERACTIVITY_WEB = 12

/**
 * Compiles the homepage feed's batch responses (`POST /api/v3/layout/home-components`) through
 * the shared compiler pipeline; callers go through
 * [LayoutCompiler.getSDUIFilteredComponents]. Online-only: no identifier-based or global
 * recommenders, and nothing is written to or locked in the offline keyspace.
 *
 * The feed is a container within the homepage surface, so it compiles under
 * [LayoutElement.DisplayPage.HOMEPAGE]: impressions record under `/retailer-homepage` and the
 * composer logs [com.faire.proto.data.DisplayPageType.HOMEPAGE]. The shared pipeline's per-batch
 * offline fetch returns the homepage's precomputed rows, which this compiler discards; that
 * keyspace is shrinking as homepage content moves realtime, and per-page compiler graphs will
 * remove the fetch for online-only compilers entirely.
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class HomeFeedLayoutCompiler @Inject constructor(
    private val settings: Settings,
    private val env: Env,
) : LayoutCompiler<HomeFeedLayoutRequest>(
    displayPage = LayoutElement.DisplayPage.HOMEPAGE,
    displayPageType = DisplayPageType.HOMEPAGE,
    regenerateSyncIfEmpty = false,
    badgeRenderingConfig = { LegacyRenderingConfig.DISCOVER },
) {
    /**
     * Caps tile enrichment at the requested page size instead of the shared
     * LAYOUT_ELEMENT_DATA_LIMIT default, whose production value happens to equal the web page
     * size with zero headroom.
     */
    override fun setAdditionalContext(
        context: LayoutCompilerContext,
        request: HomeFeedLayoutRequest?,
    ): LayoutCompilerContext {
        val pageSize = context.pageSize ?: return context
        return context.setDefaultContainerTileLimit(pageSize)
    }

    /**
     * Title stack section plus grid flow section — exactly the shape
     * [com.faire.layout_compiler.FilteredComponentsResponseConverter] requires. The rendered
     * FlowLayout mirrors the legacy combiner: rowSpacing NONE, columnSpacing mobile
     * XXS-under-grid-immersion-else-XS and R on tablet/desktop, and per-platform grid geometry
     * equal to the legacy homepage feed row templates.
     *
     * On page 1, Stores Like Yours can appear after the first two grid rows.
     */
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val isMobileApp = context.platform == LayoutElement.Platform.APP
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData)
        val isGridImmersionEnabled = retailerSessionData != null &&
            settings.get(retailerSessionData, MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        val pageNumber = context.pageNumber ?: 1
        val tileCap = if (isMobileApp) APP_GRID_TILE_CAP else WEB_GRID_TILE_CAP
        val tileWidths = gridTileWidths(isMobileApp)

        return pageTemplate(HomeFeedRecommenderSource) { recs, components ->
            stackSection(
                isRequiredForInteractivity = true,
                style = SectionStyle(),
                rowSpacing = ResponsiveValue.responsive(
                    mobileAndAbove = Spacing.XS,
                    tabletAndAbove = Spacing.L,
                    desktopAndAbove = Spacing.L,
                    xLargeAndAbove = Spacing.L,
                ),
            ) {
                componentGroup(recs.title)
            }
            flowSection(isRequiredForInteractivity = true) {
                numComponentsRequiredForInteractivity = if (pageNumber == 1) {
                    numTilesRequiredForInteractivity(isMobileApp)
                } else {
                    null
                }
                rowSpacing = ResponsiveValue.uniform(Spacing.SPACING_NONE)
                columnSpacing = ResponsiveValue.responsive(
                    mobileAndAbove = if (isGridImmersionEnabled) Spacing.XXS else Spacing.XS,
                    tabletAndAbove = Spacing.R,
                    desktopAndAbove = Spacing.R,
                    xLargeAndAbove = Spacing.R,
                )
                if (pageNumber == 1 && components[recs.storesLikeYours].isNotEmpty()) {
                    gridComponentGroup(tileWidths.gridCounts(tileCap, beforeCarousel = true), tileWidths)
                    componentGroup(recs.storesLikeYours) {
                        responsive(
                            mobileAndAbove = display(count = 1, width = FULL_WIDTH),
                            tabletAndAbove = display(count = 1, width = FULL_WIDTH),
                            desktopAndAbove = display(count = 1, width = FULL_WIDTH),
                            xLargeAndAbove = display(count = 1, width = FULL_WIDTH),
                        )
                    }
                    gridComponentGroup(tileWidths.gridCounts(tileCap, beforeCarousel = false), tileWidths)
                } else {
                    gridComponentGroup(ResponsiveValue.uniform(tileCap), tileWidths)
                }
            }
        }
    }

    private fun FlowSectionBuilder.gridComponentGroup(
        counts: ResponsiveValue<Int>,
        tileWidths: ResponsiveValue<ComponentWidths>,
    ) {
        componentGroup(HomeFeedRecommenderSource.grid) {
            responsive(
                mobileAndAbove = display(count = counts.mobileAndAbove, width = tileWidths.mobileAndAbove),
                tabletAndAbove = display(count = counts.tabletAndAbove, width = tileWidths.tabletAndAbove),
                desktopAndAbove = display(count = counts.desktopAndAbove, width = tileWidths.desktopAndAbove),
                xLargeAndAbove = display(count = counts.xLargeAndAbove, width = tileWidths.xLargeAndAbove),
            )
        }
    }

    /**
     * First-batch tiles marked required for page-load analytics (UPLT/TTI). The counts predate
     * the migration; what matters is that they stay constant so measurements stay comparable
     * across the legacy and compiler implementations.
     */
    private fun gridTileWidths(isMobileApp: Boolean): ResponsiveValue<ComponentWidths> {
        return if (isMobileApp) {
            ResponsiveValue.responsive(
                mobileAndAbove = ONE_HALF,
                tabletAndAbove = ONE_QUARTER,
                desktopAndAbove = ONE_QUARTER,
                xLargeAndAbove = ONE_SIXTH,
            )
        } else {
            ResponsiveValue.responsive(
                mobileAndAbove = ONE_HALF,
                tabletAndAbove = ONE_FIFTH,
                desktopAndAbove = ONE_FIFTH,
                xLargeAndAbove = ONE_SIXTH,
            )
        }
    }

    private fun numTilesRequiredForInteractivity(isMobileApp: Boolean): Int {
        return when {
            isMobileApp -> NUM_TILES_REQUIRED_FOR_INTERACTIVITY_MOBILE
            env.isTest -> NUM_TILES_REQUIRED_FOR_INTERACTIVITY_TEST
            else -> NUM_TILES_REQUIRED_FOR_INTERACTIVITY_WEB
        }
    }
}

private fun ResponsiveValue<ComponentWidths>.gridCounts(
    tileCap: Int,
    beforeCarousel: Boolean,
): ResponsiveValue<Int> {
    fun count(width: ComponentWidths): Int {
        val tilesPerRow = (100f / width.width).roundToInt()
        val firstChunk = minOf(GRID_ROWS_BEFORE_STORES_LIKE_YOURS * tilesPerRow, tileCap)
        return if (beforeCarousel) firstChunk else tileCap - firstChunk
    }

    return ResponsiveValue.responsive(
        mobileAndAbove = count(mobileAndAbove),
        tabletAndAbove = count(tabletAndAbove),
        desktopAndAbove = count(desktopAndAbove),
        xLargeAndAbove = count(xLargeAndAbove),
    )
}
