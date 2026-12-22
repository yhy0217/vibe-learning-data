package com.faire.layout

import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryTree
import com.faire.category.SubcategoryProductImageCache
import com.faire.category.navigation.CategoryDeepLinkPathBuilder
import com.faire.category.navigation.NavigationTreeMigrationUtils
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getFirstImageByTags
import com.faire.images.ImageTags.LOGGED_OUT_PORTRAIT_CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.PORTRAIT_CATEGORY_IMAGE_TAG
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.seo.TopCategoriesService
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SEO)
private const val BRAND_VALUE_PATH = "/brand-value/"

@Singleton
@TagProductArea(ProductArea.SEO)
class LoggedOutCategoryPillsUtils @Inject internal constructor(
    private val subcategoryProductImageCache: SubcategoryProductImageCache,
    private val navigationTreeMigrationUtils: NavigationTreeMigrationUtils,
    private val stringTranslator: StringTranslator,
    private val topCategoriesService: TopCategoriesService,
) {
    fun buildTopCarousel(
        pathIdentifier: String,
        layoutElementData: List<LayoutElementData>,
        mainText: String? = null,
        descriptionText: String? = null,
    ): LayoutElement? {
        if (layoutElementData.isEmpty()) return null
        return LayoutElement(
            onClickEventName = LayoutElement.Type.AVATAR_CAROUSEL_WITH_GRID.name.lowercase(),
            type = LayoutElement.Type.AVATAR_CAROUSEL_WITH_GRID,
            layoutElementData = layoutElementData,
            placement = LayoutElement.Placement.BELOW_BREADCRUMB,
            categoryPathIdentifier = pathIdentifier,
            mainText = mainText,
            descriptionText = descriptionText,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = null, // Doesn't contain product or brand tiles
            ),
        )
    }

    fun buildCarouselData(
        categories: List<Category>,
        pathIdentifierToAncestors: Map<String, List<Category>>,
        isSuppliersPage: Boolean = false,
        brandValueName: String? = null,
    ): List<LayoutElementData> {
        val pathIdsWithNoImage = mutableListOf<String>()

        val eligibleCategories = categories
            .sortedByDescending { it.type == Category.Type.PRODUCT }
            .filterNot { brandValueName != null && it.pathIdentifier!!.contains("new") }

        val resolvedImagesByPathId = subcategoryProductImageCache.getImagesByPathIdentifier(
            eligibleCategories.filter { it.taggedCategoryImage() == null },
        )

        val layoutElementData = eligibleCategories.map { category ->
            val image = category.taggedCategoryImage()
                ?: resolvedImagesByPathId[category.pathIdentifier!!]

            if (image == null) {
                pathIdsWithNoImage.add(category.pathIdentifier!!)
            }

            val ctaLink = CategoryDeepLinkPathBuilder.buildCategoryDeepLinkPath(
                categoryUrlId = category.urlId!!,
                ancestors = pathIdentifierToAncestors[category.pathIdentifier!!] ?: listOf(),
                isSuppliersPage = isSuppliersPage
                    && !category.pathIdentifier!!.contains(CategoryPathIdentifiers.NEW_ARRIVALS),
            )

            LayoutElementData(
                categoryTile = CategoryTile(
                    name = category.name,
                    image = image,
                    ctaLink = if (brandValueName == null) {
                        ctaLink
                    } else {
                        "$ctaLink$BRAND_VALUE_PATH${brandValueToURLPath(brandValueName)}"
                    },
                    categoryPathIdentifier = category.pathIdentifier,
                ),
            )
        }

        maybeLogNoImagesFound(pathIdsWithNoImage)

        return layoutElementData
    }

    fun buildBottomCarousel(
        pathIdentifier: String,
        layoutElementData: List<LayoutElementData>,
        mainText: String? = null,
    ): LayoutElement? {
        if (layoutElementData.isEmpty()) return null

        return LayoutElement(
            onClickEventName = LayoutElement.Type.AVATAR_CAROUSEL.name.lowercase(),
            type = LayoutElement.Type.AVATAR_CAROUSEL,
            layoutElementData = layoutElementData,
            placement = LayoutElement.Placement.BOTTOM,
            categoryPathIdentifier = pathIdentifier,
            mainText = mainText,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = null, // Doesn't contain product or brand tiles
            ),
        )
    }

    // All brands suppliers page. This is a special case where we show the top level categories in a carousel.
    fun getTopCarouselsForAllProducts(
        navigationTree: CategoryTree,
        mainText: String? = null,
        descriptionText: String? = null,
    ): LayoutElement? {
        val topLevelCategories = navigationTree.productBasedCategories
        val pathIdentifier = navigationTreeMigrationUtils.getAllBrandsCategoryPathIdentifier()

        return buildTopCarousel(
            pathIdentifier = pathIdentifier,
            layoutElementData = buildCarouselData(
                categories = topLevelCategories,
                pathIdentifierToAncestors = mapOf(),
                isSuppliersPage = true,
            ),
            mainText = mainText,
            descriptionText = descriptionText,
        )
    }

    // All brands suppliers page. This is a special case where we show the top level categories in a carousel.
    fun getBottomCarouselForAllProducts(
        layoutCompilerContext: LayoutCompilerContext,
    ): LayoutElement? {
        val topCategoryTiles = topCategoriesService.getTopC3Categories(layoutCompilerContext.categoryTree)

        if (topCategoryTiles.isEmpty()) return null

        val pathIdentifier = navigationTreeMigrationUtils.getAllBrandsCategoryPathIdentifier()

        return buildBottomCarousel(
            pathIdentifier = pathIdentifier,
            layoutElementData = topCategoryTiles.map { LayoutElementData(categoryTile = it) },
            mainText = stringTranslator.get("layout.suppliers_page_trending_categories.title"),
        )
    }

    private fun maybeLogNoImagesFound(pathIdsWithNoImage: List<String>) {
        if (pathIdsWithNoImage.isNotEmpty()) {
            logger.warn("No image found for categories: $pathIdsWithNoImage")
        }
    }

    private fun brandValueToURLPath(brandValueString: String): String {
        return brandValueString.lowercase().replace("_", "-")
    }

    private fun Category.taggedCategoryImage(): Image? {
        return getFirstImageByTags(listOf(LOGGED_OUT_PORTRAIT_CATEGORY_IMAGE_TAG))
            ?: getFirstImageByTags(listOf(PORTRAIT_CATEGORY_IMAGE_TAG))
    }
}
