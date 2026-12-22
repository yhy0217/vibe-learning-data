package com.faire.flash_sales

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_CTA_LINK
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.layout.server_driven_ui_converters.utils.SDUIBannerComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.Alignment
import com.faire.proto.data.BannerVariant
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.Image
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.ServerColor
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.slate.foundations.Color
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FLASH_DEALS_BANNER_IMAGE_WIDTH = 1125L
private const val FLASH_DEALS_BANNER_IMAGE_HEIGHT = 528L

/**
 * Image URLs for Flash Sales Page banner backgrounds.
 * These rotate to provide variety across visits.
 */
private val FLASH_SALES_PAGE_BANNER_IMAGE_URLS = listOf(
    "${FASTLY_CDN_BASE_URL}/954a6862f4f1f4496040fc1625ae139fbc58f3d7fa75073f51d6eaf07fd2654a.jpeg",
    "${FASTLY_CDN_BASE_URL}/6fa5a51ebce04afbcbb2c8ad08e0af69c2a09521c784cd762f7ef6b6aaedc7b9.jpeg",
    "${FASTLY_CDN_BASE_URL}/58c956eae5e6059a7dc536bbbbccd65a8ddc193a390859e5c03d1c526dae51ae.jpeg",
)

/**
 * Provides banner components for the Flash Sales Page using the new SDUIBannerComponentFactory.
 *
 * This replaces the legacy LayoutElement approach (AppCatNavBannerStorage.getFlashDealsBanner)
 * and creates banner components directly for SDUI consumption.
 */
@Singleton
@TagProductArea(ProductArea.FLASH_SALES)
internal class FlashSalesPageBannerProvider @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val settings: Settings,
) {
    fun createBanner(requestId: String, isWarehouseSale: Boolean = false): Component {
        return if (isWarehouseSale) {
            createWarehouseSaleBanner(requestId)
        } else {
            createFlashSalesBanner(requestId)
        }
    }

    private fun createWarehouseSaleBanner(requestId: String): Component {
        val bannerSpecs = settings.get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_BANNER)
        val textColor = if (bannerSpecs.darkMode == true) {
            ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE
        } else {
            ColorTokenKey.CORE_TEXT_PRIMARY
        }
        val backgroundImage = Image(
            url = bannerSpecs.bgImageMobileUrl ?: bannerSpecs.bgImageSmallUrl,
            width = FLASH_DEALS_BANNER_IMAGE_WIDTH,
            height = FLASH_DEALS_BANNER_IMAGE_HEIGHT,
        )

        return SDUIBannerComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                backgroundColor = bannerSpecs.bgColor?.let { ServerColor(colorHexValue = it) },
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                    responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                    responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                ),
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    responsiveHorizontalSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                ),
                contentWidth = ContentWidth.DESKTOP_XLARGE,
            ),
            bannerStyle = SDUIBannerComponentFactory.StyleSpec(
                variant = BannerVariant.IMAGE_BANNER,
                backgroundColorSpec = bannerSpecs.bgColor?.let { hex ->
                    SDUIBannerComponentFactory.BackgroundColorSpec.Hex(hex)
                } ?: SDUIBannerComponentFactory.BackgroundColorSpec.Default,
                verticalContentAlignment = Alignment.ALIGNMENT_CENTER,
            ),
            text = SDUIBannerComponentFactory.TextSpec(
                title = SDUITextFactory.createSDUIText(
                    content = bannerSpecs.mobileTitle ?: bannerSpecs.title ?: "",
                    type = TextStyleType.PAGE_HEADER,
                    color = textColor,
                    textJustification = TextJustification.CENTER,
                ),
                description = listOf(
                    SDUITextFactory.createSDUIText(
                        content = bannerSpecs.mobileSubtitle ?: bannerSpecs.subtitle ?: "",
                        type = TextStyleType.PARAGRAPH,
                        color = textColor,
                        textJustification = TextJustification.CENTER,
                    ),
                ),
            ),
            image = SDUIBannerComponentFactory.ImageSpec.Static(
                images = listOf(backgroundImage),
            ),
            button = bannerSpecs.flashSalePageCtaText?.let { ctaText ->
                SDUIButton(
                    button = ButtonUIElement(
                        label = ctaText,
                        variant = ButtonUIElement.ButtonVariant.TERTIARY,
                        size = ButtonUIElement.ButtonSize.SMALL,
                    ),
                    onClick = listOf(
                        Action(
                            navigate = NavigateAction(
                                link = settings.get(SEASONAL_WAREHOUSE_SALE_CTA_LINK),
                            ),
                        ),
                    ),
                )
            },
            onClick = listOf(),
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = "warehouse_sale_page_banner",
                componentInstanceIdentifier = "warehouse_sale_page_banner",
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
                componentContainerData = null,
            ),
        )
    }

    private fun createFlashSalesBanner(requestId: String): Component {
        val backgroundImage = Image(
            url = FLASH_SALES_PAGE_BANNER_IMAGE_URLS.random(),
            width = FLASH_DEALS_BANNER_IMAGE_WIDTH,
            height = FLASH_DEALS_BANNER_IMAGE_HEIGHT,
        )

        return SDUIBannerComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                backgroundColor = ServerColor(slateColor = Color.SURFACE_PRIMARY),
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                    responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                    responsiveBottomSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.R),
                ),
                horizontalSpacing = SDUIComponentContainerFactory.HorizontalSpacing.ResponsiveSpacing(
                    responsiveHorizontalSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
                ),
                contentWidth = ContentWidth.DESKTOP_XLARGE,
            ),
            bannerStyle = SDUIBannerComponentFactory.StyleSpec(
                variant = BannerVariant.IMAGE_BANNER,
                backgroundColorSpec = SDUIBannerComponentFactory.BackgroundColorSpec.Default,
                verticalContentAlignment = Alignment.ALIGNMENT_CENTER,
            ),
            text = SDUIBannerComponentFactory.TextSpec(
                tagline = SDUITextFactory.createSDUIText(
                    content = stringTranslator.get("layout.flash_deals_tagline"),
                    type = TextStyleType.PARAGRAPH,
                    decorators = listOf(TextDecorator.EMPHASIS),
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    textJustification = TextJustification.CENTER,
                ),
                title = SDUITextFactory.createSDUIText(
                    content = stringTranslator.get("layout.flash_deals_title"),
                    type = TextStyleType.PAGE_HEADER,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    textJustification = TextJustification.CENTER,
                ),
                description = listOf(
                    SDUITextFactory.createSDUIText(
                        content = stringTranslator.get("layout.flash_deals_description"),
                        type = TextStyleType.PARAGRAPH,
                        color = ColorTokenKey.CORE_TEXT_PRIMARY,
                        textJustification = TextJustification.CENTER,
                    ),
                ),
            ),
            image = SDUIBannerComponentFactory.ImageSpec.Static(
                images = listOf(backgroundImage),
            ),
            button = null, // No button needed for this banner
            onClick = listOf(), // Banner itself is not clickable, tiles below are
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = "flash_sales_page_banner",
                componentInstanceIdentifier = "flash_sales_page_banner",
                requiredForPageLoadAnalytics = false,
                requestId = requestId,
                componentContainerData = null,
            ),
        )
    }
}
