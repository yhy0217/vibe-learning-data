package com.faire.flash_sales

import com.faire.common.UrlFactory
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.discountedByBps
import com.faire.core.time.Clock
import com.faire.layout.SDUISectionFactory
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIImageFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITileContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITileWrapperComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.withBackgroundColor
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeStyle
import com.faire.proto.badges.ResponsiveBadgeText
import com.faire.proto.data.Action
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ImageElement
import com.faire.proto.data.LayoutComponents
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveFloat
import com.faire.proto.data.ResponsiveFloats
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SduiFlashSaleTile
import com.faire.proto.data.SearchFlashSale
import com.faire.proto.data.SearchFlashSaleBrand
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.Tile
import com.faire.proto.slate.foundations.Color
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.TimeUnit

private val logger = Logger.getLogger(ProductArea.FLASH_SALES)

private const val HOURS_IN_DAY = 24L
private const val COLUMN_WIDTH = 100 / 2f // 2 tiles per column
private const val LARGE_SCREEN_COLUMN_WIDTH = 100 / 5f // 5 tiles per column on tablet and desktop
private const val TILE_COMPONENT_NAME = "flash_sales_page_tile"
private const val MOBILE_IMAGE_ASPECT_RATIO = 0.75f
private const val TABLET_IMAGE_ASPECT_RATIO = 0.75f
private const val DESKTOP_IMAGE_ASPECT_RATIO = 0.75f
/**
 * Converts flash sale data into SDUI tile components for display on the Flash Sales Page page.
 *
 * This converter takes SearchFlashSale objects and converts them to SDUI flash sale tiles in a grid layout.
 */
@Singleton
internal class FlashSalesPageBuilder @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val navigationResolver: SDUINavigationLinkResolver,
    private val clock: Clock,
) {
    /**
     * Converts a list of SearchFlashSale objects into SDUI components with grid layout.
     *
     * @param flashSales The list of flash sales
     * @param brands Map of brand tokens to brand info
     * @param isMobileApp Whether this is for a mobile app client
     * @param requestId The request ID for impression logging
     * @return LayoutComponents with tiles and grid layout, or null if no flash sales
     */
    fun buildLayoutComponents(
        flashSales: List<SearchFlashSale>,
        brands: Map<String, SearchFlashSaleBrand>,
        isMobileApp: Boolean,
        requestId: String,
    ): LayoutComponents? {
        if (flashSales.isEmpty()) {
            return null
        }

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = !isMobileApp)

        val components = flashSales.mapIndexedNotNull { index, flashSale ->
            val brand = flashSale.brandToken?.let { brands[it] }
            buildFlashSaleTileComponent(flashSale, brand, index, urlFactory, requestId)
        }

        if (components.isEmpty()) {
            return null
        }

        val layout = SDUISectionFactory.createFlowLayout(
            componentWidths = getComponentWidths(components.size),
            rowSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.R),
            columnSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.XS),
        )

        return LayoutComponents(
            components = components,
            layout = layout,
        )
    }

    private fun getComponentWidths(componentsSize: Int): ResponsiveFloats {
        val mobileComponentWidths = List(componentsSize) { COLUMN_WIDTH }
        val largeScreenComponentWidths = List(componentsSize) { LARGE_SCREEN_COLUMN_WIDTH }
        return ResponsiveFloats(
            mobileAndAbove = mobileComponentWidths,
            tabletAndAbove = largeScreenComponentWidths,
            desktopAndAbove = largeScreenComponentWidths,
        )
    }

    /**
     * Converts a single SearchFlashSale to an SDUI Component containing a tile.
     *
     * @param flashSale The flash sale from the v2 API search response
     * @param brand The brand information from the v2 API response
     * @param position The position of the tile in the grid
     * @param urlFactory Factory for building URLs
     * @return A Component wrapping the flash sale tile, or null if conversion fails
     */
    private fun buildFlashSaleTileComponent(
        flashSale: SearchFlashSale,
        brand: SearchFlashSaleBrand?,
        position: Int,
        urlFactory: UrlFactory,
        requestId: String,
    ): Component? {
        try {
            val flashSaleToken = flashSale.token
            if (flashSaleToken == null) {
                logger.error("Skipping flash sale: missing token")
                return null
            }

            val expireAt = flashSale.expireAt
            if (expireAt == null) {
                logger.error("Skipping flash sale ${flashSale.token}: missing expiration time")
                return null
            }

            val currentTimeMillis = clock.currentTimeMillis()
            val timeRemainingMillis = expireAt - currentTimeMillis

            if (timeRemainingMillis <= 0) {
                return null
            }

            val sduiFlashSaleTile = buildSduiFlashSaleTile(flashSale, brand, timeRemainingMillis)

            val link = navigationResolver.resolveLink(urlFactory.flashSaleFor(flashSaleToken))

            val tile = SDUITileContainerFactory.createTileContainer(
                loggingSpec = SDUITileContainerFactory.TileLoggingSpec(
                    instanceIdentifier = flashSaleToken,
                    tilePosition = position,
                ),
                onClick = listOf(
                    Action(
                        navigate = NavigateAction(
                            link = link,
                        ),
                    ),
                ),
            ).copy(
                sduiFlashSaleTile = sduiFlashSaleTile,
                style = Tile.TileStyle().withBackgroundColor(ServerColor(slateColor = Color.SURFACE_PRIMARY)),
            )

            return SDUITileWrapperComponentFactory.buildComponent(
                componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(),
                tile = tile,
                loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                    componentName = TILE_COMPONENT_NAME,
                    componentInstanceIdentifier = flashSaleToken,
                    requiredForPageLoadAnalytics = position == 0,
                    requestId = requestId,
                    componentContainerData = null,
                ),
            )
        } catch (e: Exception) {
            logger.error(e) { "Failed to convert flash sale to component: ${flashSale.token}" }
            return null
        }
    }

    /**
     * Builds the SduiFlashSaleTile content from a SearchFlashSale object.
     * Follows the same data mapping as FlashSaleElementDataPopulator.
     */
    private fun buildSduiFlashSaleTile(
        flashSale: SearchFlashSale,
        brand: SearchFlashSaleBrand?,
        timeRemainingMillis: Long,
    ): SduiFlashSaleTile {
        val productImages = flashSale.items.asSequence()
            .mapNotNull { item -> item.productOptionImage ?: item.productImage }
            .distinctBy { it.url }
            .map { image ->
                SDUIImageFactory.convertImageElementToSDUIImage(
                    ImageElement(image = image),
                )
            }
            .toList()
            .ifEmpty {
                logger.warn("Flash sale ${flashSale.token}: no product images available")
                brand?.squaredImage?.let { brandImage ->
                    listOf(
                        SDUIImageFactory.convertImageElementToSDUIImage(
                            ImageElement(image = brandImage),
                        ),
                    )
                } ?: listOf()
            }

        val collectionNameText = brand?.name?.takeIf { it.isNotEmpty() }?.let { brandName ->
            SDUITextFactory.createSDUIText(
                content = brandName,
                type = TextStyleType.PARAGRAPH,
                decorators = listOf(TextDecorator.EMPHASIS),
            )
        }

        val tileBadge = createTimeRemainingBadge(timeRemainingMillis)

        val discountPercentage = flashSale.discountPercentage ?: 0L
        val discountedPrice = flashSale.originalPrice?.discountedByBps(discountPercentage * 100L)

        val priceText = discountedPrice?.let { price ->
            SDUITextFactory.createSDUIText(
                content = moneyFormatter.format(price),
                type = TextStyleType.PARAGRAPH,
                color = ColorTokenKey.DECORATIVE_SHADE_30,
                decorators = listOf(TextDecorator.EMPHASIS),
            )
        }

        val originalPriceText = flashSale.originalPrice?.let { originalPrice ->
            SDUITextFactory.createSDUIText(
                content = moneyFormatter.format(originalPrice),
                type = TextStyleType.LABEL,
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
                decorators = listOf(TextDecorator.STRIKE_THROUGH),
            )
        }

        val discountText = discountPercentage.takeIf { it > 0 }?.let { discount ->
            val discountPercentageText = stringTranslator.get(
                "layout_element.flash_sale.discount_percentage_display_text",
                discount,
            )
            SDUITextFactory.createSDUIText(
                content = discountPercentageText,
                type = TextStyleType.LABEL,
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
            )
        }

        val skuCount = flashSale.items.size.toLong()
        val totalUnits = flashSale.items.sumOf { it.quantity ?: 0L }
        val itemCountText = totalUnits.takeIf { it > 0 }?.let { units ->
            val content = stringTranslator.get(
                "layout.server_driven_ui.flash_sale_tile.sku_and_item_count",
                mapOf("skuCount" to skuCount, "itemCount" to units),
            )
            SDUITextFactory.createSDUIText(
                content = content,
                type = TextStyleType.LABEL,
                color = ColorTokenKey.CORE_TEXT_SECONDARY,
            )
        }

        return SduiFlashSaleTile(
            collectionName = collectionNameText,
            productImages = productImages,
            tileBadge = tileBadge,
            priceText = priceText,
            originalPriceText = originalPriceText,
            discountText = discountText,
            itemCountText = itemCountText,
            imageAspectRatio = ResponsiveFloat(
                mobileAndAbove = MOBILE_IMAGE_ASPECT_RATIO,
                tabletAndAbove = TABLET_IMAGE_ASPECT_RATIO,
                desktopAndAbove = DESKTOP_IMAGE_ASPECT_RATIO,
            ),
        )
    }

    /**
     * Creates a time remaining badge for a flash sale.
     */
    private fun createTimeRemainingBadge(timeRemainingMillis: Long): Badge {
        val timeRemainingHours = TimeUnit.MILLISECONDS.toHours(timeRemainingMillis).coerceAtLeast(1)

        val badgeMessage = if (timeRemainingHours >= HOURS_IN_DAY) {
            val daysRemaining = timeRemainingHours / HOURS_IN_DAY
            stringTranslator.get(
                "layout.server_driven_ui.flash_sale_tile.days_remaining",
                mapOf("count" to daysRemaining),
            )
        } else {
            stringTranslator.get(
                "layout.server_driven_ui.flash_sale_tile.hours_remaining",
                mapOf("count" to timeRemainingHours),
            )
        }

        return Badge(
            type = Badge.BadgeType.BADGE_TYPE_UNKNOWN,
            displayToUser = true,
            style = BadgeStyle(
                badgeMessage = badgeMessage,
                responsiveBadgeMessage = ResponsiveBadgeText(mobileAndAbove = badgeMessage),
                textColor = ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE,
                backgroundColor = ColorTokenKey.DECORATIVE_SHADE_30,
            ),
        )
    }
}
