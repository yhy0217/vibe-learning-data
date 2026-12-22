package com.faire.layout_compiler.layout_enrichment

import com.faire.brand.restrictions.BrandRestrictions
import com.faire.brand.restrictions.fromLayoutRetailer
import com.faire.category.CategoryPathIdentifiers.BRAND_INSIGHTS_PATH_IDENTIFIER
import com.faire.category.CategoryTree
import com.faire.category.CategoryTreeService
import com.faire.common.DateTimes
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FLASH_SALE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BRAND_INSIGHT
import com.faire.common.UrlFactory
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_LIMIT_220420
import com.faire.layout.LayoutSetting.LAYOUT_ELEMENT_DATA_MIN_LIMIT
import com.faire.layout.MarketSpecialsRecommenderHelper.MAKER_SPECIAL_FILTERS
import com.faire.layout.product_restrictions.removeRestrictedProducts
import com.faire.layout.product_restrictions.toRestrictedProductBrand
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.LayoutElementRecommenderDataInterface
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithBrandTiles
import com.faire.layout_compiler.RecommenderDataWithCategoryTiles
import com.faire.layout_compiler.RecommenderDataWithFlashSaleTiles
import com.faire.layout_compiler.RecommenderDataWithImageFanTiles
import com.faire.layout_compiler.RecommenderDataWithInsightTiles
import com.faire.layout_compiler.RecommenderDataWithProducts
import com.faire.layout_compiler.WithTileRecoveryKeys
import com.faire.layout_compiler.copy
import com.faire.layout_compiler.copyWithRecoveryKey
import com.faire.layout_compiler.getRecommenderByContext
import com.faire.layout_compiler.layout_enrichment.ImageFanTileLayoutElementDataPopulator.Companion.CATEGORY_IMAGE_FAN_TOKEN_PREFIX
import com.faire.layout_compiler.toComponentDisplayPage
import com.faire.proto.data.Category
import com.faire.proto.data.FlashSale
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.DisplayPage.DISCOVER_PAGE
import com.faire.proto.data.LayoutProduct
import com.faire.proto.layout.LayoutBrand
import com.faire.recommendations.RecommendableBrandsFilter
import com.faire.restricted_products.RestrictedProductRule
import com.faire.retailers.insights.RetailerBrandInsightsFetcher
import com.faire.search.brands.BrandExclusionRule
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

private val logger = Logger.getLogger(ProductArea.RETAILER_LAYOUT_ELEMENTS)

private const val DEFAULT_MIN_TILES_PER_SLIDE = 5
private const val UNKNOWN_ON_CLICK_EVENT_NAME = "unknown"

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
class RecommenderDataFilter @Inject internal constructor(
    private val pageLayoutBrandExclusionRulesHelperFactory: PageLayoutBrandExclusionRulesHelper.Factory,
    private val settings: Settings,
    private val categoryTreeService: CategoryTreeService,
    private val clock: Clock,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val recommendableBrandsFilter: RecommendableBrandsFilter,
    private val retailerBrandInsightsFetcher: RetailerBrandInsightsFetcher,
) {
    fun filterOrRemoveRecommenderData(
        recommenderData: RecommenderData,
        requestId: String? = null,
        retailerToken: Token<RETAILER>?,
        tokenIdsToBrands: Map<String, LayoutBrand>,
        tokenIdToProducts: Map<String, LayoutProduct>,
        tokenIdToFlashSales: Map<String, FlashSale>,
        restrictedProductRule: RestrictedProductRule,
        includeSalesPausedProducts: Boolean,
        categoryTree: CategoryTree? = null,
        navigationTree: CategoryTree? = null,
        zipCodeProtectedBrands: Set<Token<BRAND>>? = null,
        brandExclusionRules: Set<BrandExclusionRule>? = null,
        enableContentFiltering: Boolean = true,
        context: LayoutCompilerContext,
    ): RecommenderData? {
        // Filter elements
        val recommender = recommenderData.getRecommenderByContext(context)
        val filteredRecommenderData = if (enableContentFiltering &&
            recommender?.filterContent() != false
        ) {
            val recommenderMaxTileOverride = recommender?.getMaxTileOverride()
            filterRecommenderDataContent(
                recommenderData = recommenderData,
                requestId = requestId,
                retailerToken = retailerToken,
                tokenIdsToBrands = tokenIdsToBrands,
                tokenIdToProducts = tokenIdToProducts,
                tokenIdToFlashSales = tokenIdToFlashSales,
                context = context,
                categoryTree = categoryTree,
                navigationTree = navigationTree,
                zipCodeProtectedBrands = zipCodeProtectedBrands,
                brandExclusionRules = brandExclusionRules,
                restrictedProductRule = restrictedProductRule,
                includeSalesPausedProducts = includeSalesPausedProducts,
                maxTileOverride = recommenderMaxTileOverride,
            )
        } else {
            recommenderData
        }

        // If insufficient elements, remove it
        return filterIfInsufficientRecommenderData(filteredRecommenderData, context)
    }

    private fun filterRecommenderDataContent(
        recommenderData: RecommenderData,
        requestId: String? = null,
        retailerToken: Token<RETAILER>?,
        tokenIdsToBrands: Map<String, LayoutBrand>,
        tokenIdToProducts: Map<String, LayoutProduct>,
        tokenIdToFlashSales: Map<String, FlashSale>,
        categoryTree: CategoryTree?,
        navigationTree: CategoryTree?,
        zipCodeProtectedBrands: Set<Token<BRAND>>?,
        brandExclusionRules: Set<BrandExclusionRule>?,
        restrictedProductRule: RestrictedProductRule,
        includeSalesPausedProducts: Boolean,
        context: LayoutCompilerContext,
        maxTileOverride: Int? = null,
    ): RecommenderData {
        when (recommenderData) {
            is RecommenderDataWithProducts -> {
                val filteredProductTokens = filterProductTokens(
                    productTokens = recommenderData.effectiveProducts(context).map { it.token },
                    recommenderData = recommenderData,
                    context = context,
                    requestId = requestId,
                    retailerToken = retailerToken,
                    tokenIdToBrands = tokenIdsToBrands,
                    tokenIdToProducts = tokenIdToProducts,
                    zipCodeProtectedBrands = zipCodeProtectedBrands,
                    brandExclusionRules = brandExclusionRules,
                    restrictedProductRule = restrictedProductRule,
                    includeSalesPausedProducts = includeSalesPausedProducts,
                    maxTileOverride = maxTileOverride,
                ).toSet()
                recommenderData.retainProducts(context, filteredProductTokens)
            }
            is RecommenderDataWithBrandTiles -> {
                val filteredBrandTokens = filterBrandTokens(
                    brandTokens = recommenderData.effectiveBrandTokens(context),
                    recommenderData = recommenderData,
                    context = context,
                    requestId = requestId,
                    retailerToken = retailerToken,
                    tokenIdsToBrands = tokenIdsToBrands,
                    zipCodeProtectedBrands = zipCodeProtectedBrands,
                    brandExclusionRules = brandExclusionRules,
                    maxTileOverride = maxTileOverride,
                )
                recommenderData.retainBrands(context, filteredBrandTokens.toSet())
            }
            is RecommenderDataWithFlashSaleTiles -> {
                val filteredFlashSaleTokens = filterFlashSaleTokens(
                    flashSalesTokens = context.getEffectiveRecoveryKeys(recommenderData),
                    recommenderData = recommenderData,
                    context = context,
                    retailerToken = retailerToken,
                    requestId = requestId,
                    tokenIdToFlashSales = tokenIdToFlashSales,
                    tokenIdToBrands = tokenIdsToBrands,
                    zipCodeProtectedBrands = zipCodeProtectedBrands,
                    brandExclusionRules = brandExclusionRules,
                )
                context.setModifiedRecoveryKeys(recommenderData, filteredFlashSaleTokens)
            }
            is RecommenderDataWithCategoryTiles -> {
                val filteredCategories = filterCategories(
                    categories = context.getEffectiveRecoveryKeys(recommenderData),
                    recommenderData = recommenderData,
                    context = context,
                    categoryTree = categoryTree,
                    navigationTree = navigationTree,
                )
                context.setModifiedRecoveryKeys(recommenderData, filteredCategories)
            }
            is RecommenderDataWithInsightTiles -> {
                val filteredInsightTokens = filterInsightTokens(context.getEffectiveRecoveryKeys(recommenderData))
                context.setModifiedRecoveryKeys(recommenderData, filteredInsightTokens)
            }
            is RecommenderDataWithImageFanTiles -> {
                val filteredImageFanTileTokens = filterImageFanTileTokens(
                    imageFanTileTokens = context.getEffectiveRecoveryKeys(recommenderData),
                    navigationTree = navigationTree,
                    context = context,
                )
                context.setModifiedRecoveryKeys(recommenderData, filteredImageFanTileTokens)
            }
        }
        if (recommenderData is LayoutElementRecommenderDataInterface) {
            return recommenderData.copyWithRecoveryKey(context)
        }

        return recommenderData
    }

    private fun filterBrandTokens(
        brandTokens: List<Token<BRAND>>,
        recommenderData: RecommenderData,
        context: LayoutCompilerContext,
        requestId: String? = null,
        retailerToken: Token<RETAILER>?,
        tokenIdsToBrands: Map<String, LayoutBrand>,
        zipCodeProtectedBrands: Set<Token<BRAND>>?,
        brandExclusionRules: Set<BrandExclusionRule>?,
        maxTileOverride: Int?,
    ): List<Token<BRAND>> {
        val brandExclusionRulesFormatted = pageLayoutBrandExclusionRulesHelperFactory.create(
            brandExclusionRules = brandExclusionRules ?: context.brandExclusionRules,
            sourceBrands = tokenIdsToBrands.values,
            requestId = requestId,
            retailerToken = retailerToken,
            displayPage = context.displayPage,
        )
        val elementSizeLimit =
            maxTileOverride ?: context.defaultContainerTileLimit ?: settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420)
        val layoutElementIdentifier = recommenderData.onClickEventName ?: UNKNOWN_ON_CLICK_EVENT_NAME
        val brandList = brandTokens
            .asSequence()
            .mapNotNull { tokenIdsToBrands[it.id] }
            .filterNot { brand ->
                shouldSkipBrand(
                    brand = brand,
                    isFlashSale = false,
                    brandExclusionRules = brandExclusionRules ?: context.brandExclusionRules,
                    context = context,
                    zipCodeProtectedBrands = zipCodeProtectedBrands,
                    allowBrandsWithBadScore = false,
                )
            }
            .filterIndexed { index, brand ->
                !brandExclusionRulesFormatted.checkExclusionAndMaybeLog(brand, index, layoutElementIdentifier)
            }
            .take(elementSizeLimit)
            .toList()
        brandExclusionRulesFormatted.writeExclusionLogsToKinesis()

        return brandList.mapNotNull { it.token?.toToken<BRAND>() }
    }

    private fun filterProductTokens(
        productTokens: List<Token<PRODUCT>>,
        recommenderData: RecommenderData,
        context: LayoutCompilerContext,
        requestId: String? = null,
        retailerToken: Token<RETAILER>?,
        tokenIdToBrands: Map<String, LayoutBrand>,
        tokenIdToProducts: Map<String, LayoutProduct>,
        zipCodeProtectedBrands: Set<Token<BRAND>>?,
        brandExclusionRules: Set<BrandExclusionRule>?,
        restrictedProductRule: RestrictedProductRule,
        includeSalesPausedProducts: Boolean,
        maxTileOverride: Int? = null,
    ): List<Token<PRODUCT>> {
        val products = productTokens.mapNotNull { tokenIdToProducts[it.id] }
        val brandExclusionRules = pageLayoutBrandExclusionRulesHelperFactory.create(
            brandExclusionRules = brandExclusionRules ?: context.brandExclusionRules,
            sourceBrands = tokenIdToBrands.values,
            requestId = requestId,
            retailerToken = retailerToken,
            displayPage = context.displayPage,
        )
        val minNumberOfProductsInclusive = minNumberOfTilesForCarousel(
            recommenderData = recommenderData,
            minTilePerSlide = DEFAULT_MIN_TILES_PER_SLIDE,
            context = context,
        )
        val layoutIdentifier = recommenderData.onClickEventName ?: UNKNOWN_ON_CLICK_EVENT_NAME
        // Apply maxTileOverride after eligibility filtering, mirroring filterBrandTokens, so a recommender's per-element
        // cap (e.g., RecommenderConfig.maxTileOverride) is honored against the eligible candidate set rather than the
        // raw upstream list. Recommenders that pre-trim candidates risk falling below their min when stale/restricted
        // items appear in the leading positions; the cap is only meaningful when applied post-filter.
        val elementSizeLimit =
            maxTileOverride ?: context.defaultContainerTileLimit ?: settings.get(LAYOUT_ELEMENT_DATA_LIMIT_220420)
        val filteredProductList = restrictedProductRule
            .removeRestrictedProducts(
                products = products,
                minNumberOfProductsInclusive = minNumberOfProductsInclusive,
                identifierName = layoutIdentifier,
                productBrandsByToken = tokenIdToBrands.mapValues { it.value.toRestrictedProductBrand() },
                includeSalesPausedProducts = includeSalesPausedProducts,
            )
        val afterBrandFiltering = filteredProductList
            .asSequence()
            .filterNot { product ->
                shouldSkipBrand(
                    brand = tokenIdToBrands.getValue(checkNotNull(product.brandToken)),
                    isFlashSale = false,
                    brandExclusionRules = setOf(),
                    context = context,
                    zipCodeProtectedBrands = zipCodeProtectedBrands,
                    allowBrandsWithBadScore = true,
                )
            }
            .toList()
        val afterBrandExclusionRules = afterBrandFiltering
            .asSequence()
            .filterIndexed { index, product ->
                !brandExclusionRules.checkExclusionAndMaybeLog(product, index, layoutIdentifier)
            }
            .toList()
        val finalFilteredProducts = afterBrandExclusionRules
            .take(elementSizeLimit)
        brandExclusionRules.writeExclusionLogsToKinesis()

        val finalTokens = finalFilteredProducts.mapNotNull { it.token?.toToken<PRODUCT>() }
        return finalTokens
    }

    private fun filterFlashSaleTokens(
        flashSalesTokens: List<Token<FLASH_SALE>>,
        recommenderData: RecommenderData,
        context: LayoutCompilerContext,
        retailerToken: Token<RETAILER>?,
        requestId: String? = null,
        tokenIdToFlashSales: Map<String, FlashSale>,
        tokenIdToBrands: Map<String, LayoutBrand>,
        zipCodeProtectedBrands: Set<Token<BRAND>>?,
        brandExclusionRules: Set<BrandExclusionRule>?,
    ): List<Token<FLASH_SALE>> {
        val flashSales = flashSalesTokens.mapNotNull { tokenIdToFlashSales[it.id] }
        val flashSaleBrands = tokenIdToBrands.filterKeys { brandToken ->
            brandToken in flashSales.mapToSet { it.brandToken!! }
        }

        val brandExclusionRules = pageLayoutBrandExclusionRulesHelperFactory.create(
            brandExclusionRules = brandExclusionRules ?: context.brandExclusionRules,
            sourceBrands = flashSaleBrands.values,
            requestId = requestId,
            retailerToken = retailerToken,
            displayPage = context.displayPage,
        )

        val now = clock.currentDateTime()
        val layoutElementIdentifier = recommenderData.onClickEventName ?: UNKNOWN_ON_CLICK_EVENT_NAME
        val filteredFlashSales = flashSales
            .asSequence()
            .filter { it.brandToken in flashSaleBrands.keys }
            .filterNot { retailerToken != null && it.returnedByRetailerToken == retailerToken.id }
            .filterNot { flashSale ->
                shouldSkipBrand(
                    brand = flashSaleBrands.getValue(flashSale.brandToken!!),
                    isFlashSale = true,
                    brandExclusionRules = setOf(),
                    context = context,
                    zipCodeProtectedBrands = zipCodeProtectedBrands,
                    allowBrandsWithBadScore = true,
                )
            }
            .filterNot { flashSale ->
                val isInactive = flashSale.availableForSale != true || flashSale.startAt == null || flashSale.expireAt == null
                val isSold = flashSale.sold == true
                val isExpired = flashSale.expireAt != null && DateTimes.fromMillis(flashSale.expireAt!!) < now

                isInactive || isSold || isExpired
            }
            .filterIndexed { index, flashSale ->
                !brandExclusionRules.checkExclusionAndMaybeLog(flashSale, index, layoutElementIdentifier)
            }
            .mapNotNull { it.token?.toToken<FLASH_SALE>() }
            .toList()

        brandExclusionRules.writeExclusionLogsToKinesis()

        return filteredFlashSales
    }

    private fun filterCategories(
        categories: List<String>,
        context: LayoutCompilerContext,
        recommenderData: RecommenderData,
        categoryTree: CategoryTree?,
        navigationTree: CategoryTree?,
    ): List<String> {
        return if (context.displayPage in setOf(CATEGORY_PAGE, DISCOVER_PAGE)) {
            val navigationTree = navigationTree ?: context.navigationTree
            filterCategoriesInCategoryPageLayoutElement(categories, navigationTree)
        } else {
            filterCategoriesInHomepageLayoutElement(
                categories = categories,
                categoryTree = categoryTree ?: context.categoryTree,
                navigationTree = navigationTree ?: context.navigationTree,
                displayPage = context.displayPage.toComponentDisplayPage(),
                layoutIdentifier = recommenderData.onClickEventName
                    ?: UNKNOWN_ON_CLICK_EVENT_NAME,
            )
        }
    }

    private fun filterCategoriesInCategoryPageLayoutElement(
        categories: List<String>,
        navigationTree: CategoryTree,
    ): List<String> {
        return categories
            .mapNotNull { token ->
                navigationTree.findCategoryByPathIdentifier(token)?.pathIdentifier
                    ?: categoryTreeService.getMostSimilarCategoryInCategoryTree(
                        categoryPathIdentifier = token,
                        categoryTree = navigationTree,
                        sameLevel = true,
                    )?.pathIdentifier
            }
            .distinct()
    }

    private fun filterCategoriesInHomepageLayoutElement(
        categories: List<String>,
        categoryTree: CategoryTree,
        navigationTree: CategoryTree,
        displayPage: ComponentDisplayPage,
        layoutIdentifier: String,
    ): List<String> {
        // During markets, all cta links will have the extra market filters
        val filterKeys = if (displayPage == ComponentDisplayPage.FAIRE_MARKET_HOMEPAGE_V2) {
            MAKER_SPECIAL_FILTERS
        } else {
            null
        }

        return categories
            .mapNotNull { token ->
                if (token.startsWith(BRAND_INSIGHTS_PATH_IDENTIFIER)) return@mapNotNull token
                val category = navigationTree.findCategoryByPathIdentifier(token, logFailures = false)
                    ?: categoryTreeService.getMostSimilarCategoryInCategoryTree(token, categoryTree, sameLevel = true)
                if (category == null) {
                    logger.warn("Could not find category $token for tall category tiles for tile $layoutIdentifier")
                    return@mapNotNull null
                }

                val rawCtaLinkUrl =
                    getCtaLinkUrl(navigationTree.findPathCategoriesByPathIdentifier(token), filterKeys)
                if (rawCtaLinkUrl == null) {
                    logger.warn("Could not find cta link for $token for tall category tiles for $layoutIdentifier")
                    return@mapNotNull null
                } else {
                    return@mapNotNull category.pathIdentifier
                }
            }
            .distinct()
    }

    private fun filterInsightTokens(
        insightTokens: List<Token<RETAILER_BRAND_INSIGHT>>,
    ): List<Token<RETAILER_BRAND_INSIGHT>> {
        val insightToExpirationMap = retailerBrandInsightsFetcher.getInsightExpirationDateByToken(insightTokens)
        val now = clock.currentDateTime()
        return insightTokens
            .filter { token ->
                val expirationDate = insightToExpirationMap[token]
                expirationDate == null || expirationDate > now
            }
    }

    private fun filterIfInsufficientElements(
        layoutElement: LayoutElement,
        context: LayoutCompilerContext,
    ): LayoutElement? {
        val minNumberOfTilesForCarousel = minNumberOfTilesForCarousel(
            layoutElement = layoutElement,
            minTilePerSlide = settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT),
            context = context,
        )
        val hasSufficientElements =
            layoutElement.tokens.size + layoutElement.layoutElementData.size >= minNumberOfTilesForCarousel

        return layoutElement.takeIf { hasSufficientElements }
    }

    private fun filterIfInsufficientRecommenderData(
        recommenderData: RecommenderData,
        context: LayoutCompilerContext,
    ): RecommenderData? {
        if (recommenderData is LayoutElementRecommenderDataInterface) {
            return filterIfInsufficientElements(recommenderData.layoutElement, context)
                ?.let { recommenderData.copy(layoutElement = it) }
        }
        if (recommenderData !is WithTileRecoveryKeys<*>) return recommenderData

        val minNumberOfTilesForCarousel = minNumberOfTilesForCarousel(
            recommenderData = recommenderData,
            minTilePerSlide = settings.get(LAYOUT_ELEMENT_DATA_MIN_LIMIT),
            context = context,
        )
        val effectiveRecoveryKeys = context.getEffectiveRecoveryKeys(recommenderData)
        val hasSufficientElements =
            effectiveRecoveryKeys.size >= minNumberOfTilesForCarousel

        return recommenderData.takeIf { hasSufficientElements }
    }

    private fun minNumberOfTilesForCarousel(
        layoutElement: LayoutElement,
        minTilePerSlide: Int,
        context: LayoutCompilerContext,
    ): Int {
        return if (layoutElement.type == LayoutElement.Type.NO_OP_LAYOUT_ELEMENT) {
            0
        } else {
            layoutElement.getRecommenderByContext(context)?.getMinTileOverride() ?: minTilePerSlide
        }
    }

    /**
     * A no-op carrier renders nothing and deliberately holds no tiles: clients draw nothing for it but still honour the
     * assignment actions it carries, so holding it to the carousel tile minimum filters out the very experiment
     * exposure it exists to record. The [LayoutElement] overload above already exempts
     * [LayoutElement.Type.NO_OP_LAYOUT_ELEMENT]; component recommenders need the same exemption, which is what the
     * removed TODO in [filterIfInsufficientRecommenderData] was asking for.
     */
    private fun minNumberOfTilesForCarousel(
        recommenderData: RecommenderData,
        minTilePerSlide: Int,
        context: LayoutCompilerContext,
    ): Int {
        if (recommenderData.type == ComponentType.NO_OP_LAYOUT_ELEMENT) return 0
        if (recommenderData !is WithTileRecoveryKeys<*>) return 0

        return recommenderData.getRecommenderByContext(context)?.getMinTileOverride() ?: minTilePerSlide
    }

    private fun getCtaLinkUrl(categories: List<Category>, filterKeys: List<String>? = null): HttpUrl? {
        return urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
            .getCategoryPageUrl(categories.mapNotNull { it.urlId }, filterKeys)
    }

    private fun shouldSkipBrand(
        brand: LayoutBrand,
        isFlashSale: Boolean = false,
        brandExclusionRules: Set<BrandExclusionRule>,
        context: LayoutCompilerContext,
        zipCodeProtectedBrands: Set<Token<BRAND>>?,
        allowBrandsWithBadScore: Boolean,
    ): Boolean {
        // These are sanity checks on the brand to make sure the brand is still active and has good content.
        // For flash sales, these particular checks do not matter
        if (!isFlashSale &&
            (
                brand.active != true ||
                    brand.isInternal == true ||
                    brand.squaredImage == null
                )
        ) {
            return true
        }

        return recommendableBrandsFilter.shouldHideBrand(
            brand = brand,
            zipCodeProtectedBrands = zipCodeProtectedBrands ?: context.zipCodeProtectedBrands,
            brandExclusionRules = brandExclusionRules,
            brandRestrictionsRetailer = context.retailer?.let { retailer ->
                BrandRestrictions.BrandRestrictionsRetailer.fromLayoutRetailer(retailer)
            },
            allowBrandsWithBadScore = allowBrandsWithBadScore,
        )
    }

    private fun filterImageFanTileTokens(
        imageFanTileTokens: List<String>,
        navigationTree: CategoryTree?,
        context: LayoutCompilerContext,
    ): List<String> {
        return imageFanTileTokens
            .mapNotNull { token ->
                if (token.startsWith(CATEGORY_IMAGE_FAN_TOKEN_PREFIX)) {
                    mayBeGetValidCategoryTokenForImageFanTile(token, navigationTree ?: context.navigationTree)
                } else {
                    token
                }
            }
            .distinct()
    }

    private fun mayBeGetValidCategoryTokenForImageFanTile(
        token: String,
        navigationTree: CategoryTree,
    ): String? {
        val pathId = token.split(":").last()
        val validCategory = navigationTree.findCategoryByPathIdentifier(pathId)?.pathIdentifier
            ?: categoryTreeService.getMostSimilarCategoryInCategoryTree(
                categoryPathIdentifier = pathId,
                categoryTree = navigationTree,
                sameLevel = true,
            )?.pathIdentifier ?: return null

        return "$CATEGORY_IMAGE_FAN_TOKEN_PREFIX$validCategory"
    }
}
