package com.faire.layout.category_page.utils

import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.category.CategoryPathIdentifiers.CUSTOM_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.LOCAL_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.NEW_BRANDS
import com.faire.category.CategoryPathIdentifiers.NEW_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.TRENDING_PRODUCTS
import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.promotional_events.PromotionalEventsService
import com.faire.proto.data.Category
import faire.promotional_events.FeaturedPromotionalEvent
import faire.promotional_events.PromotionalEventPhase
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class BrowsePageTitleProviderTest {

    private val categoryPageSubheaderProvider = mockk<CategoryPageSubheaderProvider>(relaxed = true)
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)
    private val promotionalEventsService = mockk<PromotionalEventsService>()
    private val navigationTree = mockk<CategoryTree>(relaxed = true)

    private val provider = BrowsePageTitleProvider(
        categoryPageSubheaderProvider = categoryPageSubheaderProvider,
        stringTranslator = stringTranslator,
        promotionalEventsService = promotionalEventsService,
    )

    @BeforeEach
    fun setUp() {
        every { categoryPageSubheaderProvider.getSubHeader(any()) } returns null
        every { promotionalEventsService.getFeaturedPromotionalEvent(any()) } returns null
    }

    @Test
    fun `getPageTitleSection returns New Brands in category title for new_brands sub-path`() {
        val pathIdentifier = "$NEW_BRANDS|home_living"
        val category = Category(pathIdentifier = pathIdentifier, name = "Home & Living")
        every { navigationTree.findCategoryByNavigationPath(pathIdentifier) } returns category
        every {
            stringTranslator.get("layout.category_page_new_brands_in_category.title", "Home & Living")
        } returns "New Brands in Home & Living"

        val result = provider.getPageTitleSection(
            pathIdentifier = pathIdentifier,
            filterKeys = listOf(),
            layoutElementOrSduiComponents = listOf(),
            navigationTree = navigationTree,
        )

        assertThat(result?.title).isEqualTo("New Brands in Home & Living")
    }

    @Test
    fun `getPageTitleSection returns New in category title for new_products sub-path`() {
        val pathIdentifier = "$NEW_PRODUCTS|apparel"
        val category = Category(pathIdentifier = pathIdentifier, name = "Apparel")
        every { navigationTree.findCategoryByNavigationPath(pathIdentifier) } returns category
        every {
            stringTranslator.get("layout.category_page_new_in_c3.title", "Apparel")
        } returns "New in Apparel"

        val result = provider.getPageTitleSection(
            pathIdentifier = pathIdentifier,
            filterKeys = listOf(),
            layoutElementOrSduiComponents = listOf(),
            navigationTree = navigationTree,
        )

        assertThat(result?.title).isEqualTo("New in Apparel")
    }

    @Test
    fun `getPageTitleSection returns New in parent category title for category sub-path ending with new_products`() {
        val pathIdentifier = "women|$NEW_PRODUCTS"
        val parentCategory = Category(pathIdentifier = "women", name = "Women")
        val category = Category(pathIdentifier = pathIdentifier, name = "New Products")
        every { navigationTree.findCategoryByNavigationPath(pathIdentifier) } returns category
        every { navigationTree.findParentCategory(category) } returns parentCategory
        every {
            stringTranslator.get("layout.category_page_new_in_c3.title", "Women")
        } returns "New in Women"

        val result = provider.getPageTitleSection(
            pathIdentifier = pathIdentifier,
            filterKeys = listOf(),
            layoutElementOrSduiComponents = listOf(),
            navigationTree = navigationTree,
        )

        assertThat(result?.title).isEqualTo("New in Women")
    }

    @Test
    fun `getPageTitleSection returns Custom in category title for custom hub sub-path`() {
        val pathIdentifier = "$CUSTOM_PRODUCTS|home_decor"
        val category = Category(pathIdentifier = pathIdentifier, name = "Home Decor")
        every { navigationTree.findCategoryByNavigationPath(pathIdentifier) } returns category
        every {
            stringTranslator.get("layout.category_page_custom_hub_c2_c3.title", "Home Decor")
        } returns "Custom in Home Decor"

        val result = provider.getPageTitleSection(
            pathIdentifier = pathIdentifier,
            filterKeys = listOf(),
            layoutElementOrSduiComponents = listOf(),
            navigationTree = navigationTree,
        )

        assertThat(result?.title).isEqualTo("Custom in Home Decor")
    }

    @Test
    fun `getPageTitleSection returns category name for custom hub c1`() {
        val category = Category(pathIdentifier = CUSTOM_PRODUCTS, name = "Custom")
        every { navigationTree.findCategoryByNavigationPath(CUSTOM_PRODUCTS) } returns category

        val result = provider.getPageTitleSection(
            pathIdentifier = CUSTOM_PRODUCTS,
            filterKeys = listOf(),
            layoutElementOrSduiComponents = listOf(),
            navigationTree = navigationTree,
        )

        assertThat(result?.title).isEqualTo("Custom")
    }

    @Test
    fun `getPageTitleSection returns Trending products in category title for trending_products sub-path`() {
        val pathIdentifier = "$TRENDING_PRODUCTS|apparel"
        val category = Category(pathIdentifier = pathIdentifier, name = "Apparel")
        every { navigationTree.findCategoryByNavigationPath(pathIdentifier) } returns category
        every {
            stringTranslator.get("layout.category_page_trending_in_c3.title", "Apparel")
        } returns "Trending products in Apparel"

        val result = provider.getPageTitleSection(
            pathIdentifier = pathIdentifier,
            filterKeys = listOf(),
            layoutElementOrSduiComponents = listOf(),
            navigationTree = navigationTree,
        )

        assertThat(result?.title).isEqualTo("Trending products in Apparel")
    }

    @Test
    fun `getPageTitleSection returns Local products in category title for local sub-path`() {
        val pathIdentifier = "$LOCAL_PRODUCTS|home_living"
        val category = Category(pathIdentifier = pathIdentifier, name = "Home & Living")
        every { navigationTree.findCategoryByNavigationPath(pathIdentifier) } returns category
        every {
            stringTranslator.get(
                "layout.category_page_local_in_c2_c3.title",
                mapOf("categoryName" to "Home & Living"),
            )
        } returns "Local products in Home & Living"

        val result = provider.getPageTitleSection(
            pathIdentifier = pathIdentifier,
            filterKeys = listOf(),
            layoutElementOrSduiComponents = listOf(),
            navigationTree = navigationTree,
        )

        assertThat(result?.title).isEqualTo("Local products in Home & Living")
    }

    @Test
    fun `getPageTitleSection returns null when category is not found`() {
        val pathIdentifier = "$NEW_BRANDS|unknown"
        every { navigationTree.findCategoryByNavigationPath(pathIdentifier) } returns null

        val result = provider.getPageTitleSection(
            pathIdentifier = pathIdentifier,
            filterKeys = listOf(),
            layoutElementOrSduiComponents = listOf(),
            navigationTree = navigationTree,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getPageTitleSection returns All Brands title when not during a market`() {
        val category = Category(pathIdentifier = ALL_BRANDS, name = "All Brands")
        every { navigationTree.findCategoryByNavigationPath(ALL_BRANDS) } returns category

        val result = provider.getPageTitleSection(
            pathIdentifier = ALL_BRANDS,
            filterKeys = listOf(),
            layoutElementOrSduiComponents = listOf(),
            navigationTree = navigationTree,
        )

        assertThat(result?.title).isEqualTo("All Brands")
    }

    @ParameterizedTest
    @EnumSource(
        value = PromotionalEventPhase::class,
        names = ["RETAILER_PRE_SHOW", "INSIDER_DAY", "STANDARD_SHOWTIME"],
    )
    fun `getPageTitleSection hides the All Brands title during a market phase`(phase: PromotionalEventPhase) {
        val category = Category(pathIdentifier = ALL_BRANDS, name = "All Brands")
        every { navigationTree.findCategoryByNavigationPath(ALL_BRANDS) } returns category
        every { promotionalEventsService.getFeaturedPromotionalEvent(any()) } returns
            FeaturedPromotionalEvent(currentPhase = phase)

        val result = provider.getPageTitleSection(
            pathIdentifier = ALL_BRANDS,
            filterKeys = listOf(),
            layoutElementOrSduiComponents = listOf(),
            navigationTree = navigationTree,
        )

        assertThat(result).isNull()
    }
}
