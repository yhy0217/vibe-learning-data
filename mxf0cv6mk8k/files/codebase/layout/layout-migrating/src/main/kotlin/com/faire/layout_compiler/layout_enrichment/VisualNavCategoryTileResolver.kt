package com.faire.layout_compiler.layout_enrichment

import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.category.CategoryPathIdentifiers.APPAREL_PREORDER
import com.faire.category.CategoryPathIdentifiers.BESTSELLERS
import com.faire.category.CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.EVERGREEN_GIFT
import com.faire.category.CategoryPathIdentifiers.FLASH_DEALS
import com.faire.category.CategoryPathIdentifiers.NEW_ARRIVALS
import com.faire.category.CategoryPathIdentifiers.NEW_BRANDS
import com.faire.category.CategoryPathIdentifiers.NEW_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.SALE
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationTreeService
import com.faire.core.protos.getFirstImageByTags
import com.faire.core.protos.getUniqueDisplayName
import com.faire.proto.data.Category
import com.faire.proto.data.Category.Type.PRODUCT
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class VisualNavCategoryTileResolver @Inject internal constructor(
    private val navigationTreeService: NavigationTreeService,
    private val productImageFallbackFetcher: VisualNavCategoryTileProductImageFallbackFetcher,
) {
    fun getName(
        navigateToCategory: Category,
        navigateFromCategory: Category?,
        navigationTree: CategoryTree,
    ): String? {
        if (!shouldUseBackingCategoryName(navigateToCategory, navigateFromCategory)) {
            return navigateToCategory.getUniqueDisplayName()
        }

        val navigateToCategoryBackingCategory = navigationTreeService.getBackingCategoriesForNavigationNodePathId(
            pathIdentifier = navigateToCategory.pathIdentifier!!,
            navigationTree = navigationTree,
        ).firstOrNull()

        return navigateToCategoryBackingCategory?.getUniqueDisplayName()
    }

    fun getImageWithTagForCategory(
        navigateToCategory: Category,
        navigateFromCategory: Category?,
        navigationTree: CategoryTree,
        tag: String,
    ): Image? {
        val pathIdentifier = navigateToCategory.pathIdentifier ?: return null

        return when {
            shouldUseImageOfCategory(navigateToCategory, navigateFromCategory) ->
                navigateToCategory.getFirstImageByTags(listOf(tag))
            pathIdentifier.startsWith(SHOWROOM) -> navigateToCategory.getFirstImageByTags(listOf(tag))
                ?: getBackingCategoryImageWithTag(pathIdentifier, navigationTree, tag)
            shouldUseImageOfBackingCategory(navigateToCategory, navigateFromCategory) ->
                getBackingCategoryImageWithTag(pathIdentifier, navigationTree, tag)
            else -> navigateToCategory.getFirstImageByTags(listOf(tag))
        }
    }

    private fun getBackingCategoryImageWithTag(
        pathIdentifier: String,
        navigationTree: CategoryTree,
        tag: String,
    ): Image? = navigationTreeService.getBackingCategoriesForNavigationNodePathId(
        pathIdentifier = pathIdentifier,
        navigationTree = navigationTree,
    ).firstOrNull()?.getFirstImageByTags(listOf(tag))

    fun getFallbackProductImageForCategory(
        navigateToCategory: Category,
        navigateFromCategory: Category?,
        navigationTree: CategoryTree,
    ): Image? {
        val fallbackPathIdentifier = resolveImageSourceCategory(navigateToCategory, navigateFromCategory, navigationTree)
            .pathIdentifier
            ?: return null
        return productImageFallbackFetcher.getFallbackFrontImage(fallbackPathIdentifier, navigationTree)
    }

    /**
     * Resolves a visual nav tile's front and back images, falling back to real product images (deduped so
     * front and back never show the same product) when either tag has no curated image. The fallback
     * searches within the same category the curated image would have come from (the backing category for
     * backing-image transitions, otherwise the node itself).
     */
    fun getFrontAndBackImagesForCategory(
        navigateToCategory: Category,
        navigateFromCategory: Category?,
        navigationTree: CategoryTree,
        frontTag: String,
        backTag: String,
    ): VisualNavTileImages {
        val curatedFrontImage = getImageWithTagForCategory(navigateToCategory, navigateFromCategory, navigationTree, frontTag)
        val curatedBackImage = getImageWithTagForCategory(navigateToCategory, navigateFromCategory, navigationTree, backTag)
        if (curatedFrontImage != null && curatedBackImage != null) {
            return VisualNavTileImages(front = curatedFrontImage, back = curatedBackImage)
        }

        // No category to search within, so return whatever curated images we already have.
        val fallbackPathIdentifier = resolveImageSourceCategory(navigateToCategory, navigateFromCategory, navigationTree)
            .pathIdentifier
            ?: return VisualNavTileImages(front = curatedFrontImage, back = curatedBackImage)

        val frontImage = curatedFrontImage ?: productImageFallbackFetcher.getFallbackFrontImage(fallbackPathIdentifier, navigationTree)
        // If the front tile needed a fallback image, it consumed the first candidate, so the back tile
        // needs the second one; otherwise the back tile is free to use the first.
        val backImage = curatedBackImage ?: if (curatedFrontImage == null) {
            productImageFallbackFetcher.getFallbackBackImage(fallbackPathIdentifier, navigationTree)
        } else {
            productImageFallbackFetcher.getFallbackFrontImage(fallbackPathIdentifier, navigationTree)
        }

        return VisualNavTileImages(front = frontImage, back = backImage)
    }

    /**
     * The category whose image actually represents this tile: the backing category for backing-image
     * transitions, otherwise the node being navigated to. Mirrors the same priority [getImageWithTagForCategory]
     * uses to pick a curated image, so the fallback search never targets a different category than the
     * curated image would have come from.
     */
    private fun resolveImageSourceCategory(
        navigateToCategory: Category,
        navigateFromCategory: Category?,
        navigationTree: CategoryTree,
    ): Category {
        if (shouldUseImageOfCategory(navigateToCategory, navigateFromCategory)) return navigateToCategory

        val pathIdentifier = navigateToCategory.pathIdentifier
        if (pathIdentifier != null && shouldUseImageOfBackingCategory(navigateToCategory, navigateFromCategory)) {
            val backingCategory = navigationTreeService.getBackingCategoriesForNavigationNodePathId(
                pathIdentifier = pathIdentifier,
                navigationTree = navigationTree,
            ).firstOrNull()
            if (backingCategory != null) return backingCategory
        }

        return navigateToCategory
    }

    private fun shouldUseBackingCategoryName(
        navigateToCategory: Category,
        navigateFromCategory: Category?,
    ): Boolean {
        // Navigations:
        // To C1|C2|eco-friendly
        // From C1|Bestsellers to C1|C2|Bestsellers
        // From C1|new products to C1|C2|new products
        // From all_brands to all_brands|C1 or all_brands|C1 to all_brands|C1|C2
        // To Preorder Apparel C3s (preorder_apparel|season|c1) and C4s (preorder_apparel|season|c1|c2)
        // display name C1|C2 or C1 (backing category)
        val navigateToCategoryPathIdentifier = navigateToCategory.pathIdentifier ?: return false
        val navigatesToEcofriendlyC3 = navigateToCategoryPathIdentifier.endsWith(ECO_FRIENDLY_PRODUCTS)
        // c1|bestsellers -> c1|c2|bestsellers
        val navigatesBetweenBestsellersSubnodes by lazy {
            navigateFromCategory?.pathIdentifier?.endsWith(BESTSELLERS) == true &&
                navigateToCategoryPathIdentifier.endsWith(BESTSELLERS)
        }
        val navigatesBetweenNewProductsSubnodes by lazy {
            navigateFromCategory?.pathIdentifier?.endsWith(NEW_PRODUCTS) == true &&
                navigateToCategoryPathIdentifier.endsWith(NEW_PRODUCTS)
        }
        val navigatesBetweenNewArrivalsSubnodes by lazy {
            navigateFromCategory?.pathIdentifier?.endsWith(NEW_ARRIVALS) == true &&
                navigateToCategoryPathIdentifier.endsWith(NEW_ARRIVALS)
        }

        val navigateBetweenAllBrandsSubnodes by lazy {
            navigateFromCategory?.pathIdentifier?.startsWith(ALL_BRANDS) == true &&
                navigateToCategoryPathIdentifier.startsWith("$ALL_BRANDS|")
        }
        val navigatesToPreorderApparelC3 by lazy {
            navigateToCategoryPathIdentifier.startsWith(APPAREL_PREORDER) &&
                navigateToCategoryPathIdentifier.count { it == '|' } >= 2
        }

        return navigatesToEcofriendlyC3 ||
            navigatesBetweenBestsellersSubnodes ||
            navigatesBetweenNewProductsSubnodes ||
            navigateBetweenAllBrandsSubnodes ||
            navigatesToPreorderApparelC3 ||
            navigatesBetweenNewArrivalsSubnodes
    }

    private fun shouldUseImageOfCategory(
        navigateToCategory: Category,
        navigateFromCategory: Category?,
    ): Boolean {
        // Navigations:
        // To taxonomy-based C2s, C3s
        // To Gift C2s
        // To Flash Deals C2 C3 under Sale Hub
        // From C1 to C1|Bestsellers, to C1|C2 to C1|C2|Bestsellers
        // From C1 to C1|New brands, to C1|C2 to C1|C2|New brands
        // use the image attached to these categories
        val navigateToCategoryPathIdentifier = navigateToCategory.pathIdentifier ?: return false
        val navigatesToTaxonomyBasedCategory = navigateToCategory.type == PRODUCT
        // gifts->gifts c2
        val navigatesToGiftC2 by lazy { navigateToCategoryPathIdentifier.startsWith(EVERGREEN_GIFT) }
        // sale->sale|flash_deals, sale|c1-> sale|c1|flash_deals
        val navigatesToFlashDeals by lazy { navigateToCategoryPathIdentifier.endsWith(FLASH_DEALS) }
        // e.g. c1->c1|bestsellers
        val navigatesFromTaxonomyCategoryToBestsellerNewBrandsSubnode by lazy {
            navigateFromCategory?.type == PRODUCT &&
                (
                    navigateToCategoryPathIdentifier.endsWith(BESTSELLERS) ||
                        navigateToCategoryPathIdentifier.endsWith(NEW_ARRIVALS) ||
                        navigateToCategoryPathIdentifier.endsWith(NEW_PRODUCTS)
                    )
        }

        return navigatesToTaxonomyBasedCategory || navigatesToGiftC2 || navigatesToFlashDeals ||
            navigatesFromTaxonomyCategoryToBestsellerNewBrandsSubnode
    }

    private fun shouldUseImageOfBackingCategory(
        navigateToCategory: Category,
        navigateFromCategory: Category?,
    ): Boolean {
        // Navigations:
        // To Bestsellers|C1, Bestsellers|C1|C2
        // To C1|C2|eco-friendly
        // From C1|Bestsellers to C1|C2|Bestsellers
        // To Sale Hub C2 C3 excluding Flash Deals
        // use image attached to C1|C2 or C1 (backing category)
        // From Showroom C2s to Showroom C3s
        // To New Products, New Brands, New Arrivals C2 C3 and subcategories
        // From all_brands to all_brands|C1 or all_brands|C1 to all_brands|C1|C2
        // To Preorder Apparel C3s (preorder_apparel|season|c1) and C4s (preorder_apparel|season|c1|c2)
        val navigateToCategoryPathIdentifier = navigateToCategory.pathIdentifier ?: return false

        val navigatesToSaleHubC2ExcludingFlashDeals = navigateToCategoryPathIdentifier.startsWith(SALE) &&
            !navigateToCategoryPathIdentifier.endsWith(FLASH_DEALS)
        val navigatesToEcofriendlyC3 by lazy { navigateToCategoryPathIdentifier.endsWith(ECO_FRIENDLY_PRODUCTS) }
        // e.g. c1|bestsellers -> c1|c2|bestsellers, bestsellers -> bestsellers|c1, bestsellers|c1 -> bestsellers|c1|c2
        val navigatesBetweenBestsellersNodes by lazy {
            navigateToCategoryPathIdentifier.startsWith(BESTSELLERS) ||
                (
                    navigateFromCategory?.pathIdentifier?.endsWith(BESTSELLERS) == true &&
                        navigateToCategoryPathIdentifier.endsWith(BESTSELLERS)
                    )
        }
        val navigatesBetweenShowroomC2andC3 by lazy { navigateToCategoryPathIdentifier.startsWith(SHOWROOM) }

        // e.g. new_products -> new_products|c1, new_products|c1 -> new_products|c1|c2, homepage -> c1|c2|new_products
        // applies equally to New Brands and New Arrivals nodes
        val navigatesToNewProductsBrandsOrArrivals = navigateToCategoryPathIdentifier.contains(NEW_PRODUCTS) ||
            navigateToCategoryPathIdentifier.contains(NEW_BRANDS) ||
            navigateToCategoryPathIdentifier.contains(NEW_ARRIVALS)

        val navigateBetweenAllBrandsSubnodes by lazy {
            navigateFromCategory?.pathIdentifier?.startsWith(ALL_BRANDS) == true &&
                navigateToCategoryPathIdentifier.startsWith("$ALL_BRANDS|")
        }
        // C3s (preorder | season | c1, 2+ pipes) and C4s (preorder | season | c1 | c2, 3+ pipes): use backing category
        val navigatesToPreorderApparelC3 by lazy {
            navigateToCategoryPathIdentifier.startsWith(APPAREL_PREORDER) &&
                navigateToCategoryPathIdentifier.count { it == '|' } >= 2
        }

        return navigatesToEcofriendlyC3 ||
            navigatesBetweenBestsellersNodes ||
            navigatesToSaleHubC2ExcludingFlashDeals ||
            navigatesBetweenShowroomC2andC3 ||
            navigatesToNewProductsBrandsOrArrivals ||
            navigateBetweenAllBrandsSubnodes ||
            navigatesToPreorderApparelC3
    }
}

data class VisualNavTileImages(val front: Image?, val back: Image?)
