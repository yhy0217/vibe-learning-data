package com.faire.flash_sales

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting
import com.faire.flash_sales.settings.SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_CTA_LINK
import com.faire.localization.StringTranslator
import com.faire.proto.data.Alignment
import com.faire.proto.data.BannerVariant
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.TextJustification
import com.faire.proto.orders.flash_sales.WarehouseSaleBannerSpecs
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FLASH_SALES)
internal class FlashSalesPageBannerProviderTest {
    private val stringTranslator = mockk<StringTranslator>()
    private val settings = mockk<Settings>()

    private lateinit var bannerProvider: FlashSalesPageBannerProvider

    @BeforeEach
    fun setup() {
        every { stringTranslator.get("layout.flash_deals_tagline") } returns "Flash Deals"
        every { stringTranslator.get("layout.flash_deals_title") } returns "Here today, gone tomorrow"
        every { stringTranslator.get("layout.flash_deals_description") } returns
            "Get the deepest discounts on great finds from our warehouse."

        bannerProvider = FlashSalesPageBannerProvider(
            stringTranslator = stringTranslator,
            settings = settings,
        )
    }

    @Test
    fun `createBanner returns flash deals banner component with correct structure`() {
        val banner = bannerProvider.createBanner("test_request_id")

        assertThat(banner).isNotNull()
        assertThat(banner.bannerComponent).isNotNull()
        assertThat(banner.loggingData).isNotNull()
    }

    @Test
    fun `createBanner uses IMAGE_BANNER variant for flash deals`() {
        val banner = bannerProvider.createBanner("test_request_id")

        assertThat(banner.bannerComponent?.style?.variant).isEqualTo(BannerVariant.IMAGE_BANNER)
    }

    @Test
    fun `createBanner includes all text content with correct color and justification`() {
        val banner = bannerProvider.createBanner("test_request_id")

        val bannerComponent = banner.bannerComponent!!

        assertThat(bannerComponent.bannerTagline).isNotNull()
        assertThat(bannerComponent.bannerTagline!!.slateTextSegments.single().content).isEqualTo("Flash Deals")
        assertThat(bannerComponent.bannerTagline!!.slateTextSegments.single().color)
            .isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        assertThat(bannerComponent.bannerTagline!!.textJustification)
            .isEqualTo(TextJustification.CENTER)

        assertThat(bannerComponent.bannerTitle).isNotNull()
        assertThat(bannerComponent.bannerTitle!!.slateTextSegments.single().content).isEqualTo("Here today, gone tomorrow")
        assertThat(bannerComponent.bannerTitle!!.slateTextSegments.single().color)
            .isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        assertThat(bannerComponent.bannerTitle!!.textJustification)
            .isEqualTo(TextJustification.CENTER)

        assertThat(bannerComponent.bannerDescription).hasSize(1)
        assertThat(bannerComponent.bannerDescription.single().slateTextSegments.single().content)
            .isEqualTo("Get the deepest discounts on great finds from our warehouse.")
        assertThat(bannerComponent.bannerDescription.single().slateTextSegments.single().color)
            .isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        assertThat(bannerComponent.bannerDescription.single().textJustification)
            .isEqualTo(TextJustification.CENTER)
    }

    @Test
    fun `createBanner includes background image`() {
        val banner = bannerProvider.createBanner("test_request_id")

        val bannerComponent = banner.bannerComponent!!
        assertThat(bannerComponent.images).isNotEmpty()
        assertThat(bannerComponent.images.single().url).contains("/fastly")
    }

    @Test
    fun `createBanner has correct logging data`() {
        val banner = bannerProvider.createBanner("test_request_id")

        assertThat(banner.loggingData?.componentName).isEqualTo("flash_sales_page_banner")
        assertThat(banner.loggingData?.componentInstanceIdentifier).isEqualTo("flash_sales_page_banner")
    }

    @Test
    fun `createBanner is not clickable`() {
        val banner = bannerProvider.createBanner("test_request_id")

        assertThat(banner.bannerComponent?.onClick).isEmpty()
    }

    @Test
    fun `createBanner has no button`() {
        val banner = bannerProvider.createBanner("test_request_id")

        assertThat(banner.bannerComponent?.bannerButton).isNull()
    }

    @Test
    fun `createBanner legacy TextElement fields also have centered text justification`() {
        val banner = bannerProvider.createBanner("test_request_id")

        val bannerComponent = banner.bannerComponent!!

        assertThat(bannerComponent.tagline?.style?.textJustification)
            .isEqualTo(TextJustification.CENTER)
        assertThat(bannerComponent.title?.style?.textJustification)
            .isEqualTo(TextJustification.CENTER)
        assertThat(bannerComponent.description).hasSize(1)
        assertThat(bannerComponent.description.single().style?.textJustification)
            .isEqualTo(TextJustification.CENTER)
    }

    @Test
    fun `createBanner has vertically centered content`() {
        val banner = bannerProvider.createBanner("test_request_id")

        assertThat(banner.bannerComponent?.verticalContentAlignment)
            .isEqualTo(Alignment.ALIGNMENT_CENTER)
    }

    @Test
    fun `warehouse sale banner uses settings-driven content`() {
        val bannerSpecs = WarehouseSaleBannerSpecs(
            mobileTitle = "Warehouse Sale",
            mobileSubtitle = "60% off thousands of items",
            bgImageMobileUrl = "https://example.com/warehouse-banner.png",
            bgColor = "#BB8D60",
            darkMode = true,
            flashSalePageCtaText = "Shop Now",
        )
        every { settings.get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_BANNER) } returns bannerSpecs
        every { settings.get(SEASONAL_WAREHOUSE_SALE_CTA_LINK) } returns "/flash-sale?seasonal-warehouse-sales=1"

        val banner = bannerProvider.createBanner("test_request_id", isWarehouseSale = true)

        val bannerComponent = banner.bannerComponent!!
        assertThat(bannerComponent.bannerTitle!!.slateTextSegments.single().content)
            .isEqualTo("Warehouse Sale")
        assertThat(bannerComponent.bannerDescription.single().slateTextSegments.single().content)
            .isEqualTo("60% off thousands of items")
        assertThat(bannerComponent.images.single().url)
            .isEqualTo("https://example.com/warehouse-banner.png")
    }

    @Test
    fun `warehouse sale banner uses inverse text color when dark mode is true`() {
        val bannerSpecs = WarehouseSaleBannerSpecs(
            mobileTitle = "Warehouse Sale",
            mobileSubtitle = "Big discounts",
            bgImageMobileUrl = "https://example.com/banner.png",
            bgColor = "#BB8D60",
            darkMode = true,
            flashSalePageCtaText = "Shop Now",
        )
        every { settings.get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_BANNER) } returns bannerSpecs
        every { settings.get(SEASONAL_WAREHOUSE_SALE_CTA_LINK) } returns "/flash-sale?seasonal-warehouse-sales=1"

        val banner = bannerProvider.createBanner("test_request_id", isWarehouseSale = true)

        val bannerComponent = banner.bannerComponent!!
        assertThat(bannerComponent.bannerTitle!!.slateTextSegments.single().color)
            .isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE)
        assertThat(bannerComponent.bannerDescription.single().slateTextSegments.single().color)
            .isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE)
    }

    @Test
    fun `warehouse sale banner uses primary text color when dark mode is false`() {
        val bannerSpecs = WarehouseSaleBannerSpecs(
            mobileTitle = "Warehouse Sale",
            mobileSubtitle = "Big discounts",
            bgImageMobileUrl = "https://example.com/banner.png",
            bgColor = "#ECE3D2",
            darkMode = false,
            flashSalePageCtaText = "Shop Now",
        )
        every { settings.get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_BANNER) } returns bannerSpecs
        every { settings.get(SEASONAL_WAREHOUSE_SALE_CTA_LINK) } returns "/flash-sale?seasonal-warehouse-sales=1"

        val banner = bannerProvider.createBanner("test_request_id", isWarehouseSale = true)

        val bannerComponent = banner.bannerComponent!!
        assertThat(bannerComponent.bannerTitle!!.slateTextSegments.single().color)
            .isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        assertThat(bannerComponent.bannerDescription.single().slateTextSegments.single().color)
            .isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
    }

    @Test
    fun `warehouse sale banner has correct logging data`() {
        val bannerSpecs = WarehouseSaleBannerSpecs(
            mobileTitle = "Warehouse Sale",
            bgImageMobileUrl = "https://example.com/banner.png",
            bgColor = "#BB8D60",
            darkMode = true,
            flashSalePageCtaText = "Shop Now",
        )
        every { settings.get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_BANNER) } returns bannerSpecs
        every { settings.get(SEASONAL_WAREHOUSE_SALE_CTA_LINK) } returns "/flash-sale?seasonal-warehouse-sales=1"

        val banner = bannerProvider.createBanner("test_request_id", isWarehouseSale = true)

        assertThat(banner.loggingData?.componentName).isEqualTo("warehouse_sale_page_banner")
        assertThat(banner.loggingData?.componentInstanceIdentifier).isEqualTo("warehouse_sale_page_banner")
    }

    @Test
    fun `warehouse sale banner has hex background color from settings`() {
        val bannerSpecs = WarehouseSaleBannerSpecs(
            mobileTitle = "Warehouse Sale",
            bgImageMobileUrl = "https://example.com/banner.png",
            bgColor = "#BB8D60",
            darkMode = true,
            flashSalePageCtaText = "Shop Now",
        )
        every { settings.get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_BANNER) } returns bannerSpecs
        every { settings.get(SEASONAL_WAREHOUSE_SALE_CTA_LINK) } returns "/flash-sale?seasonal-warehouse-sales=1"

        val banner = bannerProvider.createBanner("test_request_id", isWarehouseSale = true)

        assertThat(banner.bannerComponent?.style?.backgroundColorHex).isEqualTo("#BB8D60")
        assertThat(banner.bannerComponent?.style?.backgroundServerColor?.colorHexValue).isEqualTo("#BB8D60")
    }

    @Test
    fun `warehouse sale banner has Shop Now tertiary button`() {
        val bannerSpecs = WarehouseSaleBannerSpecs(
            mobileTitle = "Warehouse Sale",
            mobileSubtitle = "Big discounts",
            bgImageMobileUrl = "https://example.com/banner.png",
            bgColor = "#BB8D60",
            darkMode = true,
            flashSalePageCtaText = "Shop Now",
        )
        every { settings.get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_BANNER) } returns bannerSpecs
        every { settings.get(SEASONAL_WAREHOUSE_SALE_CTA_LINK) } returns "/flash-sale?seasonal-warehouse-sales=1"

        val banner = bannerProvider.createBanner("test_request_id", isWarehouseSale = true)

        val bannerButton = banner.bannerComponent?.bannerButton
        assertThat(bannerButton).isNotNull()
        assertThat(bannerButton?.button?.label).isEqualTo("Shop Now")
        assertThat(bannerButton?.button?.variant).isEqualTo(ButtonUIElement.ButtonVariant.TERTIARY)
        assertThat(bannerButton?.button?.size).isEqualTo(ButtonUIElement.ButtonSize.SMALL)
    }

    @Test
    fun `warehouse sale banner button navigates to CTA link from settings`() {
        val bannerSpecs = WarehouseSaleBannerSpecs(
            mobileTitle = "Warehouse Sale",
            mobileSubtitle = "Big discounts",
            bgImageMobileUrl = "https://example.com/banner.png",
            bgColor = "#BB8D60",
            darkMode = true,
            flashSalePageCtaText = "Shop Now",
        )
        every { settings.get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_BANNER) } returns bannerSpecs
        every { settings.get(SEASONAL_WAREHOUSE_SALE_CTA_LINK) } returns "/flash-sale?seasonal-warehouse-sales=1"

        val banner = bannerProvider.createBanner("test_request_id", isWarehouseSale = true)

        val navigateAction = banner.bannerComponent?.bannerButton?.onClick?.single()?.navigate
        assertThat(navigateAction).isNotNull()
        assertThat(navigateAction?.link).isEqualTo("/flash-sale?seasonal-warehouse-sales=1")
    }

    @Test
    fun `warehouse sale banner has no button when flashSalePageCtaText is null`() {
        val bannerSpecs = WarehouseSaleBannerSpecs(
            mobileTitle = "Warehouse Sale",
            mobileSubtitle = "Big discounts",
            bgImageMobileUrl = "https://example.com/banner.png",
            bgColor = "#BB8D60",
            darkMode = true,
            flashSalePageCtaText = null,
        )
        every { settings.get(SeasonalWarehouseSaleSetting.SEASONAL_WAREHOUSE_SALE_BANNER) } returns bannerSpecs

        val banner = bannerProvider.createBanner("test_request_id", isWarehouseSale = true)

        assertThat(banner.bannerComponent?.bannerButton).isNull()
    }
}
