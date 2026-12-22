package com.faire.layout_compiler.layout_enrichment

import com.faire.category.CategoryPathIdentifiers.FLASH_DEALS
import com.faire.category.CategoryPathIdentifiers.SALE
import com.faire.category.CategoryTree
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderDataWithImageFanTiles
import com.faire.localization.LocaleKey
import com.faire.proto.data.Category
import com.faire.proto.data.LayoutElement
import io.mockk.every
import io.mockk.mockk
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BACKING_CATEGORY = "apparel"
private const val FLASH_DEALS_CTA = "/flash-sale"
private const val ORDINARY_CTA = "/category/apparel"

@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class ImageFanTileLayoutElementDataPopulatorTest {
    private val categoryCtaLinkUtil = mockk<CategoryCtaLinkUtil>()
    private val visualNavCategoryTileResolver = mockk<VisualNavCategoryTileResolver> {
        every { getFrontAndBackImagesForCategory(any(), any(), any(), any(), any()) } returns
            VisualNavTileImages(front = null, back = null)
        every { getName(any(), any(), any()) } returns "Category"
    }
    private val requestInformation = mockk<RequestInformation> {
        every { isMobileApp } returns false
    }
    private val actionScopedRequestInformation = mockk<ActionScopedOptional<RequestInformation>> {
        every { getOrThrow() } returns requestInformation
    }
    private val populator = ImageFanTileLayoutElementDataPopulator(
        categoryCtaLinkUtil = categoryCtaLinkUtil,
        actionScopedRequestInformation = actionScopedRequestInformation,
        visualNavCategoryTileResolver = visualNavCategoryTileResolver,
    )

    @Test
    fun `Flash Deals from a Sale subcategory retains the category filter`() {
        val source = Category(pathIdentifier = "$SALE|$BACKING_CATEGORY")
        val target = Category(pathIdentifier = "$SALE|$FLASH_DEALS")
        val filteredCta = "$FLASH_DEALS_CTA?filters=category%3A$BACKING_CATEGORY"
        every { categoryCtaLinkUtil.getFlashDealCtaLinkUrl(BACKING_CATEGORY) } returns "https://www.faire.com$filteredCta".toHttpUrl()

        assertThat(populateCtaLink(source, target)).isEqualTo(filteredCta)
    }

    @Test
    fun `Flash Deals outside a Sale subcategory links to unfiltered deals`() {
        val source = Category(pathIdentifier = BACKING_CATEGORY)
        val target = Category(pathIdentifier = "$SALE|$FLASH_DEALS")
        every { categoryCtaLinkUtil.getFlashDealCtaLinkUrl() } returns "https://www.faire.com$FLASH_DEALS_CTA".toHttpUrl()

        assertThat(populateCtaLink(source, target)).isEqualTo(FLASH_DEALS_CTA)
    }

    @Test
    fun `ordinary categories retain the category page link`() {
        val target = Category(pathIdentifier = BACKING_CATEGORY)
        every { categoryCtaLinkUtil.getCtaLinkUrl(listOf(target)) } returns "https://www.faire.com$ORDINARY_CTA".toHttpUrl()

        assertThat(populateCtaLink(source = null, target = target)).isEqualTo(ORDINARY_CTA)
    }

    private fun populateCtaLink(source: Category?, target: Category): String? {
        val context = object : UnimplementedLayoutCompilerContext() {
            override val navigationTree = CategoryTree(
                localeKey = LocaleKey.ENGLISH,
                generalCategories = listOfNotNull(source, target),
                personalizedCategoriesProvider = { listOf() },
                name = "test",
            )
        }
        val token = "category:${target.pathIdentifier}"
        val data = LayoutElementRecommenderDataWithImageFanTiles(
            layoutElement = LayoutElement(tokens = listOf(token)),
            layoutElementIdentifier = null,
            layoutElementRecommenderClassName = null,
            categoryPageIdentifier = source?.pathIdentifier,
        )

        return populator.toLayoutElementImageFanTileMap(context, data).getValue(token).ctaLink
    }
}
