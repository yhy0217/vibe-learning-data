package com.faire.layout.browse_landing_page

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class BrowseTabTileGridUtilsTest {
    private val visualNavCategoryTileResolver = mockk<VisualNavCategoryTileResolver>()
    private val navigationTree = mockk<CategoryTree>()
    private val utils = BrowseTabTileGridUtils(visualNavCategoryTileResolver = visualNavCategoryTileResolver)

    private val loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
        componentName = "TestComponent",
        componentInstanceIdentifier = "id",
        requiredForPageLoadAnalytics = false,
        requestId = "request-id",
    )

    @Test
    fun `getCategoryImageUrl by categories returns resolved image url`() {
        val c1 = mockk<Category>()
        val c2 = mockk<Category>()
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = c2,
                navigateFromCategory = c1,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns Image(url = "https://cdn.test/c2.png")

        val result = utils.getCategoryImageUrl(
            navigationTree = navigationTree,
            navigateToCategory = c2,
            navigateFromCategory = c1,
        )

        assertThat(result).isEqualTo("https://cdn.test/c2.png")
    }

    @Test
    fun `getCategoryImageUrl by categories returns null when resolver returns null`() {
        val c1 = mockk<Category>()
        val c2 = mockk<Category>()
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = c2,
                navigateFromCategory = c1,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns null

        val result = utils.getCategoryImageUrl(
            navigationTree = navigationTree,
            navigateToCategory = c2,
            navigateFromCategory = c1,
        )

        assertThat(result).isNull()
    }

    @Test
    fun `getCategoryImageUrl by path returns resolved image url with category as its own navigate-from`() {
        val category = mockk<Category>()
        every { navigationTree.findCategoryByPathIdentifier("featured|fall_shop") } returns category
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = category,
                navigateFromCategory = category,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns Image(url = "https://cdn.test/featured.png")

        val result = utils.getCategoryImageUrl(
            navigationTree = navigationTree,
            categoryPathIdentifier = "featured|fall_shop",
            fallbackImageUrl = "https://cdn.test/fallback.png",
        )

        assertThat(result).isEqualTo("https://cdn.test/featured.png")
    }

    @Test
    fun `getCategoryImageUrl by path returns fallback when path resolves but category has no image`() {
        val category = mockk<Category>()
        every { navigationTree.findCategoryByPathIdentifier("featured|fall_shop") } returns category
        every {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = category,
                navigateFromCategory = category,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
        } returns null

        val result = utils.getCategoryImageUrl(
            navigationTree = navigationTree,
            categoryPathIdentifier = "featured|fall_shop",
            fallbackImageUrl = "https://cdn.test/fallback.png",
        )

        assertThat(result).isEqualTo("https://cdn.test/fallback.png")
    }

    @Test
    fun `getCategoryImageUrl by path returns fallback when path cannot be resolved`() {
        // Non-relaxed resolver mock asserts the resolver isn't invoked: any unstubbed call throws.
        every { navigationTree.findCategoryByPathIdentifier("featured|missing") } returns null

        val result = utils.getCategoryImageUrl(
            navigationTree = navigationTree,
            categoryPathIdentifier = "featured|missing",
            fallbackImageUrl = "https://cdn.test/fallback.png",
        )

        assertThat(result).isEqualTo("https://cdn.test/fallback.png")
    }

    @Test
    fun `getCategoryImageUrl by path returns fallback when path identifier is null`() {
        // Neither the navigationTree nor the resolver should be invoked; non-relaxed mocks throw
        // on any unstubbed call so this is implicit.
        val result = utils.getCategoryImageUrl(
            navigationTree = navigationTree,
            categoryPathIdentifier = null,
            fallbackImageUrl = "https://cdn.test/fallback.png",
        )

        assertThat(result).isEqualTo("https://cdn.test/fallback.png")
    }

    @Test
    fun `getCategoryImageUrl by path defaults fallback to null when omitted`() {
        every { navigationTree.findCategoryByPathIdentifier("featured|missing") } returns null

        val result = utils.getCategoryImageUrl(
            navigationTree = navigationTree,
            categoryPathIdentifier = "featured|missing",
        )

        assertThat(result).isNull()
    }

    @Test
    fun `buildBrowseTabGrid omits the CTA when ctaLink is provided without titleContent`() {
        val component = utils.buildBrowseTabGrid(
            tiles = listOf(),
            loggingData = loggingData,
            ctaLink = "/category/all",
        )

        assertThat(component.gridComponent!!.gridCtaButton).isNull()
    }

    @Test
    fun `buildBrowseTabGrid renders CTA when titleContent is provided alongside ctaLink`() {
        val component = utils.buildBrowseTabGrid(
            tiles = listOf(),
            loggingData = loggingData,
            titleContent = "Featured",
            ctaLink = "/category/all",
        )

        assertThat(component.gridComponent!!.gridCtaButton!!.button!!.contentDescription).isEqualTo("Featured")
    }
}
