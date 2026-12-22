@file:TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)

package com.faire.layout.stores_like_yours

import com.faire.category.CategoryTree
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.ImageTags.CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.retailers.nux.NuxTopStockedCategory
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.math.roundToInt

private const val PERCENT = 100

/**
 * Turns a row of the top-stocked categories table into a grid category: its display name, front and back images and
 * link come from the category tree, and its share, stored as a fraction, becomes a whole-number percent. Returns null
 * for a category the tree does not know, one without a name, both images or a link, or a share outside 0 to 1, so
 * that bad data hides the tile instead of showing a wrong percent or a tile that goes nowhere.
 */
@Singleton
internal class StoresLikeYoursCategoryResolver @Inject constructor(
    private val visualNavCategoryTileResolver: VisualNavCategoryTileResolver,
    private val categoryCtaLinkUtil: CategoryCtaLinkUtil,
) {
    fun resolve(navigationTree: CategoryTree, topStockedCategory: NuxTopStockedCategory): StoresLikeYoursCategory? {
        if (topStockedCategory.share !in 0.0..1.0) return null

        val category = navigationTree.findCategoryByPathIdentifier(topStockedCategory.c2CategoryPath) ?: return null
        val pathIdentifier = category.pathIdentifier ?: return null
        val ctaLink = categoryCtaLinkUtil.getCtaLink(navigationTree.findPathCategoriesByPathIdentifier(pathIdentifier))
            .takeIf { it.isNotBlank() }
            ?: return null
        val name = visualNavCategoryTileResolver.getName(
            navigateToCategory = category,
            navigateFromCategory = null,
            navigationTree = navigationTree,
        ) ?: return null
        val images = visualNavCategoryTileResolver.getFrontAndBackImagesForCategory(
            navigateToCategory = category,
            navigateFromCategory = null,
            navigationTree = navigationTree,
            frontTag = SQUARE_CATEGORY_IMAGE_TAG,
            backTag = CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG,
        )
        return StoresLikeYoursCategory(
            pathIdentifier = pathIdentifier,
            name = name,
            shareOfSpendPercent = (topStockedCategory.share * PERCENT).roundToInt(),
            firstImageUrl = images.front?.url ?: return null,
            secondImageUrl = images.back?.url ?: return null,
            ctaLink = ctaLink,
        )
    }
}
