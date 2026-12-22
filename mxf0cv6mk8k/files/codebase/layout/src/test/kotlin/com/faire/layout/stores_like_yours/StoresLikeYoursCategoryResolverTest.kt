package com.faire.layout.stores_like_yours

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.layout_compiler.layout_enrichment.VisualNavTileImages
import com.faire.proto.data.Category
import com.faire.proto.data.Image
import com.faire.retailers.nux.NuxTopStockedCategory
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PATH_IDENTIFIER = "home|home_decor"

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class StoresLikeYoursCategoryResolverTest {
    private val navigationTree = mockk<CategoryTree>()
    private val category = Category(pathIdentifier = PATH_IDENTIFIER, name = "Home Decor")
    private val pathCategories = listOf(Category(urlId = "Home"), Category(urlId = "Home Decor"))
    private val visualNavCategoryTileResolver = mockk<VisualNavCategoryTileResolver> {
        every { getName(category, null, navigationTree) } returns "Home Decor"
        every {
            getFrontAndBackImagesForCategory(
                navigateToCategory = category,
                navigateFromCategory = null,
                navigationTree = navigationTree,
                frontTag = SQUARE_CATEGORY_IMAGE_TAG,
                backTag = CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG,
            )
        } returns VisualNavTileImages(front = Image(url = "https://cdn.faire.com/front.png"), back = Image(url = "https://cdn.faire.com/back.png"))
    }
    private val categoryCtaLinkUtil = mockk<CategoryCtaLinkUtil> {
        every { getCtaLink(pathCategories, null) } returns "/category/Home/subcategory/Home%20Decor"
    }
    private val resolver = StoresLikeYoursCategoryResolver(visualNavCategoryTileResolver, categoryCtaLinkUtil)

    init {
        every { navigationTree.findCategoryByPathIdentifier(PATH_IDENTIFIER) } returns category
        every { navigationTree.findPathCategoriesByPathIdentifier(PATH_IDENTIFIER) } returns pathCategories
    }

    @Test
    fun `resolves the name, images, link and percent of a category`() {
        assertThat(resolver.resolve(navigationTree, NuxTopStockedCategory(PATH_IDENTIFIER, share = 0.37))).isEqualTo(
            StoresLikeYoursCategory(
                pathIdentifier = PATH_IDENTIFIER,
                name = "Home Decor",
                shareOfSpendPercent = 37,
                firstImageUrl = "https://cdn.faire.com/front.png",
                secondImageUrl = "https://cdn.faire.com/back.png",
                ctaLink = "/category/Home/subcategory/Home%20Decor",
            ),
        )
    }

    @Test
    fun `rounds the share to the nearest whole percent`() {
        assertThat(resolver.resolve(navigationTree, NuxTopStockedCategory(PATH_IDENTIFIER, share = 0.374))!!.shareOfSpendPercent)
            .isEqualTo(37)
        assertThat(resolver.resolve(navigationTree, NuxTopStockedCategory(PATH_IDENTIFIER, share = 0.376))!!.shareOfSpendPercent)
            .isEqualTo(38)
    }

    @Test
    fun `drops a category whose share is not a fraction`() {
        assertThat(resolver.resolve(navigationTree, NuxTopStockedCategory(PATH_IDENTIFIER, share = 37.0))).isNull()
        assertThat(resolver.resolve(navigationTree, NuxTopStockedCategory(PATH_IDENTIFIER, share = -0.1))).isNull()
    }

    @Test
    fun `drops a category the tree does not know`() {
        every { navigationTree.findCategoryByPathIdentifier("home|unknown") } returns null

        assertThat(resolver.resolve(navigationTree, NuxTopStockedCategory("home|unknown", share = 0.3))).isNull()
    }

    @Test
    fun `drops a category without a name`() {
        every { visualNavCategoryTileResolver.getName(category, null, navigationTree) } returns null

        assertThat(resolver.resolve(navigationTree, NuxTopStockedCategory(PATH_IDENTIFIER, share = 0.3))).isNull()
    }

    @Test
    fun `builds the link and identifier from the category's own path when it was found by another form`() {
        val otherForm = "Home|Home Decor"
        every { navigationTree.findCategoryByPathIdentifier(otherForm) } returns category

        val resolved = resolver.resolve(navigationTree, NuxTopStockedCategory(otherForm, share = 0.3))

        assertThat(resolved?.pathIdentifier).isEqualTo(PATH_IDENTIFIER)
        assertThat(resolved?.ctaLink).isEqualTo("/category/Home/subcategory/Home%20Decor")
    }

    @Test
    fun `drops a category without a link`() {
        every { categoryCtaLinkUtil.getCtaLink(pathCategories, null) } returns ""

        assertThat(resolver.resolve(navigationTree, NuxTopStockedCategory(PATH_IDENTIFIER, share = 0.3))).isNull()
    }

    @Test
    fun `drops a category that is missing an image`() {
        every {
            visualNavCategoryTileResolver.getFrontAndBackImagesForCategory(any(), any(), any(), any(), any())
        } returns VisualNavTileImages(front = Image(url = "https://cdn.faire.com/front.png"), back = null)

        assertThat(resolver.resolve(navigationTree, NuxTopStockedCategory(PATH_IDENTIFIER, share = 0.3))).isNull()
    }
}
