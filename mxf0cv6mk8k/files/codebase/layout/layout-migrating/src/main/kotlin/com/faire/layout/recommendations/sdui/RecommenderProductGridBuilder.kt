package com.faire.layout.recommendations.sdui

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.events.ComponentContainerData
import com.faire.layout.products.ProductListingGridStyle
import com.faire.layout.products.ProductListingGridStyleResolver
import com.faire.layout.products.ProductListingGridStyleResolver.WideScreenBehaviour
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout.server_driven_ui_converters.utils.ProductTileRenderingSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout_compiler.BatchContext
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.GridComponent
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import com.faire.proto.data.Tile.ProductTileVariant
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val EXPAND_COLLAPSED_MAX_ROWS_TABLET_AND_ABOVE = 2
private const val EXPAND_COLLAPSED_MAX_ROWS_MOBILE_AND_ABOVE = 4

/**
 * Builds an SDUI product-tile grid [Component] for modernized product-grid recommenders: recovers
 * and builds tiles via [RecommenderProductTileResolver], then wraps them in grid chrome. The grid
 * analog of [RecommenderProductCarouselBuilder].
 *
 * Each grid shape is a separate preset function ([buildStandardProductGrid], [buildLargeProductGrid],
 * [buildExpandableProductGrid]) so call sites only see the knobs their shape uses. Presets draw their
 * spacing and column counts from [ProductListingGridStyle]: one spacing rule for every shape, so a
 * grid is spaced by the platform it renders on and not by which preset built it. Override the column
 * layout or container style where a surface differs. Pass a null `title` for header-less grids.
 */
@Singleton
class RecommenderProductGridBuilder @Inject internal constructor(
    private val tileResolver: RecommenderProductTileResolver,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    private val containerStyleApplier: ProductTileContainerStyleApplier,
) {
    /** Grid shapes from `SDUIGridComponentConverter`. Selected by the preset functions, not exposed. */
    private enum class ProductGridStyle {
        /** Flat grid, no truncation. Mirrors `PRODUCT_TILE_GRID`. */
        STANDARD,

        /** Flat grid, large column layout (no xLarge bump). Mirrors `LARGE_PRODUCT_GRID`. */
        LARGE,

        /** Vertical expand/collapse grid. Mirrors `VERTICALLY_EXPANDABLE_PRODUCT_GRID`. */
        VERTICALLY_EXPANDABLE,
    }

    /**
     * Flat grid (`PRODUCT_TILE_GRID`). Defaults to no truncation; [truncationBehaviour] /
     * [responsiveTruncationBehaviour] let surfaces clip the grid to full rows. Empty list if
     * nothing recovered. [onView] is attached to the component's container, as on
     * [RecommenderProductCarouselBuilder]. Set [ProductTileRenderingSpec.includeBrandInfo] to false
     * on [tileRendering] for single-brand grids.
     */
    fun buildStandardProductGrid(
        context: LayoutCompilerContext,
        data: RecommenderDataWithProducts,
        batch: BatchContext,
        title: String?,
        subtitle: String? = null,
        componentName: String,
        componentContainerData: ComponentContainerData?,
        variant: ProductTileVariant = ProductTileVariant.DISCOVERY_TILE,
        componentContainerStyle: SDUIComponentContainerFactory.ComponentContainerStyleSpec =
            SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
        columnLayoutOverride: SDUIGridComponentFactory.ColumnLayoutSpec? = null,
        columnSpacingOverride: Spacing? = null,
        rowSpacingOverride: Spacing? = null,
        truncationBehaviour: GridComponent.TruncationBehaviour? = null,
        responsiveTruncationBehaviour: GridComponent.ResponsiveTruncationBehaviour? = null,
        ctaButton: SDUIButton? = null,
        titleType: TextStyleType = TextStyleType.PAGE_HEADER,
        titleDecorators: List<TextDecorator> = listOf(),
        viewOnTheWeb: Boolean = true,
        skipTileOnMissingBrand: Boolean = false,
        tileRendering: ProductTileRenderingSpec,
        onView: List<Action> = listOf(),
        isProductListingSurface: Boolean = false,
    ): List<Component> = buildFlatGrid(
        gridStyle = ProductGridStyle.STANDARD,
        context = context,
        data = data,
        batch = batch,
        title = title,
        subtitle = subtitle,
        componentName = componentName,
        componentContainerData = componentContainerData,
        variant = variant,
        componentContainerStyle = componentContainerStyle,
        columnLayoutOverride = columnLayoutOverride,
        columnSpacingOverride = columnSpacingOverride,
        rowSpacingOverride = rowSpacingOverride,
        truncationBehaviour = truncationBehaviour,
        responsiveTruncationBehaviour = responsiveTruncationBehaviour,
        ctaButton = ctaButton,
        titleType = titleType,
        titleDecorators = titleDecorators,
        viewOnTheWeb = viewOnTheWeb,
        skipTileOnMissingBrand = skipTileOnMissingBrand,
        tileRendering = tileRendering,
        onView = onView,
        isProductListingSurface = isProductListingSurface,
    )

    /**
     * Flat grid with the large-grid column layout (`LARGE_PRODUCT_GRID`). [truncationBehaviour] /
     * [responsiveTruncationBehaviour] let surfaces clip the grid (e.g. PDP); default to no truncation.
     * Set [ProductTileRenderingSpec.includeBrandInfo] to false on [tileRendering] for
     * single-brand surfaces where per-tile brand info should be omitted, matching the legacy converter's
     * single-brand handling.
     * Set [applyProductTileImageCarousel] to true to put the grid in the product tile image carousel XP; it is
     * applied to each tile before it is built, so renderable tiles pick it up too.
     */
    fun buildLargeProductGrid(
        context: LayoutCompilerContext,
        data: RecommenderDataWithProducts,
        batch: BatchContext,
        title: String?,
        subtitle: String? = null,
        componentName: String,
        componentContainerData: ComponentContainerData?,
        variant: ProductTileVariant = ProductTileVariant.DISCOVERY_TILE,
        componentContainerStyle: SDUIComponentContainerFactory.ComponentContainerStyleSpec =
            SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
        columnLayoutOverride: SDUIGridComponentFactory.ColumnLayoutSpec? = null,
        truncationBehaviour: GridComponent.TruncationBehaviour? = null,
        responsiveTruncationBehaviour: GridComponent.ResponsiveTruncationBehaviour? = null,
        ctaButton: SDUIButton? = null,
        titleType: TextStyleType = TextStyleType.PAGE_HEADER,
        viewOnTheWeb: Boolean = true,
        skipTileOnMissingBrand: Boolean = false,
        applyProductTileImageCarousel: Boolean = false,
        tileRendering: ProductTileRenderingSpec,
    ): List<Component> = buildFlatGrid(
        gridStyle = ProductGridStyle.LARGE,
        context = context,
        data = data,
        batch = batch,
        title = title,
        subtitle = subtitle,
        componentName = componentName,
        componentContainerData = componentContainerData,
        variant = variant,
        componentContainerStyle = componentContainerStyle,
        columnLayoutOverride = columnLayoutOverride,
        truncationBehaviour = truncationBehaviour,
        responsiveTruncationBehaviour = responsiveTruncationBehaviour,
        ctaButton = ctaButton,
        titleType = titleType,
        viewOnTheWeb = viewOnTheWeb,
        skipTileOnMissingBrand = skipTileOnMissingBrand,
        applyProductTileImageCarousel = applyProductTileImageCarousel,
        tileRendering = tileRendering,
    )

    /**
     * Grid with a vertical expand/collapse control (`VERTICALLY_EXPANDABLE_PRODUCT_GRID`). Expand
     * truncation is fixed to match the converter (2 rows tablet+, 4 mobile+). Clear
     * [allowImageCarouselHint] where the carousel renders without the swipe-hint animation. [onView] is
     * attached to the component's container, as on [RecommenderProductCarouselBuilder]. [expandButtonVariant] styles
     * the expand control; it defaults to the deprecated `TERTIARY`, which clients draw as an underlined plain link.
     */
    fun buildExpandableProductGrid(
        context: LayoutCompilerContext,
        data: RecommenderDataWithProducts,
        batch: BatchContext,
        title: String?,
        subtitle: String? = null,
        subtitleType: TextStyleType = TextStyleType.PARAGRAPH,
        subtitleColor: ColorTokenKey? = null,
        componentName: String,
        componentContainerData: ComponentContainerData?,
        variant: ProductTileVariant = ProductTileVariant.DISCOVERY_TILE,
        componentContainerStyle: SDUIComponentContainerFactory.ComponentContainerStyleSpec =
            SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
        columnLayoutOverride: SDUIGridComponentFactory.ColumnLayoutSpec? = null,
        ctaButton: SDUIButton? = null,
        titleType: TextStyleType = TextStyleType.PAGE_HEADER,
        viewOnTheWeb: Boolean = true,
        skipTileOnMissingBrand: Boolean = false,
        applyProductTileImageCarousel: Boolean = false,
        allowImageCarouselHint: Boolean = true,
        findSimilarRootImpressionId: String? = null,
        tileRendering: ProductTileRenderingSpec,
        onView: List<Action> = listOf(),
        expandButtonVariant: ButtonElement.ButtonVariant = ButtonElement.ButtonVariant.TERTIARY,
    ): List<Component> {
        val tiles = resolveTiles(
            context = context,
            data = data,
            batch = batch,
            variant = variant,
            viewOnTheWeb = viewOnTheWeb,
            skipTileOnMissingBrand = skipTileOnMissingBrand,
            tileRendering = tileRendering,
            applyImageCarousel = applyProductTileImageCarousel,
            allowImageCarouselHint = allowImageCarouselHint,
            findSimilarRootImpressionId = findSimilarRootImpressionId,
        )
        if (tiles.isEmpty()) return listOf()

        val isMobileApp = isMobileApp()
        val component = SDUIGridComponentFactory.buildExpandableGridComponent(
            componentContainerStyle = componentContainerStyle,
            gridStyle = resolveStyleSpec(ProductGridStyle.VERTICALLY_EXPANDABLE, isMobileApp, columnLayoutOverride),
            tiles = tiles,
            text = textSpec(title, subtitle, titleType, subtitleType = subtitleType, subtitleColor = subtitleColor),
            fixedExpand = expandSpec(
                collapsedMaxRows = if (isMobileApp) {
                    EXPAND_COLLAPSED_MAX_ROWS_MOBILE_AND_ABOVE
                } else {
                    EXPAND_COLLAPSED_MAX_ROWS_TABLET_AND_ABOVE
                },
                variant = expandButtonVariant,
            ),
            responsiveExpand = SDUIGridComponentFactory.ResponsiveExpandTruncationSpec(
                tabletAndAbove = expandSpec(EXPAND_COLLAPSED_MAX_ROWS_TABLET_AND_ABOVE, expandButtonVariant),
                mobileAndAbove = expandSpec(EXPAND_COLLAPSED_MAX_ROWS_MOBILE_AND_ABOVE, expandButtonVariant),
            ),
            ctaButton = ctaButton,
            loggingData = loggingSpec(context, componentName, componentContainerData),
            onView = onView,
        )
        return listOf(component)
    }

    private fun buildFlatGrid(
        gridStyle: ProductGridStyle,
        context: LayoutCompilerContext,
        data: RecommenderDataWithProducts,
        batch: BatchContext,
        title: String?,
        subtitle: String?,
        componentName: String,
        componentContainerData: ComponentContainerData?,
        variant: ProductTileVariant,
        componentContainerStyle: SDUIComponentContainerFactory.ComponentContainerStyleSpec,
        columnLayoutOverride: SDUIGridComponentFactory.ColumnLayoutSpec?,
        truncationBehaviour: GridComponent.TruncationBehaviour?,
        responsiveTruncationBehaviour: GridComponent.ResponsiveTruncationBehaviour?,
        ctaButton: SDUIButton?,
        titleType: TextStyleType,
        titleDecorators: List<TextDecorator> = listOf(),
        viewOnTheWeb: Boolean,
        skipTileOnMissingBrand: Boolean,
        applyProductTileImageCarousel: Boolean = false,
        tileRendering: ProductTileRenderingSpec,
        onView: List<Action> = listOf(),
        columnSpacingOverride: Spacing? = null,
        rowSpacingOverride: Spacing? = null,
        isProductListingSurface: Boolean = false,
    ): List<Component> {
        val tiles = resolveTiles(
            context = context,
            data = data,
            batch = batch,
            variant = variant,
            viewOnTheWeb = viewOnTheWeb,
            skipTileOnMissingBrand = skipTileOnMissingBrand,
            tileRendering = tileRendering,
            containerStyle = if (isProductListingSurface) containerStyleApplier.gridContainerStyle() else null,
            applyImageCarousel = applyProductTileImageCarousel,
        )
        if (tiles.isEmpty()) return listOf()

        val component = SDUIGridComponentFactory.buildComponent(
            componentContainerStyle = componentContainerStyle,
            gridStyle = resolveStyleSpec(
                gridStyle,
                isMobileApp(),
                columnLayoutOverride,
                columnSpacingOverride,
                rowSpacingOverride,
            ),
            tiles = tiles,
            text = textSpec(title, subtitle, titleType, titleDecorators),
            truncationBehaviour = truncationBehaviour
                ?: GridComponent.TruncationBehaviour(none = GridComponent.NoTruncation()),
            responsiveTruncationBehaviour = responsiveTruncationBehaviour,
            ctaButton = ctaButton,
            loggingData = loggingSpec(context, componentName, componentContainerData),
            onView = onView,
        )
        return listOf(component)
    }

    private fun resolveTiles(
        context: LayoutCompilerContext,
        data: RecommenderDataWithProducts,
        batch: BatchContext,
        variant: ProductTileVariant,
        viewOnTheWeb: Boolean,
        skipTileOnMissingBrand: Boolean,
        tileRendering: ProductTileRenderingSpec,
        containerStyle: LeanProductTile.ContainerStyle? = null,
        applyImageCarousel: Boolean = false,
        allowImageCarouselHint: Boolean = true,
        findSimilarRootImpressionId: String? = null,
    ): List<Tile> = tileResolver.resolveProductTiles(
        context = context,
        data = data,
        batch = batch,
        variant = variant,
        viewOnTheWeb = viewOnTheWeb,
        skipTileOnMissingBrand = skipTileOnMissingBrand,
        tileRendering = tileRendering,
        containerStyle = containerStyle,
        applyImageCarousel = applyImageCarousel,
        allowImageCarouselHint = allowImageCarouselHint,
        findSimilarRootImpressionId = findSimilarRootImpressionId,
    )

    private fun isMobileApp(): Boolean = requestInformationProvider.getIfInScope()?.isMobileApp == true

    private fun textSpec(
        title: String?,
        subtitle: String?,
        titleType: TextStyleType,
        titleDecorators: List<TextDecorator> = listOf(),
        subtitleType: TextStyleType = TextStyleType.PARAGRAPH,
        subtitleColor: ColorTokenKey? = null,
    ): SDUIGridComponentFactory.TextSpec = SDUIGridComponentFactory.TextSpec(
        title = title?.let { titleText ->
            SDUITextFactory.createSDUIText(content = titleText, type = titleType, decorators = titleDecorators)
        },
        subtitle = subtitle?.let {
            SDUITextFactory.createSDUIText(content = it, type = subtitleType, color = subtitleColor)
        },
    )

    private fun loggingSpec(
        context: LayoutCompilerContext,
        componentName: String,
        componentContainerData: ComponentContainerData?,
    ): SDUIComponentContainerFactory.ComponentLoggingSpec =
        SDUIComponentContainerFactory.ComponentLoggingSpec(
            componentName = componentName,
            componentInstanceIdentifier = null,
            requiredForPageLoadAnalytics = false,
            requestId = context.requestId,
            componentContainerData = componentContainerData,
        )

    private fun resolveStyleSpec(
        gridStyle: ProductGridStyle,
        isMobileApp: Boolean,
        columnLayoutOverride: SDUIGridComponentFactory.ColumnLayoutSpec?,
        columnSpacingOverride: Spacing? = null,
        rowSpacingOverride: Spacing? = null,
    ): SDUIGridComponentFactory.StyleSpec {
        val tileSpacing = ProductListingGridStyleResolver.tileSpacing(
            isGridImmersionEnabled = false,
            isMobileApp = isMobileApp,
        )

        return SDUIGridComponentFactory.StyleSpec(
            columnLayout = columnLayoutOverride ?: defaultColumnLayout(gridStyle),
            rowSpacing = rowSpacingOverride ?: tileSpacing.rowSpacing,
            columnSpacing = columnSpacingOverride ?: tileSpacing.columnSpacing,
        )
    }

    private fun defaultColumnLayout(gridStyle: ProductGridStyle): SDUIGridComponentFactory.ColumnLayoutSpec {
        return SDUIGridComponentFactory.ColumnLayoutSpec.Responsive(
            responsiveNumColumns = ProductListingGridStyleResolver.columnCounts(
                wideScreenBehaviour = when (gridStyle) {
                    ProductGridStyle.STANDARD -> WideScreenBehaviour.EXTRA_COLUMN
                    ProductGridStyle.LARGE,
                    ProductGridStyle.VERTICALLY_EXPANDABLE,
                    -> WideScreenBehaviour.NO_EXTRA_COLUMN
                },
            ),
        )
    }

    private fun expandSpec(
        collapsedMaxRows: Int,
        variant: ButtonElement.ButtonVariant,
    ): SDUIGridComponentFactory.ExpandTruncationSpec =
        SDUIGridComponentFactory.ExpandTruncationSpec(
            collapsedMaxRows = collapsedMaxRows,
            variant = variant,
        )
}
