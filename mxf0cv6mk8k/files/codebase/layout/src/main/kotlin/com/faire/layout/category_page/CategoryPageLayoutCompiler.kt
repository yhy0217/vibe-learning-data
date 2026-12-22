package com.faire.layout.category_page

import com.faire.browse.algotorial.constants.AlgotorialComponentIdentifier.BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER
import com.faire.category.CategoryPathIdentifiers.ALL_APPAREL_C1_CATEGORY_PATH_IDENTIFIERS
import com.faire.category.CategoryPathIdentifiers.BESTSELLERS
import com.faire.category.CategoryPathIdentifiers.ECO_FRIENDLY_PRODUCTS
import com.faire.category.CategoryPathIdentifiers.FOOD_BEVERAGE_C1_PATH_IDENTIFIERS
import com.faire.category.CategoryPathIdentifiers.KIDS_BABY_PATH_IDENTIFIER
import com.faire.category.CategoryPathIdentifiers.NAM_RETAILER_STORIES_C1_PATH_IDENTIFIERS
import com.faire.category.CategoryPathIdentifiers.SEASONAL_HUB_C1_PATH_IDENTIFIERS
import com.faire.category.CategoryValidator
import com.faire.category.GeneralizedCategoryConfig
import com.faire.category.GeneralizedCategoryResponse
import com.faire.category.navigation.NavigationTreeService
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_DEFAULT_PERSONALIZED
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_APPAREL_SPECIFIC
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_DEFAULT_PERSONALIZED
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_ECO_FRIENDLY
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C2_FOOD_DRINK_SPECIFIC
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_APPAREL_SPECIFIC
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_DEFAULT
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_DEFAULT_PERSONALIZED
import com.faire.layout.DynamicCategoryPageLayoutRankingKeys.C3_ECO_FRIENDLY
import com.faire.layout.LayoutSetting.CATEGORY_PAGE_LAYOUT_CONFIGURATION
import com.faire.layout.LayoutSetting.DISABLE_SDUI_FPS_COMPONENTS_FOR_NAVIGATION_PATH_SUFFIX
import com.faire.layout.LayoutSetting.SDUI_APP_FPS_PAGE_SIZE
import com.faire.layout.ResponsiveValue
import com.faire.layout.browse.layout_recommenders.retailer_layout_recommenders.BrowseRecentlyViewedSduiRecommenderV2
import com.faire.layout.browse.utils.BrowseConfigFetcher
import com.faire.layout.page_template.CatNavPageResolver
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.layout.server_driven_ui_page_composers.ScrollAwayFilterBarModeResolver
import com.faire.layout_compiler.ComponentSpacingFiller
import com.faire.layout_compiler.LayoutCompiler
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.page_template.PageTemplate
import com.faire.layout_compiler.page_template.pageTemplate
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.data.BannerVariant
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSDUINavigationTreeRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.PageIdentifier
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.scope.LegacyRenderingConfig
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val BROWSE_RECOMMENDED_BRANDS_COMPONENT_NAME_PREFIX = "browse_recommended_brands_recommender"

private val DEFAULT_SPACING = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L)

private val SEASONAL_HUB_BRAND_CAROUSEL_TOP_SPACING = DEFAULT_SPACING.copy(
    mobileAndAbove = Spacing.SPACING_NONE,
    desktopAndAbove = Spacing.SPACING_NONE,
)

private val SEASONAL_HUB_BRAND_CAROUSEL_BOTTOM_SPACING = DEFAULT_SPACING.copy(mobileAndAbove = Spacing.SPACING_NONE)

private val DEFAULT_STACK_ROW_SPACING = ResponsiveValue.responsive(
    mobileAndAbove = Spacing.R,
    tabletAndAbove = Spacing.L,
    desktopAndAbove = Spacing.L,
    xLargeAndAbove = Spacing.L,
)

private val NO_STACK_ROW_SPACING = ResponsiveValue.uniform(Spacing.SPACING_NONE)

private val SEASONAL_HUB_WEB_BRAND_CAROUSEL_TOP_SPACING =
    ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)

private val SEASONAL_HUB_WEB_BRAND_CAROUSEL_BOTTOM_SPACING =
    ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)

private val FALLBACK_TEMPLATE: List<String> = CategoryPageFallbackRecommenderSource.allRecommenders
    .map { it.java.simpleName }

private val ALWAYS_PREPENDED_RECOMMENDER_CLASS_NAMES: List<String> = listOf(
    CategoryPageTitleComponentProducerRecommender::class,
    TrendingLocalHubAssignmentSduiProducerRecommender::class,
).map { it.java.simpleName }

@Singleton
internal class CategoryPageLayoutCompiler @Inject internal constructor(
    private val browseConfigFetcher: BrowseConfigFetcher,
    private val sessionDataProvider: SessionDataProvider,
    private val categoryValidator: CategoryValidator,
    private val settings: Settings,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val categoryPageGridHelper: CategoryPageGridHelper,
    private val navigationTreeService: NavigationTreeService,
    private val pageTemplateSelector: PageTemplateSelector,
    private val layoutCompilerContextProvider: ActionScoped<LayoutCompilerContext>,
    private val scrollAwayFilterBarModeResolver: ScrollAwayFilterBarModeResolver,
) : LayoutCompiler<CategoryPageLayoutRequest>(
    displayPage = CATEGORY_PAGE,
    displayPageType = DisplayPageType.CATEGORY_PAGE,
    viewInstanceIdentifier = { it?.pathIdentifier },
    regenerateSyncIfEmpty = false,
    badgeRenderingConfig = { context ->
        if (context.secondaryIdentifier == BESTSELLERS) {
            LegacyRenderingConfig.DISCOVER_BESTSELLERS_FOCUS
        } else {
            LegacyRenderingConfig.DISCOVER
        }
    },
) {
    /**
     * Resolves the ordered list of recommender class names (algotorial override, dynamic
     * ranking-key config, or the static [FALLBACK_TEMPLATE]) for this request's category/navigation
     * path. Returns null when there's no navigation path to resolve against.
     */
    internal fun getOrderedRecommenderClassNames(context: LayoutCompilerContext): List<String>? {
        val pathIdentifier = context.secondaryIdentifier ?: return null

        val browseTemplate = browseConfigFetcher.getBrowsePageTemplate(context.retailerToken, pathIdentifier)
        if (browseTemplate != null) {
            return browseTemplate.map { recommenderClassName ->
                if (recommenderClassName == BROWSE_RECENTLY_VIEWED_SDUI_RECOMMENDER) {
                    BrowseRecentlyViewedSduiRecommenderV2::class.java.simpleName
                } else {
                    recommenderClassName
                }
            }
        }

        val isMobile = actionScopedRequestInformation.getOrThrow().isMobileApp
        val category = context.categoryTree.findGeneralCategoryByPathIdentifier(pathIdentifier)
        val personalizedConfig = getPersonalizedCategoryConfig(
            pathIdentifier,
            category != null,
            context.retailerTokenOptional,
        )
        val isSubsetOfPersonalized = (personalizedConfig?.isShopByPlusSize == true)
            || (personalizedConfig?.isNewBrands == true)
            || (personalizedConfig?.isNewProducts == true)
        val isEligible = (category != null || isSubsetOfPersonalized) && !isMobile

        if (isEligible) {
            val sessionData = sessionDataProvider.getOrThrow()
            val dynamicMap = settings.get(sessionData, CATEGORY_PAGE_LAYOUT_CONFIGURATION)
            val rankingKey = computeRankingKey(pathIdentifier, isSubsetOfPersonalized, dynamicMap)
            val template = dynamicMap[rankingKey]
            if (template != null) {
                return template
            }
        }

        return FALLBACK_TEMPLATE
    }

    /**
     * Opts every `viewLayoutPlacement` (TOP, FPS, and unset/"both") into the page-template rendering
     * path. The title component that only the legacy path's web requests render is now
     * [CategoryPageTitleComponentProducerRecommender], just another slot in [recommenderClassNames].
     */
    override fun getPageTemplate(context: LayoutCompilerContext): PageTemplate {
        val request = context.request as CategoryPageLayoutRequest

        val orderedRecommenderClassNames = getOrderedRecommenderClassNames(context).orEmpty()
        val recommenderClassNames = ALWAYS_PREPENDED_RECOMMENDER_CLASS_NAMES + orderedRecommenderClassNames
        val source = CategoryPageRecommenderSource(recommenderClassNames, context.recommenderByClassName)
        val isWeb = actionScopedRequestInformation.getOrThrow().isWeb
        val requestId = context.requestId.orEmpty()
        val servesSeasonalHubWebLayout = isWeb &&
            context.secondaryIdentifier in SEASONAL_HUB_C1_PATH_IDENTIFIERS
        val servesCatNavRedesignTreatmentLayout = isWeb && CatNavRedesignTreatmentSpacing.isTreatmentPage(
            categoryPathIdentifier = context.secondaryIdentifier,
            navigationTree = context.navigationTree,
            requestInformation = actionScopedRequestInformation.getOrThrow(),
            isInTreatment = ::isInCatNavRedesignTreatment,
        )

        return pageTemplate(source) { recs, _ ->
            if (request.viewLayoutPlacement != ViewLayoutPlacement.FPS) {
                stackSection(
                    isRequiredForInteractivity = false,
                    style = SectionStyle(
                        contentWidth = categoryPageGridHelper.getTopSectionContentWidth(isWeb),
                    ),
                    rowSpacing = if (servesSeasonalHubWebLayout || servesCatNavRedesignTreatmentLayout) {
                        NO_STACK_ROW_SPACING
                    } else {
                        DEFAULT_STACK_ROW_SPACING
                    },
                ) {
                    componentGroup(recs.all)
                }
            }

            val fpsConfig = resolveFilterablePaginatedSectionConfig(request, requestId)
            if (fpsConfig != null) {
                filterablePaginatedSection(
                    isRequiredForInteractivity = true,
                    style = fpsConfig.style,
                    filterBarConfiguration = fpsConfig.filterBarConfiguration,
                    interPageSpacing = fpsConfig.interPageSpacing,
                    getSDUIFilteredComponents = fpsConfig.getSDUIFilteredComponents,
                    getSDUINavigationTreeRequest = fpsConfig.getSDUINavigationTreeRequest,
                )
            }
        }
    }

    /**
     * Mirrors the legacy `getFilterablePaginatedSection`'s gating, filter-bar wiring, and
     * deprecated-field computation (`getSDUIFilteredComponents`/`getSDUINavigationTreeRequest`, still
     * read by older clients) to build the FPS placeholder section for the page-template rendering path.
     */
    private fun resolveFilterablePaginatedSectionConfig(
        request: CategoryPageLayoutRequest,
        requestId: String,
    ): FpsSectionConfig? {
        if (request.viewLayoutPlacement == ViewLayoutPlacement.TOP) return null
        val pathIdentifier = request.pathIdentifier ?: return null

        val navigationTree = navigationTreeService.getTree()
        val navigationPath = navigationTree.findNavigationPath(pathIdentifier) ?: return null
        val retailerToken = categoryPageGridHelper.getRetailerToken() ?: return null

        settings.get(retailerToken, DISABLE_SDUI_FPS_COMPONENTS_FOR_NAVIGATION_PATH_SUFFIX).forEach { suffix ->
            if (navigationPath.endsWith(suffix)) return null
        }

        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val isWeb = requestInformation?.isWeb == true
        val isApp = requestInformation?.isMobileApp == true
        val isProductBasedPage = navigationTree.findCategoryByPathIdentifier(navigationPath)?.isProductBased == true
        val sessionData = sessionDataProvider.get()
        val retailerUserSession = RetailerSessionData.fromSessionData(sessionData)
        val isGridImmersionEnabled = retailerUserSession?.let { retailerSessionData ->
            settings.get(retailerSessionData, ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        } ?: false
        val responsiveHorizontalPadding = if (isApp) {
            if (isGridImmersionEnabled && isProductBasedPage) {
                ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)
            } else {
                ResponsiveSpacing(mobileAndAbove = Spacing.R)
            }
        } else {
            null
        }

        val filterBarConfiguration = FilterablePaginatedSection.FilterBarConfiguration(
            loggingData = categoryPageGridHelper.getFilterBarLoggingData(requestId),
            filterBarMode = scrollAwayFilterBarModeResolver.resolveForCategoryPage(
                sessionData = sessionData,
                categoryPathIdentifier = pathIdentifier,
            ),
        )

        val pageSize = if (isWeb) {
            // Current assumption is that page size is static, so we can always use the page size of first page.
            pageTemplateSelector.getTemplate(
                pageNumber = 1,
                categoryPathIdentifier = pathIdentifier,
                navigationTree = navigationTree,
                requestInformation = requestInformation,
            ).template.pageSize.toLong()
        } else {
            settings.get(retailerUserSession ?: return null, SDUI_APP_FPS_PAGE_SIZE)
        }

        return FpsSectionConfig(
            style = SectionStyle(
                contentWidth = categoryPageGridHelper.getFpsSectionContentWidth(
                    isWeb = isWeb,
                    categoryPathIdentifier = pathIdentifier,
                ),
                responsiveHorizontalPadding = responsiveHorizontalPadding,
                responsiveTopPadding = categoryPageGridHelper.getFpsSectionTopPadding(
                    requestInformation,
                    pathIdentifier,
                ),
            ),
            filterBarConfiguration = filterBarConfiguration,
            getSDUIFilteredComponents = GetSDUIFilteredComponentsRequest(
                pageIdentifier = PageIdentifier(categoryPage = PageIdentifier.CategoryPageIdentifier(navigationPath)),
                filterKeys = request.filterKeys,
                paginationData = RequestPaginationData(
                    pageNumber = 1L,
                    pageSize = pageSize,
                ),
            ),
            getSDUINavigationTreeRequest = if (isApp) {
                null
            } else {
                GetSDUINavigationTreeRequest(navigationPath = navigationPath)
            },
            interPageSpacing = if (isApp) {
                ResponsiveSpacing(mobileAndAbove = Spacing.XS)
            } else {
                null
            },
        )
    }

    override val componentStyleAdjustments: (List<Component>) -> Map<Int, Component.ComponentStyle?> = { components ->
        val lastIndex = components.lastIndex
        val servesSeasonalHubLayout =
            layoutCompilerContextProvider.get().secondaryIdentifier in SEASONAL_HUB_C1_PATH_IDENTIFIERS
        val isWeb = actionScopedRequestInformation.getIfInScope()?.isWeb == true
        val topImageBannerCount = components.takeWhile { it.isImageBanner() }.size
        val firstTrailingHeroBannerIndex = components.size - components.takeLastWhile { it.isHeroBanner() }.size
        val dropsTrailingHeroBannerBottomSpacing by lazy {
            servesSeasonalHubLayout && isWeb && CatNavPageResolver.isEligibleForCatNavRedesign(
                categoryPathIdentifier = layoutCompilerContextProvider.get().secondaryIdentifier,
                navigationTree = layoutCompilerContextProvider.get().navigationTree,
                requestInformation = actionScopedRequestInformation.getIfInScope(),
            ) && isInCatNavRedesignTreatment()
        }

        components.indices.associateWith { i ->
            val component = components[i]
            var style = ComponentSpacingFiller.fillIfUnset(component, DEFAULT_SPACING)
            val componentName = component.loggingData?.componentName
            val isBrandsCarousel = component.carouselComponent != null &&
                componentName?.startsWith(BROWSE_RECOMMENDED_BRANDS_COMPONENT_NAME_PREFIX) == true

            style = style.copy(
                contentWidth = if (
                    component.bannerComponent != null ||
                    component.splitImageBannerComponent != null ||
                    (
                        component.carouselComponent != null &&
                            !isBrandsCarousel &&
                            componentName?.startsWith("browse_recently_viewed_recommender") != true
                        )
                ) {
                    ContentWidth.DESKTOP_XLARGE
                } else {
                    ContentWidth.DESKTOP_LARGE
                },
            )

            if (servesSeasonalHubLayout && isBrandsCarousel) {
                style = if (isWeb) {
                    style.copy(
                        responsiveTopSpacing = SEASONAL_HUB_WEB_BRAND_CAROUSEL_TOP_SPACING,
                        responsiveBottomSpacing = SEASONAL_HUB_WEB_BRAND_CAROUSEL_BOTTOM_SPACING,
                    )
                } else {
                    style.copy(
                        responsiveTopSpacing = SEASONAL_HUB_BRAND_CAROUSEL_TOP_SPACING,
                        responsiveBottomSpacing = SEASONAL_HUB_BRAND_CAROUSEL_BOTTOM_SPACING,
                    )
                }
            }

            // Remove padding specifically for a top image banner on browse pages.
            val isTopImageBanner = if (servesSeasonalHubLayout) {
                i < topImageBannerCount
            } else {
                i == 0 && component.isImageBanner()
            }
            if (isTopImageBanner) {
                val alsoRemoveBottomPadding = components.size == 1
                style = style.copy(
                    topSpacing = Spacing.SPACING_NONE,
                    responsiveTopSpacing = null,
                    bottomSpacing = if (alsoRemoveBottomPadding) Spacing.SPACING_NONE else style.bottomSpacing,
                    responsiveBottomSpacing = if (alsoRemoveBottomPadding) null else style.responsiveBottomSpacing,
                )
            }

            // Remove bottom padding specifically for a header right above the product grid.
            val isHeader = component.headerComponent != null || component.headerCommunityComponent != null
            if (i == lastIndex && isHeader && style.backgroundColor == null) {
                style = style.copy(bottomSpacing = Spacing.SPACING_NONE, responsiveBottomSpacing = null)
            }

            if (i >= firstTrailingHeroBannerIndex && dropsTrailingHeroBannerBottomSpacing) {
                style = style.copy(bottomSpacing = Spacing.SPACING_NONE, responsiveBottomSpacing = null)
            }

            CatNavRedesignTreatmentSpacing.adjustStyleForTreatment(
                component = component,
                style = style,
                categoryPathIdentifier = layoutCompilerContextProvider.get().secondaryIdentifier,
                navigationTree = { layoutCompilerContextProvider.get().navigationTree },
                requestInformation = { actionScopedRequestInformation.getIfInScope() },
                isInTreatment = ::isInCatNavRedesignTreatment,
            )
        }
    }

    private fun isInCatNavRedesignTreatment(): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120)
    }

    private fun getPersonalizedCategoryConfig(
        navigationPath: String,
        isGeneralizedCategory: Boolean,
        retailerToken: Token<RETAILER>?,
    ): GeneralizedCategoryConfig? {
        if (isGeneralizedCategory) return null
        val generalizedCategory = categoryValidator.parseGeneralizedCategory(navigationPath, retailerToken, null)
        if (generalizedCategory is GeneralizedCategoryResponse.Invalid) return null
        return generalizedCategory.getOrThrow().config()
    }

    private fun computeRankingKey(
        categoryIdentifier: String,
        isPersonalizedCategory: Boolean,
        dynamicCategoryLayoutMap: Map<String, List<String>>,
    ): String? {
        if (dynamicCategoryLayoutMap.keys.contains(categoryIdentifier)) return categoryIdentifier
        val categoryLevel = categoryIdentifier.count { it == '|' } + 1
        return when (categoryLevel) {
            1 -> getC1RankingKey(categoryIdentifier, isPersonalizedCategory)
            2 -> getC2RankingKey(categoryIdentifier, isPersonalizedCategory)
            3 -> getC3RankingKey(categoryIdentifier, isPersonalizedCategory)
            else -> null
        }
    }

    private fun getC1RankingKey(
        navigationPath: String,
        isPersonalizedCategory: Boolean,
    ): String {
        return if (isPersonalizedCategory) {
            C1_DEFAULT_PERSONALIZED
        } else {
            getC1RankingKeyForGeneralized(navigationPath)
        }
    }

    private fun getC1RankingKeyForGeneralized(navigationPath: String): String {
        return when (navigationPath) {
            in NAM_RETAILER_STORIES_C1_PATH_IDENTIFIERS -> C1_NAM_RETAILER_STORIES_FEATURED_COLLECTIONS
            else -> C1_DEFAULT
        }
    }

    private fun getC2RankingKey(
        navigationPath: String,
        isPersonalizedCategory: Boolean,
    ): String {
        return if (isPersonalizedCategory) {
            C2_DEFAULT_PERSONALIZED
        } else {
            getC2RankingKeyForGeneralized(navigationPath)
        }
    }

    private fun getC2RankingKeyForGeneralized(categoryIdentifier: String): String {
        val c1Path = categoryIdentifier.split('|').first()
        return when {
            ECO_FRIENDLY_PRODUCTS in categoryIdentifier -> C2_ECO_FRIENDLY
            FOOD_BEVERAGE_C1_PATH_IDENTIFIERS.contains(c1Path) -> C2_FOOD_DRINK_SPECIFIC
            ALL_APPAREL_C1_CATEGORY_PATH_IDENTIFIERS.contains(c1Path) -> C2_APPAREL_SPECIFIC
            else -> C2_DEFAULT
        }
    }

    private fun getC3RankingKey(
        categoryIdentifier: String,
        isPersonalizedCategory: Boolean,
    ): String {
        return if (isPersonalizedCategory) {
            C3_DEFAULT_PERSONALIZED
        } else {
            getC3RankingKeyForGeneralized(categoryIdentifier)
        }
    }

    private fun getC3RankingKeyForGeneralized(categoryIdentifier: String): String {
        val c1Path = categoryIdentifier.split('|').first()
        return when {
            ECO_FRIENDLY_PRODUCTS in categoryIdentifier -> C3_ECO_FRIENDLY
            (ALL_APPAREL_C1_CATEGORY_PATH_IDENTIFIERS + KIDS_BABY_PATH_IDENTIFIER).contains(c1Path) -> C3_APPAREL_SPECIFIC
            else -> C3_DEFAULT
        }
    }
}

private fun Component.isImageBanner(): Boolean {
    return bannerComponent?.style?.variant == BannerVariant.IMAGE_BANNER
}

private fun Component.isHeroBanner(): Boolean =
    bannerComponent != null && loggingData?.componentType == LayoutElement.Type.MULTI_IMAGE_TITLE_BANNER.name

/**
 * Config resolved by [CategoryPageLayoutCompiler.resolveFilterablePaginatedSectionConfig] to pass into
 * the `filterablePaginatedSection` DSL builder.
 */
private data class FpsSectionConfig(
    val style: SectionStyle,
    val filterBarConfiguration: FilterablePaginatedSection.FilterBarConfiguration?,
    val interPageSpacing: ResponsiveSpacing?,
    // DEPRECATED: kept only so older clients that still read these fields off the placeholder
    // section (instead of driving `/filtered-components` pagination themselves) keep working; see
    // BaseSDUIPageComposer.createFilterablePaginatedSection's identical fields.
    val getSDUIFilteredComponents: GetSDUIFilteredComponentsRequest,
    val getSDUINavigationTreeRequest: GetSDUINavigationTreeRequest?,
)
