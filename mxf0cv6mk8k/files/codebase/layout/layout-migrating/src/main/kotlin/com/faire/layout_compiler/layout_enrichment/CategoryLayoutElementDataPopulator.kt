package com.faire.layout_compiler.layout_enrichment

import com.faire.browse.util.BrowseCategoryUtil
import com.faire.category.CategoryPathIdentifiers.ALL_BRANDS
import com.faire.category.CategoryPathIdentifiers.BRAND_INSIGHTS_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.FLASH_DEALS
import com.faire.category.CategoryPathIdentifiers.INSIDER_EARLY_ACCESS
import com.faire.category.CategoryPathIdentifiers.NEW_BRANDS
import com.faire.category.CategoryPathIdentifiers.NEW_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryTileImages
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.category.ShowroomCategoriesProvider
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.common.associateWithNotNullValues
import com.faire.common.getRelative
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getAllImages
import com.faire.core.protos.getFirstImageByTags
import com.faire.core.protos.getUniqueDisplayName
import com.faire.core.session.RequestInformation
import com.faire.images.ImageTags.CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.images.ImageTags.LOGGED_OUT_PORTRAIT_CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.PORTRAIT_CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.SMALL_CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.SQUARE_CATEGORY_IMAGE_TAG
import com.faire.images.ImageTags.TALL_CATEGORY_IMAGE_TAG
import com.faire.images.ProductImageViews
import com.faire.images.productImageCandidatesWithOptionFallback
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420
import com.faire.layout.MarketSpecialsRecommenderHelper
import com.faire.layout.OnClickEventNames
import com.faire.layout.ShowroomLayoutCompilerConstants.SHOWROOM_ENTRY_POINT_IMAGES
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithCategoryTiles
import com.faire.layout_compiler.toLayoutElementRecommenderData
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.DisplayPage.DISCOVER_PAGE
import com.faire.proto.data.LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2
import com.faire.proto.data.LayoutElement.DisplayPage.HOMEPAGE
import com.faire.proto.data.LayoutElement.DisplayPage.LOGGED_OUT_CATEGORY_PAGE
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType.HOMEPAGE_CATEGORIES_FOR_YOU
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.images.ProductImageOrderingAndSelection as ProductImages

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

@Singleton
class CategoryLayoutElementDataPopulator @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val categoryTreeService: CategoryTreeService,
    private val navigationTreeService: NavigationTreeService,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val showroomCategoriesProvider: ShowroomCategoriesProvider,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
    private val browseCategoryUtil: BrowseCategoryUtil,
    private val categoryCtaLinkUtil: CategoryCtaLinkUtil,
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val visualNavCategoryTileResolver: VisualNavCategoryTileResolver,
) : LayoutElementDataPopulator {
    override fun populate(
        element: LayoutElement,
        retailerToken: Token<RETAILER>?,
        renderingConfig: LegacyRenderingConfig,
        requestId: String,
        context: LayoutCompilerContext,
    ): List<LayoutElementData> {
        val recommenderData = element.toLayoutElementRecommenderData()

        return populate(
            recommenderData = recommenderData,
            retailerToken = retailerToken,
            requestId = requestId,
            context = context,
        ).map { LayoutElementData(categoryTile = it) }
    }

    fun populate(
        recommenderData: RecommenderData,
        retailerToken: Token<RETAILER>?,
        requestId: String,
        context: LayoutCompilerContext,
    ): List<CategoryTile> {
        if (recommenderData !is RecommenderDataWithCategoryTiles) {
            return listOf()
        }

        val categoryTilesMap = toCategoryTilesMap(
            retailerToken = retailerToken,
            recommenderData = recommenderData,
            navigationTree = context.navigationTree,
            refRequestId = requestId,
            context = context,
        )
        return context.getEffectiveRecoveryKeys(recommenderData)
            .mapNotNull { categoryTilesMap[it] }
    }

    fun toCategoryTilesMap(
        retailerToken: Token<RETAILER>?,
        recommenderData: RecommenderDataWithCategoryTiles,
        navigationTree: CategoryTree,
        customizedImageTags: List<String>? = null,
        refRequestId: String,
        context: LayoutCompilerContext,
    ): Map<String, CategoryTile> {
        return if (context.displayPage in setOf(LOGGED_OUT_CATEGORY_PAGE, CATEGORY_PAGE, DISCOVER_PAGE)) {
            context.getEffectiveRecoveryKeys(recommenderData).associateWith { token ->
                toCategoryPageCategoryTile(
                    navigationTree = navigationTree,
                    pathIdentifier = token,
                    recommenderData = recommenderData,
                    context = context,
                    customizedImageTags = customizedImageTags,
                )
            }
        } else if (context.displayPage in setOf(HOMEPAGE, FAIRE_MARKET_HOMEPAGE_V2)) {
            toHomepageCategoryTiles(
                retailerToken = retailerToken,
                recommenderData = recommenderData,
                navigationTree = navigationTree,
                refRequestId = refRequestId,
                context = context,
            )
        } else {
            logger.error("Unsupported display page for category tiles: ${context.displayPage}")
            mapOf()
        }
    }

    fun toCategoryPageCategoryTile(
        navigationTree: CategoryTree,
        pathIdentifier: String,
        recommenderData: RecommenderDataWithCategoryTiles,
        context: LayoutCompilerContext,
        customizedImageTags: List<String>? = null,
    ): CategoryTile {
        // Todo(mfsybers): fix getMostSimilarCategoryInCategoryTree to not resolve pathIds that should be unavailable
        val category = navigationTree.findCategoryByPathIdentifier(pathIdentifier)
            ?: categoryTreeService.getMostSimilarCategoryInCategoryTree(pathIdentifier, navigationTree, sameLevel = true)!!
        val categories = navigationTree.findPathCategoriesByPathIdentifier(category.pathIdentifier!!)
        val ctaLink = if (category.pathIdentifier!!.endsWith(FLASH_DEALS)) {
            categoryCtaLinkUtil.getFlashDealCtaLinkUrl()?.getRelative() ?: ""
        } else {
            categoryCtaLinkUtil.getCtaLink(categories)
        }

        val isApp = context.platform == LayoutElement.Platform.APP
        val onClickEventName = recommenderData.onClickEventName
        val isMobileVisualNav = onClickEventName == OnClickEventNames.CATEGORY_PAGE_VISUAL_NAVIGATION
        val isSpecialPath = category.pathIdentifier?.startsWith(NEW_PRODUCTS) == true
            || category.pathIdentifier?.startsWith(NEW_BRANDS) == true
            || category.pathIdentifier?.startsWith(ALL_BRANDS) == true
            || category.pathIdentifier == INSIDER_EARLY_ACCESS

        val variant = when {
            !isApp -> null
            isMobileVisualNav || isSpecialPath -> CategoryTile.CategoryTileVariant.SQUARE
            else -> null
        }

        val navigateFromCategory = (recommenderData as? LayoutElementRecommenderDataInterface)
            ?.secondaryIdentifier
            ?.let { navigationTree.findCategoryByPathIdentifier(it) }

        val name = when {
            context.displayPage != CATEGORY_PAGE -> category.name
            category.pathIdentifier == "kids_baby|kids|footwear" -> stringTranslator.get("layout.category-page-fake-c2.kids")
            category.pathIdentifier == "kids_baby|infant_baby|footwear" -> {
                stringTranslator.get("layout.category-page-fake-c2.baby")
            }
            variant == CategoryTile.CategoryTileVariant.SQUARE -> {
                visualNavCategoryTileResolver.getName(category, navigateFromCategory, navigationTree) ?: category.name
            }
            else -> category.name
        }

        val image = if (variant == CategoryTile.CategoryTileVariant.SQUARE) {
            visualNavCategoryTileResolver.getImageWithTagForCategory(
                navigateToCategory = category,
                navigateFromCategory = navigateFromCategory,
                navigationTree = navigationTree,
                tag = SQUARE_CATEGORY_IMAGE_TAG,
            )
                ?: getCuratedCategoryLayoutElementDataImage(
                    recommenderData = recommenderData,
                    category = category,
                    customizedImageTags = customizedImageTags,
                )
                ?: visualNavCategoryTileResolver.getFallbackProductImageForCategory(
                    navigateToCategory = category,
                    navigateFromCategory = navigateFromCategory,
                    navigationTree = navigationTree,
                )
                ?: CategoryTileImages.DEFAULT_IMAGE
        } else {
            getCategoryLayoutElementDataImage(
                recommenderData = recommenderData,
                category = category,
                customizedImageTags = customizedImageTags,
            )
        }

        return CategoryTile(
            name = name,
            englishName = category.urlId,
            urlId = category.urlId,
            image = image,
            categoryPathIdentifier = category.pathIdentifier,
            ctaLink = ctaLink,
            eventTrackingToken = category.pathIdentifier,
            variant = variant,
        )
    }

    private fun getCategoryLayoutElementDataImage(
        recommenderData: RecommenderDataWithCategoryTiles,
        category: Category,
        customizedImageTags: List<String>?,
    ): Image {
        return getCuratedCategoryLayoutElementDataImage(recommenderData, category, customizedImageTags)
            ?: CategoryTileImages.DEFAULT_IMAGE
    }

    private fun getCuratedCategoryLayoutElementDataImage(
        recommenderData: RecommenderDataWithCategoryTiles,
        category: Category,
        customizedImageTags: List<String>?,
    ): Image? {
        val requestInformation = actionScopedRequestInformation.getOrThrow()
        val isMobileApp = requestInformation.isMobileApp
        val tagToCategoryImg = mutableMapOf<String, Image>()
        category.getAllImages().forEach { image -> image.tags.forEach { tag -> tagToCategoryImg[tag] = image } }
        // TODO(kent): Need a better way to work between the 3 category image tiles re:C3CategoryTilesLayoutCompiler
        val prioritizedImageTags = when {
            !customizedImageTags.isNullOrEmpty() -> customizedImageTags
            // TODO(philipbao FD-72513): Mobile will only show circle tile for now, will refactor this to make
            //  `LayoutElement.Type` matching the actually display
            isMobileApp -> listOf(
                SQUARE_CATEGORY_IMAGE_TAG,
                TALL_CATEGORY_IMAGE_TAG,
                PORTRAIT_CATEGORY_IMAGE_TAG,
                recommenderData.type,
            )

            recommenderData.type == ComponentType.SMALL_CATEGORY_TILE -> listOf(SMALL_CATEGORY_IMAGE_TAG)
            recommenderData.type == ComponentType.CATEGORY_NAV_TILE_CAROUSEL -> listOf(
                CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG,
                LOGGED_OUT_PORTRAIT_CATEGORY_IMAGE_TAG,
                PORTRAIT_CATEGORY_IMAGE_TAG,
            )

            else -> listOf(CATEGORY_IMAGE_TAG)
        }
        for (imageTag in prioritizedImageTags) {
            return tagToCategoryImg[imageTag] ?: continue
        }
        return null
    }

    private fun toHomepageCategoryTiles(
        retailerToken: Token<RETAILER>?,
        recommenderData: RecommenderDataWithCategoryTiles,
        navigationTree: CategoryTree,
        refRequestId: String,
        context: LayoutCompilerContext,
    ): Map<String, CategoryTile> {
        val elementSizeLimit = context.defaultContainerTileLimit ?: settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420)
        val showroomC1Category = showroomCategoriesProvider.getShowroomC1Category(retailerToken, navigationTree)
        val showroomC1PathIdentifier = showroomC1Category?.pathIdentifier

        return context.getEffectiveRecoveryKeys(recommenderData)
            .take(elementSizeLimit)
            .associateWithNotNullValues { pathIdentifier ->
                if (showroomC1PathIdentifier == null && pathIdentifier == SHOWROOM) {
                    return@associateWithNotNullValues null
                }

                val isShowroom = pathIdentifier == showroomC1PathIdentifier
                val isBrandInsights = pathIdentifier.startsWith(BRAND_INSIGHTS_PATH_IDENTIFIER)

                if (isBrandInsights) {
                    return@associateWithNotNullValues createBrandInsightsCategoryTile(
                        pathIdentifier,
                        recommenderData.textColor,
                    )
                }

                val category = navigationTree.findCategoryByPathIdentifier(pathIdentifier, logFailures = false)
                    ?: categoryTreeService.getMostSimilarCategoryInCategoryTree(
                        categoryPathIdentifier = pathIdentifier,
                        categoryTree = navigationTree,
                        sameLevel = true,
                    )!!

                // During markets, all cta links will have the extra market filters
                val filterKeys = if (context.displayPage == FAIRE_MARKET_HOMEPAGE_V2) {
                    MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS
                } else {
                    null
                }

                val browsePathIdentifiers = browseCategoryUtil.getBrowsePathIdentifiers()
                val ctaLinkUrl = when {
                    browsePathIdentifiers.contains(pathIdentifier) ->
                        categoryCtaLinkUtil.getCtaLinkUrl(
                            categories = navigationTree.findPathCategoriesByPathIdentifier(pathIdentifier),
                            filterKeys = filterKeys,
                        )?.newBuilder()
                            ?.addQueryParameter("refReqId", refRequestId)
                            ?.addQueryParameter("refType", HOMEPAGE_CATEGORIES_FOR_YOU.name)
                            ?.build()

                    else -> categoryCtaLinkUtil.getCtaLinkUrl(
                        categories = navigationTree.findPathCategoriesByPathIdentifier(pathIdentifier),
                        filterKeys = filterKeys,
                    )
                }!!

                val ctaLink = retailerToken?.let { ctaLinkUrl.getRelative() } ?: ctaLinkUrl.toString()
                CategoryTile(
                    name = category.getUniqueDisplayName(),
                    englishName = category.urlId,
                    urlId = category.urlId,
                    image = if (isShowroom) {
                        SHOWROOM_ENTRY_POINT_IMAGES.first()
                    } else {
                        // TODO(Austin.wu): confirm with mobile team if we want to use tall or square image here.
                        category.getFirstImageByTags(listOf(PORTRAIT_CATEGORY_IMAGE_TAG))
                            ?: category.getFirstImageByTags(listOf(TALL_CATEGORY_IMAGE_TAG))
                            ?: CategoryTileImages.DEFAULT_IMAGE
                    },
                    images = if (isShowroom) SHOWROOM_ENTRY_POINT_IMAGES else listOf(),
                    categoryPathIdentifier = category.pathIdentifier,
                    ctaLink = ctaLink,
                    eventTrackingToken = category.pathIdentifier,
                    variant = if (context.requestInformation.isMobileApp == true) {
                        CategoryTile.CategoryTileVariant.SMALL_CIRCLE
                    } else {
                        CategoryTile.CategoryTileVariant.RECTANGLE
                    },
                    textColor = recommenderData.textColor,
                )
            }
    }

    private fun createBrandInsightsCategoryTile(
        pathIdentifier: String,
        mainTextColor: String?,
    ): CategoryTile? {
        // Parse product token from pathIdentifier format: "brand_insights|{productToken}"
        val productTokenId = pathIdentifier.substringAfter("|", "")
        if (productTokenId.isEmpty()) {
            logger.warn("Brand insights path identifier missing product token: $pathIdentifier")
            return null
        }

        val layoutProduct = layoutEntitiesProvider.getLayoutProducts(listOf(productTokenId.toToken())).first()
        val productBestImage = selectProductPrimaryImage(layoutProduct)

        // Create a simple category page link for brand insights
        val ctaLink = urlFactoryBuilderProvider.get()
            .build(viewOnTheWeb = true)
            .myBrandsUpdates()
            .getRelative()

        return CategoryTile(
            name = stringTranslator.get("categories.my_brands"),
            englishName = "Brand Updates",
            urlId = "brand-insights",
            image = productBestImage,
            categoryPathIdentifier = pathIdentifier,
            ctaLink = ctaLink,
            eventTrackingToken = BRAND_INSIGHTS_PATH_IDENTIFIER,
            variant = CategoryTile.CategoryTileVariant.SMALL_CIRCLE,
            textColor = mainTextColor,
        )
    }

    private fun selectProductPrimaryImage(layoutProduct: LayoutProduct): Image? {
        return ProductImages.selectImage(
            candidates = productImageCandidatesWithOptionFallback(
                directProductImages = layoutProduct.images,
                optionImages = layoutProduct.options.flatMap { it.images },
            ),
            selection = ProductImages.Selection.PRODUCT_PRIMARY,
            imageView = ProductImageViews.protoImage,
        )
    }
}
