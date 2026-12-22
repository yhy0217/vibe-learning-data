package com.faire.layout_compiler.layout_enrichment

import com.faire.category.CategoryPathIdentifiers.FLASH_DEALS
import com.faire.category.CategoryPathIdentifiers.SALE
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.associateWithNotNullValues
import com.faire.common.getRelative
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.images.ImageTags.CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.layout.MarketSpecialsRecommenderHelper
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderDataWithImageFanTiles
import com.faire.layout_compiler.toLayoutElementRecommenderData
import com.faire.proto.data.Category
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LayoutElementImageFanTile
import com.faire.proto.data.VisualNavigationCategoryTile
import com.faire.scope.LegacyRenderingConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

private val logger = Logger.getLogger(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
private const val MAX_IMAGES_WEB = 2
private const val MAX_IMAGE_MOBILE = 1

@Singleton
class ImageFanTileLayoutElementDataPopulator @Inject internal constructor(
    private val categoryCtaLinkUtil: CategoryCtaLinkUtil,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val visualNavCategoryTileResolver: VisualNavCategoryTileResolver,
) : LayoutElementDataPopulator, ImageFanTilePopulator {
    override fun populate(
        element: LayoutElement,
        retailerToken: Token<RETAILER>?,
        renderingConfig: LegacyRenderingConfig,
        requestId: String,
        context: LayoutCompilerContext,
    ): List<LayoutElementData> {
        val recommenderData = element.toLayoutElementRecommenderData() as? RecommenderDataWithImageFanTiles ?: return listOf()

        val imageFanTileMap = toLayoutElementImageFanTileMap(context, recommenderData)
        return element.tokens
            .mapNotNull { imageFanTileMap[it] }
            .map { LayoutElementData(imageFanTile = it) }
    }

    override fun toLayoutElementImageFanTileMap(
        context: LayoutCompilerContext,
        recommenderData: RecommenderDataWithImageFanTiles,
    ): Map<String, LayoutElementImageFanTile> {
        val maxImages = getMaxImages()
        return context.getEffectiveRecoveryKeys(recommenderData).associateWithNotNullValues { token ->
            if (token.startsWith(CATEGORY_IMAGE_FAN_TOKEN_PREFIX)) {
                toCategoryLayoutElementImageFanTile(token, context, recommenderData, maxImages)
            } else {
                null
            }
        }
    }

    fun getMaxImages(): Int {
        return if (actionScopedRequestInformation.getOrThrow().isMobileApp) MAX_IMAGE_MOBILE else MAX_IMAGES_WEB
    }

    fun toCategoryLayoutElementImageFanTile(
        token: String,
        context: LayoutCompilerContext,
        recommenderData: RecommenderDataWithImageFanTiles,
        maxImages: Int,
    ): LayoutElementImageFanTile? {
        val navigateToCategory = context.navigationTree.findCategoryByPathIdentifier(
            pathIdentifier = token.split(CATEGORY_IMAGE_FAN_TOKEN_PREFIX).last(),
        ) ?: return null
        val navigateFromCategory = recommenderData.categoryPageIdentifier?.let {
            context.navigationTree.findCategoryByPathIdentifier(it)
        }
        val ctaLinkUrl = getCategoryCtaLink(navigateToCategory, navigateFromCategory, context) ?: return null

        val tileImages = visualNavCategoryTileResolver.getFrontAndBackImagesForCategory(
            navigateToCategory = navigateToCategory,
            navigateFromCategory = navigateFromCategory,
            navigationTree = context.navigationTree,
            frontTag = SQUARE_CATEGORY_IMAGE_TAG,
            backTag = CATEGORY_PAGE_VISUAL_NAV_BACK_IMAGE_TAG,
        )
        val images = listOfNotNull(tileImages.front, tileImages.back)
        if (images.size < maxImages) {
            // we would rather show the tile than hide because it doesn't have enough images.
            logger.info("${navigateToCategory.pathIdentifier} did not have enough images")
        }

        val name = visualNavCategoryTileResolver.getName(navigateToCategory, navigateFromCategory, context.navigationTree) ?: return null

        return LayoutElementImageFanTile(
            ctaLink = ctaLinkUrl.getRelative(),
            textColor = null,
            backgroundColor = null,
            images = images.take(maxImages),
            visualNavigationCategoryTile = VisualNavigationCategoryTile(
                name = name,
                categoryPathIdentifier = navigateToCategory.pathIdentifier,
                subtitle = null,
            ),
        )
    }

    private fun getCategoryCtaLink(
        navigateToCategory: Category,
        navigateFromCategory: Category?,
        context: LayoutCompilerContext,
    ): HttpUrl? {
        if (navigateToCategory.pathIdentifier?.endsWith(FLASH_DEALS) == true) {
            val backingCategory = navigateFromCategory?.pathIdentifier
                ?.substringAfter(delimiter = "$SALE|", missingDelimiterValue = "")
                ?.ifEmpty { null }
            return categoryCtaLinkUtil.getFlashDealCtaLinkUrl(backingCategory)
        }

        val filterKeys = if (context.displayPage == FAIRE_MARKET_HOMEPAGE_V2) {
            MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS
        } else {
            null
        }
        return categoryCtaLinkUtil.getCtaLinkUrl(
            categories = context.navigationTree.findPathCategoriesByPathIdentifier(navigateToCategory.pathIdentifier!!),
            filterKeys = filterKeys,
        )
    }

    companion object {
        const val CATEGORY_IMAGE_FAN_TOKEN_PREFIX = "category:"
    }
}
