package com.faire.flash_sales

import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.Clock
import com.faire.layout.ComponentContainerDefinitionConverter
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.localization.MoneyFormatter
import com.faire.localization.StringTranslator
import com.faire.proto.badges.ResponsiveBadgeText
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FlashSale
import com.faire.proto.data.Image
import com.faire.proto.data.SearchFlashSale
import com.faire.proto.data.SearchFlashSaleBrand
import com.faire.proto.data.SearchFlashSaleItem
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextStyleType
import com.faire.proto.slate.foundations.Color
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

private const val TEST_CURRENT_TIME_MILLIS = 1700000000000L

@TagProductArea(ProductArea.FLASH_SALES)
internal class FlashSalesPageBuilderTest {

    private val mockStringTranslator = mockk<StringTranslator>()
    private val mockMoneyFormatter = mockk<MoneyFormatter>()
    private val mockUrlFactoryBuilderProvider = mockk<UrlFactory.Builder.Provider>()
    private val mockUrlFactoryBuilder = mockk<UrlFactory.Builder>()
    private val mockUrlFactory = mockk<UrlFactory>()
    private val mockNavigationResolver = mockk<SDUINavigationLinkResolver>()
    private val mockClock = mockk<Clock>()

    private lateinit var converter: FlashSalesPageBuilder

    private val testBrandToken = "b_test_brand"

    @BeforeEach
    fun setUp() {
        // Setup clock to return a fixed time
        every { mockClock.currentTimeMillis() } returns TEST_CURRENT_TIME_MILLIS

        // Setup URL factory mocking chain
        every { mockUrlFactoryBuilderProvider.get() } returns mockUrlFactoryBuilder
        every { mockUrlFactoryBuilder.build(any()) } returns mockUrlFactory
        every { mockUrlFactory.flashSaleFor(any()) } returns "https://faire.com/flash-sale/fs_123".toHttpUrl()

        // Mock navigation resolver to return the URL string
        every { mockNavigationResolver.resolveLink(any()) } returns "https://faire.com/flash-sale/fs_123"

        // Mock string translations
        every {
            mockStringTranslator.get("layout_element.flash_sale.discount_percentage_display_text", any<Any>())
        } returns "50% off"
        every {
            mockStringTranslator.get("layout.server_driven_ui.flash_sale_tile.sku_and_item_count", any<Map<String, Any>>())
        } returns "1 SKU \u00B7 8 items"
        every {
            mockStringTranslator.get(
                "layout.server_driven_ui.flash_sale_tile.sku_and_item_count",
                any<Map<String, Any>>(),
            )
        } returns "2 SKUs \u00B7 18 items"
        every {
            mockStringTranslator.get("layout.server_driven_ui.flash_sale_tile.days_remaining", any<Map<String, Any>>())
        } returns "2 days left"
        every {
            mockStringTranslator.get("layout.server_driven_ui.flash_sale_tile.hours_remaining", any<Map<String, Any>>())
        } returns "5 hours left"

        // Mock money formatter
        every { mockMoneyFormatter.format(any()) } returns "$50.00"

        mockkObject(ComponentContainerDefinitionConverter)
        every {
            ComponentContainerDefinitionConverter.getComponentContainerDefinition(any())
        } returns null

        converter = FlashSalesPageBuilder(
            stringTranslator = mockStringTranslator,
            moneyFormatter = mockMoneyFormatter,
            urlFactoryBuilderProvider = mockUrlFactoryBuilderProvider,
            navigationResolver = mockNavigationResolver,
            clock = mockClock,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `buildLayoutComponents returns null when flash sales list is empty`() {
        val result = converter.buildLayoutComponents(
            flashSales = listOf(),
            brands = mapOf(),
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNull()
    }

    @Test
    fun `buildLayoutComponents creates grid layout with flash sale tiles`() {
        val flashSale1 = createSearchFlashSale(
            token = "fs_123",
            expireAt = TEST_CURRENT_TIME_MILLIS + TimeUnit.DAYS.toMillis(2),
        )
        val flashSale2 = createSearchFlashSale(
            token = "fs_456",
            expireAt = TEST_CURRENT_TIME_MILLIS + TimeUnit.HOURS.toMillis(5),
        )

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSale1, flashSale2),
            brands = createBrandsMap(),
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        assertThat(result!!.components).hasSize(2)
        assertThat(result.layout?.flowLayout).isNotNull()
    }

    @Test
    fun `buildLayoutComponents filters out expired flash sales`() {
        val activeFlashSale = createSearchFlashSale(
            token = "fs_active",
            expireAt = TEST_CURRENT_TIME_MILLIS + TimeUnit.DAYS.toMillis(1),
        )
        val expiredFlashSale = createSearchFlashSale(
            token = "fs_expired",
            expireAt = TEST_CURRENT_TIME_MILLIS - TimeUnit.HOURS.toMillis(1),
        )

        val result = converter.buildLayoutComponents(
            flashSales = listOf(activeFlashSale, expiredFlashSale),
            brands = createBrandsMap(),
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        assertThat(result!!.components).hasSize(1)
        assertThat(result.components.single().tileWrapperComponent?.tile?.loggingData?.instanceIdentifier)
            .isEqualTo("fs_active")
    }

    @Test
    fun `buildLayoutComponents filters out flash sales without tokens`() {
        val flashSaleWithToken = createSearchFlashSale(token = "fs_123")
        val flashSaleWithoutToken = createSearchFlashSale(token = null)

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSaleWithToken, flashSaleWithoutToken),
            brands = createBrandsMap(),
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        assertThat(result!!.components).hasSize(1)
    }

    @Test
    fun `buildLayoutComponents keeps flash sales without product images using brand image fallback`() {
        val flashSaleWithImages = createSearchFlashSale(
            token = "fs_with_images",
            items = listOf(createSearchFlashSaleItem(hasImage = true)),
        )
        val flashSaleWithoutImages = createSearchFlashSale(
            token = "fs_without_images",
            items = listOf(),
        )
        val brandsMap = mapOf(
            testBrandToken to SearchFlashSaleBrand(
                name = "Test Brand",
                squaredImage = Image(url = "https://example.com/brand.jpg", altText = "Brand image"),
            ),
        )

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSaleWithImages, flashSaleWithoutImages),
            brands = brandsMap,
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        assertThat(result!!.components).hasSize(2)
        val tileWithoutProductImages = result.components[1].tileWrapperComponent?.tile?.sduiFlashSaleTile!!
        assertThat(tileWithoutProductImages.productImages).hasSize(1)
        assertThat(tileWithoutProductImages.productImages.single().url).isEqualTo("https://example.com/brand.jpg")
    }

    @Test
    fun `buildLayoutComponents keeps flash sales with empty images when no brand image available`() {
        val flashSaleWithoutImages = createSearchFlashSale(
            token = "fs_without_images",
            items = listOf(),
        )
        val brandsMap = mapOf(
            testBrandToken to SearchFlashSaleBrand(name = "Test Brand"),
        )

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSaleWithoutImages),
            brands = brandsMap,
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        assertThat(result!!.components).hasSize(1)
        val tile = result.components.single().tileWrapperComponent?.tile?.sduiFlashSaleTile!!
        assertThat(tile.productImages).isEmpty()
    }

    @Test
    fun `buildLayoutComponents uses brand name from brands map`() {
        val customBrandToken = "b_custom_brand"
        val flashSale = createSearchFlashSale(
            token = "fs_123",
            brandToken = customBrandToken,
        )
        val brandsMap = mapOf(
            customBrandToken to SearchFlashSaleBrand(name = "Custom Brand Name"),
        )

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSale),
            brands = brandsMap,
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        val tile = result!!.components.single().tileWrapperComponent?.tile!!
        assertThat(tile.sduiFlashSaleTile!!.collectionName?.slateTextSegments?.single()?.content)
            .isEqualTo("Custom Brand Name")
    }

    @Test
    fun `buildLayoutComponents includes both discounted and original price`() {
        val flashSale = createSearchFlashSale(
            token = "fs_123",
            discountPercentage = 30L,
            originalPrice = moneyOf(10000L, CurrencyUnit.USD),
        )
        every { mockMoneyFormatter.format(moneyOf(7000L, CurrencyUnit.USD)) } returns "$70.00"
        every { mockMoneyFormatter.format(moneyOf(10000L, CurrencyUnit.USD)) } returns "$100.00"

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSale),
            brands = createBrandsMap(),
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        val tile = result!!.components.single().tileWrapperComponent?.tile!!
        assertThat(tile.sduiFlashSaleTile!!.priceText?.slateTextSegments?.single()?.content).isEqualTo("$70.00")
        assertThat(tile.sduiFlashSaleTile!!.priceText?.slateTextSegments?.single()?.color)
            .isEqualTo(ColorTokenKey.DECORATIVE_SHADE_30)
        assertThat(tile.sduiFlashSaleTile!!.originalPriceText?.slateTextSegments?.single()?.content).isEqualTo("$100.00")
    }

    @Test
    fun `buildLayoutComponents shows time remaining badge`() {
        val flashSale = createSearchFlashSale(
            token = "fs_123",
            expireAt = TEST_CURRENT_TIME_MILLIS + TimeUnit.DAYS.toMillis(2),
        )

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSale),
            brands = createBrandsMap(),
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        val tile = result!!.components.single().tileWrapperComponent?.tile!!
        assertThat(tile.sduiFlashSaleTile!!.tileBadge).isNotNull()
        assertThat(tile.sduiFlashSaleTile!!.tileBadge!!.style?.badgeMessage).isEqualTo("2 days left")
        assertThat(tile.sduiFlashSaleTile!!.tileBadge!!.style?.responsiveBadgeMessage)
            .isEqualTo(ResponsiveBadgeText(mobileAndAbove = "2 days left"))
        assertThat(tile.sduiFlashSaleTile!!.tileBadge!!.style?.backgroundColor)
            .isEqualTo(ColorTokenKey.DECORATIVE_SHADE_30)
    }

    @Test
    fun `buildLayoutComponents shows hours remaining when less than a day`() {
        val flashSale = createSearchFlashSale(
            token = "fs_123",
            expireAt = TEST_CURRENT_TIME_MILLIS + TimeUnit.HOURS.toMillis(5),
        )

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSale),
            brands = createBrandsMap(),
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        val tile = result!!.components.single().tileWrapperComponent?.tile!!
        assertThat(tile.sduiFlashSaleTile!!.tileBadge!!.style?.badgeMessage).isEqualTo("5 hours left")
        assertThat(tile.sduiFlashSaleTile!!.tileBadge!!.style?.responsiveBadgeMessage)
            .isEqualTo(ResponsiveBadgeText(mobileAndAbove = "5 hours left"))
    }

    @Test
    fun `buildLayoutComponents uses sku and item count summary`() {
        every {
            mockStringTranslator.get(
                "layout.server_driven_ui.flash_sale_tile.sku_and_item_count",
                mapOf("skuCount" to 2L, "itemCount" to 8L),
            )
        } returns "2 SKUs \u00B7 8 items"

        val flashSale = createSearchFlashSale(
            token = "fs_123",
            items = listOf(
                createSearchFlashSaleItem(quantity = 5L),
                createSearchFlashSaleItem(quantity = 3L),
            ),
        )

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSale),
            brands = createBrandsMap(),
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        val tile = result!!.components.single().tileWrapperComponent?.tile!!
        assertThat(tile.sduiFlashSaleTile!!.itemCountText?.slateTextSegments?.single()?.content)
            .isEqualTo("2 SKUs \u00B7 8 items")
    }

    @Test
    fun `buildLayoutComponents wraps tiles in TileWrapperComponent`() {
        val flashSale = createSearchFlashSale(token = "fs_123")

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSale),
            brands = createBrandsMap(),
            isMobileApp = false,
            requestId = "test_request_id",
        )

        assertThat(result).isNotNull()
        val component = result!!.components.single()
        assertThat(component.tileWrapperComponent).isNotNull()
        assertThat(component.tileWrapperComponent?.tile).isNotNull()
        assertThat(component.tileWrapperComponent?.tile?.sduiFlashSaleTile).isNotNull()
        with(component.tileWrapperComponent!!.tile!!.style!!) {
            assertThat(backgroundServerColor?.slateColor).isEqualTo(Color.SURFACE_PRIMARY)
            assertThat(backgroundColor).isEqualTo(ColorTokenKey.CORE_BACKGROUND_PRIMARY)
        }
    }

    @Test
    fun `buildLayoutComponents sets imageAspectRatio on flash sale tiles`() {
        val flashSale = createSearchFlashSale(token = "fs_123")

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSale),
            brands = createBrandsMap(),
            isMobileApp = false,
            requestId = "test_request_id",
        )

        val imageAspectRatio = result!!.components.single().tileWrapperComponent!!.tile!!.sduiFlashSaleTile!!.imageAspectRatio!!
        with(imageAspectRatio) {
            assertThat(mobileAndAbove).isEqualTo(0.75f)
            assertThat(tabletAndAbove).isEqualTo(0.75f)
            assertThat(desktopAndAbove).isEqualTo(0.75f)
        }
    }

    @Test
    fun `buildLayoutComponents creates grid layout with correct responsive widths`() {
        val flashSale1 = createSearchFlashSale(token = "fs_123")
        val flashSale2 = createSearchFlashSale(token = "fs_456")

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSale1, flashSale2),
            brands = createBrandsMap(),
            isMobileApp = false,
            requestId = "test_request_id",
        )
        val componentWidths = result!!.layout!!.flowLayout!!.componentWidths!!

        with(componentWidths) {
            // Mobile: 50f per tile (2 tiles per row)
            assertThat(mobileAndAbove).containsExactly(50f, 50f)

            // Tablet: 20f per tile (5 tiles per row)
            assertThat(tabletAndAbove).containsExactly(20f, 20f)

            // Desktop: 20f per tile (5 tiles per row)
            assertThat(desktopAndAbove).containsExactly(20f, 20f)
        }
    }

    @Test
    fun `buildLayoutComponents renders flash sale tile styling`() {
        every { mockMoneyFormatter.format(moneyOf(7000L, CurrencyUnit.USD)) } returns "$70.00"
        every { mockMoneyFormatter.format(moneyOf(10000L, CurrencyUnit.USD)) } returns "$100.00"
        every {
            mockStringTranslator.get(
                "layout.server_driven_ui.flash_sale_tile.sku_and_item_count",
                mapOf("skuCount" to 2L, "itemCount" to 18L),
            )
        } returns "2 SKUs \u00B7 18 items"
        val flashSale = createSearchFlashSale(
            token = "fs_123",
            discountPercentage = 30L,
            originalPrice = moneyOf(10000L, CurrencyUnit.USD),
            items = listOf(
                createSearchFlashSaleItem(quantity = 10L),
                createSearchFlashSaleItem(quantity = 8L),
            ),
        )

        val result = converter.buildLayoutComponents(
            flashSales = listOf(flashSale),
            brands = createBrandsMap(),
            isMobileApp = true,
            requestId = "test_request_id",
        )

        val tile = result!!.components.single().tileWrapperComponent!!.tile!!.sduiFlashSaleTile!!

        val priceSegment = tile.priceText!!.slateTextSegments.single()
        assertThat(priceSegment.type).isEqualTo(TextStyleType.PARAGRAPH)
        assertThat(priceSegment.color).isEqualTo(ColorTokenKey.DECORATIVE_SHADE_30)
        assertThat(priceSegment.decorators).containsExactly(TextDecorator.EMPHASIS)

        val originalPriceSegment = tile.originalPriceText!!.slateTextSegments.single()
        assertThat(originalPriceSegment.type).isEqualTo(TextStyleType.LABEL)
        assertThat(originalPriceSegment.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        assertThat(originalPriceSegment.decorators).containsExactly(TextDecorator.STRIKE_THROUGH)

        val discountSegment = tile.discountText!!.slateTextSegments.single()
        assertThat(discountSegment.type).isEqualTo(TextStyleType.LABEL)
        assertThat(discountSegment.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)

        val itemCountSegment = tile.itemCountText!!.slateTextSegments.single()
        assertThat(itemCountSegment.content).isEqualTo("2 SKUs \u00B7 18 items")
        assertThat(itemCountSegment.type).isEqualTo(TextStyleType.LABEL)
        assertThat(itemCountSegment.color).isEqualTo(ColorTokenKey.CORE_TEXT_SECONDARY)
    }

    private fun createSearchFlashSale(
        token: String? = "fs_test",
        brandToken: String = testBrandToken,
        discountPercentage: Long? = 50L,
        originalPrice: FaireMoney? = moneyOf(10000L, CurrencyUnit.USD),
        expireAt: Long = TEST_CURRENT_TIME_MILLIS + TimeUnit.DAYS.toMillis(1),
        items: List<SearchFlashSaleItem> = listOf(createSearchFlashSaleItem()),
    ): SearchFlashSale {
        return SearchFlashSale(
            token = token,
            brandToken = brandToken,
            discountPercentage = discountPercentage,
            originalPrice = originalPrice,
            expireAt = expireAt,
            items = items,
            channel = FlashSale.Channel.FLASH_SALE,
        )
    }

    private fun createSearchFlashSaleItem(
        hasImage: Boolean = true,
        quantity: Long = 1L,
    ): SearchFlashSaleItem {
        val image = if (hasImage) {
            Image(url = "https://example.com/image.jpg", altText = "Product image")
        } else {
            null
        }

        return SearchFlashSaleItem(
            productToken = "po_123",
            productImage = image,
            quantity = quantity,
        )
    }

    private fun createBrandsMap(): Map<String, SearchFlashSaleBrand> {
        return mapOf(
            testBrandToken to SearchFlashSaleBrand(name = "Test Brand"),
        )
    }
}
