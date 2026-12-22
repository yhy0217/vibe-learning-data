package com.faire.layout.browse_landing_page

import com.faire.category.CategoryTileImages
import com.faire.category.CategoryTree
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.server_driven_ui_converters.utils.SDUIButtonFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIGridComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISquareImageTileFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIVisualNavTileFactory
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.Category
import com.faire.proto.data.Component
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Image
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.SDUIText
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.SquareImageTile
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import com.faire.proto.data.VisualNavTile
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Shared builders for the revamped mobile Browse tab. All grid recommenders should go through this
 * helper so the tile, container, grid spacing, and title styling stay consistent as new grids are
 * added (top grid, C1×C2, future recommenders).
 */
@Singleton
class BrowseTabTileGridUtils @Inject internal constructor(
    private val visualNavCategoryTileResolver: VisualNavCategoryTileResolver,
) {
    /**
     * Builds a [Tile] wrapping a [VisualNavTile] for a Browse tab grid. Delegates to
     * [SDUIVisualNavTileFactory]; a null [firstImageUrl] is coerced to an empty string so callers
     * whose upstream image lookup can return null still produce a valid tile (the proto field is
     * nullable on the wire, and clients render empty and unset the same way).
     */
    fun buildNavigationTile(
        instanceIdentifier: String,
        tilePosition: Int,
        firstImageUrl: String?,
        displayText: String,
        onClick: List<Action>,
        notificationBadgeText: String? = null,
        onView: List<Action> = listOf(),
        backgroundColor: ServerColor? = null,
    ): Tile = SDUIVisualNavTileFactory.buildTile(
        instanceIdentifier = instanceIdentifier,
        tilePosition = tilePosition,
        firstImageUrl = firstImageUrl ?: "",
        title = displayText,
        notificationBadgeText = notificationBadgeText,
        onClick = onClick,
        onView = onView,
        backgroundColor = backgroundColor,
    )

    fun buildCategoryTile(
        instanceIdentifier: String,
        tilePosition: Int,
        imageUrl: String?,
        displayText: String,
        onClick: List<Action>,
        isMobileApp: Boolean,
        onView: List<Action> = listOf(),
    ): Tile {
        val image = imageUrl?.let { Image(url = it) } ?: CategoryTileImages.DEFAULT_IMAGE
        val label = displayText.takeUnless { it.isBlank() }
        return SDUISquareImageTileFactory.buildTile(
            instanceIdentifier = instanceIdentifier,
            tilePosition = tilePosition,
            label = label,
            image = image,
            aspectRatio = SquareImageTile.AspectRatio.SQUARE,
            onClick = onClick,
            onView = onView,
            isMobileApp = isMobileApp,
        )
    }

    /**
     * Builds a Browse-tab-styled grid component. Applies the shared container padding, grid item
     * spacing, column count, and title styling so every recommender renders consistently. Pass
     * [fixedExpand] to render an expand/collapse control on the grid. Pass [titleContent] to render
     * a title in the grid header. Pass [ctaLink] to render an arrow CTA in the grid header that
     * navigates to the link; the CTA inherits its element-level
     * `instanceIdentifier` from [loggingData]'s `componentInstanceIdentifier` so click analytics
     * tie back to the same grid component, and uses [titleContent] as its accessibility
     * `contentDescription` since the CTA is icon-only; the CTA is therefore omitted (rather than
     * rendered with no accessible name) whenever [ctaLink] is provided without [titleContent].
     */
    fun buildBrowseTabGrid(
        tiles: List<Tile>,
        loggingData: SDUIComponentContainerFactory.ComponentLoggingSpec,
        titleContent: String? = null,
        fixedExpand: SDUIGridComponentFactory.ExpandTruncationSpec? = null,
        ctaLink: String? = null,
        onView: List<Action> = listOf(),
        numColumns: Int = NUM_COLUMNS,
        bottomSpacing: Spacing = VERTICAL_BOTTOM_SPACING,
    ): Component {
        val containerStyle = browseTabContainerStyle(bottomSpacing)
        val gridStyle = SDUIGridComponentFactory.StyleSpec(
            columnLayout = SDUIGridComponentFactory.ColumnLayoutSpec.Fixed(numColumns = numColumns),
            rowSpacing = GRID_ITEM_SPACING,
            columnSpacing = GRID_ITEM_SPACING,
        )
        val textSpec = SDUIGridComponentFactory.TextSpec(title = titleContent?.let(::browseTabTitleText))
        val ctaButton = if (titleContent != null) {
            ctaLink?.let { buildArrowCta(it, loggingData.componentInstanceIdentifier, titleContent) }
        } else {
            null
        }
        return if (fixedExpand != null) {
            SDUIGridComponentFactory.buildExpandableGridComponent(
                componentContainerStyle = containerStyle,
                gridStyle = gridStyle,
                tiles = tiles,
                text = textSpec,
                fixedExpand = fixedExpand,
                ctaButton = ctaButton,
                loggingData = loggingData,
                onView = onView,
            )
        } else {
            SDUIGridComponentFactory.buildComponent(
                componentContainerStyle = containerStyle,
                gridStyle = gridStyle,
                tiles = tiles,
                text = textSpec,
                ctaButton = ctaButton,
                loggingData = loggingData,
                onView = onView,
            )
        }
    }

    private fun buildArrowCta(ctaLink: String, instanceIdentifier: String?, contentDescription: String): SDUIButton =
        SDUIButtonFactory.createSDUIButton(
            variant = ButtonUIElement.ButtonVariant.TERTIARY,
            label = null,
            icon = FaireIcon(type = FaireIcon.Type.ARROW),
            onClick = listOf(Action(navigate = NavigateAction(link = ctaLink))),
            loggingData = ElementLoggingData(instanceIdentifier = instanceIdentifier),
            contentDescription = contentDescription,
        )

    /**
     * Resolves the square category image URL for the category located by [categoryPathIdentifier]
     * in [navigationTree]. Returns [fallbackImageUrl] whenever no image can be resolved — whether
     * the path identifier is null, the category cannot be found, or the category exists but has no
     * [SQUARE_CATEGORY_IMAGE_TAG] image configured.
     */
    fun getCategoryImageUrl(
        navigationTree: CategoryTree,
        categoryPathIdentifier: String?,
        fallbackImageUrl: String? = null,
    ): String? {
        val category = categoryPathIdentifier
            ?.let { navigationTree.findCategoryByPathIdentifier(it) } ?: return fallbackImageUrl
        return getCategoryImageUrl(
            navigationTree = navigationTree,
            navigateToCategory = category,
            navigateFromCategory = category,
        ) ?: fallbackImageUrl
    }

    /**
     * Returns the square category image URL for [navigateToCategory] in the navigation context
     * from [navigateFromCategory]. Returns null when no image is configured for the
     * [SQUARE_CATEGORY_IMAGE_TAG] tag.
     */
    fun getCategoryImageUrl(
        navigationTree: CategoryTree,
        navigateToCategory: Category,
        navigateFromCategory: Category,
    ): String? = visualNavCategoryTileResolver.getImageWithTagForCategory(
        navigateToCategory = navigateToCategory,
        navigateFromCategory = navigateFromCategory,
        navigationTree = navigationTree,
        tag = SQUARE_CATEGORY_IMAGE_TAG,
    )?.url

    private fun browseTabContainerStyle(
        bottomSpacing: Spacing,
    ): SDUIComponentContainerFactory.ComponentContainerStyleSpec =
        SDUIComponentContainerFactory.ComponentContainerStyleSpec(
            horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(HORIZONTAL_SPACING),
            verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.SimpleSpacing(
                topSpacing = VERTICAL_TOP_SPACING,
                bottomSpacing = bottomSpacing,
            ),
        )

    private fun browseTabTitleText(content: String): SDUIText =
        SDUITextFactory.createSDUIText(
            content = content,
            type = TITLE_STYLE_TYPE,
            decorators = TITLE_DECORATORS,
        )

    /** Constants shared across every Browse tab grid. */
    companion object {
        const val NUM_COLUMNS = 2
        const val CATEGORY_TILE_NUM_COLUMNS = 3
        const val MAX_RENDERED_TILES = 6

        val TITLE_STYLE_TYPE: TextStyleType = TextStyleType.PAGE_HEADER
        val TITLE_DECORATORS: List<TextDecorator> = listOf(TextDecorator.EMPHASIS)

        val HORIZONTAL_SPACING: Spacing = Spacing.R
        val VERTICAL_TOP_SPACING: Spacing = Spacing.XS
        val VERTICAL_BOTTOM_SPACING: Spacing = Spacing.L
        val CATEGORY_TILE_BOTTOM_SPACING: Spacing = Spacing.XL

        val GRID_ITEM_SPACING: Spacing = Spacing.XS
    }
}
