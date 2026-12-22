package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.to3x4Image
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUISquareImageTileFactory
import com.faire.layout.services.GetBrandCategoryNavigationResponse
import com.faire.layout.services.NavigationSection.SectionType
import com.faire.proto.data.Action
import com.faire.proto.data.CarouselStyle.FractionalTileWidth
import com.faire.proto.data.CarouselStyle.LoopBehavior.DEFAULT_LOOP_BEHAVIOR
import com.faire.proto.data.CarouselStyle.NavigationControl
import com.faire.proto.data.CarouselStyle.TileWidth
import com.faire.proto.data.Component
import com.faire.proto.data.Image
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.SquareImageTile
import com.faire.proto.data.Tile
import com.faire.proto.data.TileLoggingData

@TagProductArea(ProductArea.BRAND_PAGE)
internal object BrandPageNavCarouselComposer {
    fun compose(
        response: GetBrandCategoryNavigationResponse,
        brandToken: Token<BRAND>,
        urlFactory: UrlFactory,
        navigationLinkResolver: SDUINavigationLinkResolver,
        isMobileApp: Boolean,
        requestId: String?,
    ): Component? {
        val shortcuts = response.sections
            .asSequence()
            .filter { it.sectionType in CATEGORY_SECTION_TYPES }
            .flatMap { it.nodes.asSequence() }
            .filter { it.renderAsShortcut == true }
            .mapNotNull { node ->
                val key = node.key ?: return@mapNotNull null
                val displayName = node.displayName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val image = node.image ?: return@mapNotNull null
                ShortcutTile(key = key, displayName = displayName, image = image)
            }
            .toList()

        if (shortcuts.isEmpty()) return null

        val showVerticalImage = response.shouldShowVerticalImage == true
        val tiles = shortcuts.mapIndexed { index, shortcut ->
            Tile(
                loggingData = TileLoggingData(instanceIdentifier = shortcut.key, tilePosition = index + 1),
                squareImageTile = shortcutSquareImageTile(
                    shortcut.displayName,
                    shortcut.image,
                    showVerticalImage,
                    isMobileApp,
                ),
                onClick = listOf(
                    Action(
                        navigate = NavigateAction(
                            link = filtersLink(shortcut.key, brandToken, urlFactory, navigationLinkResolver),
                        ),
                    ),
                    BrandPageNavCarouselAnalytics.clickAction(brandToken = brandToken, nodeKey = shortcut.key),
                ),
            )
        }

        return SDUICarouselComponentFactory.buildComponent(
            componentContainerStyle = CONTAINER_STYLE,
            carouselStyle = carouselStyle(),
            tiles = tiles,
            text = SDUICarouselComponentFactory.TextSpec(),
            includeSDUITextSiblings = false,
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = COMPONENT_NAME,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
            ),
        )
    }

    private fun filtersLink(
        filterKey: String,
        brandToken: Token<BRAND>,
        urlFactory: UrlFactory,
        navigationLinkResolver: SDUINavigationLinkResolver,
    ): String {
        val url = urlFactory.brandPage(brandToken).newBuilder()
            .addQueryParameter(FILTERS_QUERY_PARAM, filterKey)
            .addQueryParameter(SCROLL_TO_GRID_QUERY_PARAM, TRUE_VALUE)
            .addQueryParameter(FC_QUERY_PARAM, TRUE_VALUE)
            .build()
        return navigationLinkResolver.resolveLink(url)
    }

    private fun shortcutSquareImageTile(
        name: String,
        image: Image,
        showVerticalImage: Boolean,
        isMobileApp: Boolean,
    ): SquareImageTile {
        val aspectRatio = if (showVerticalImage) {
            SquareImageTile.AspectRatio.PORTRAIT
        } else {
            SquareImageTile.AspectRatio.SQUARE
        }
        return SDUISquareImageTileFactory.buildSquareImageTile(
            label = name,
            image = if (showVerticalImage) image.to3x4Image() else image,
            aspectRatio = aspectRatio,
            isMobileApp = isMobileApp,
        )
    }

    private fun carouselStyle(): SDUICarouselComponentFactory.StyleSpec {
        return SDUICarouselComponentFactory.StyleSpec(
            tileSpacing = SDUICarouselComponentFactory.TileSpacingSpec.Responsive(
                ResponsiveSpacing(mobileAndAbove = Spacing.XS, tabletAndAbove = Spacing.R),
            ),
            navigationControl = NavigationControl.NO_CONTROLS,
            loopBehavior = DEFAULT_LOOP_BEHAVIOR,
            tileWidth = TILE_WIDTH,
        )
    }

    private const val COMPONENT_NAME = "brand_page_nav_shortcuts_carousel"

    private val CONTAINER_STYLE = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
        horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.SimpleSpacing(Spacing.SPACING_NONE),
    )
    private const val FILTERS_QUERY_PARAM = "filters"
    private const val SCROLL_TO_GRID_QUERY_PARAM = "scrollToGrid"
    private const val FC_QUERY_PARAM = "fc"
    private const val TRUE_VALUE = "true"

    private val CATEGORY_SECTION_TYPES = setOf(SectionType.PREORDER, SectionType.AVAILABLE_TO_SHIP)

    private val TILE_WIDTH: TileWidth = TileWidth(
        fractional = FractionalTileWidth(
            responsiveTilesPerSlide = ResponsiveFloat(
                mobileAndAbove = 3.5f,
                tabletAndAbove = 5f,
                desktopAndAbove = 7f,
                xLargeAndAbove = 8f,
            ),
        ),
    )

    private data class ShortcutTile(
        val key: String,
        val displayName: String,
        val image: Image,
    )
}
