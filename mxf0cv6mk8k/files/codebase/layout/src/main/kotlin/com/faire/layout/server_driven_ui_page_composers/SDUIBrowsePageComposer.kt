package com.faire.layout.server_driven_ui_page_composers

import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationTreeService
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.tracing.trace
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.LayoutSetting
import com.faire.layout.LayoutSetting.DISABLE_SDUI_FPS_COMPONENTS_FOR_NAVIGATION_PATH_SUFFIX
import com.faire.layout.category_page.CatNavRedesignTreatmentSpacing
import com.faire.layout.category_page.CategoryPageGridHelper
import com.faire.layout.category_page.utils.BrowsePageTitleProvider
import com.faire.layout.category_page.utils.CategoryPageTitleHeaderFactory
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.generateLayoutID
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.layout_compiler.BaseSDUIPageComposer
import com.faire.proto.data.BannerVariant
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.Component.ComponentStyle
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayoutPlacement
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TITLE_COMPONENT_TYPE = "TITLE_COMPONENT"

/**
 * Composer for the SDUI layout of a category page when the user is logged in.
 */
@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class SDUIBrowsePageComposer @Inject internal constructor(
    private val browsePageTitleProvider: BrowsePageTitleProvider,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val navigationTreeService: NavigationTreeService,
    private val tracer: Tracer,
    private val pageTemplateSelector: PageTemplateSelector,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val categoryPageGridHelper: CategoryPageGridHelper,
    private val scrollAwayFilterBarModeResolver: ScrollAwayFilterBarModeResolver,
) : BaseSDUIPageComposer<CategoryPageLayoutRequest>() {
    override fun getDisplayPageType(): DisplayPageType = DisplayPageType.CATEGORY_PAGE

    override fun getViewInstanceIdentifier(request: CategoryPageLayoutRequest?): String? = request?.pathIdentifier

    override fun getContainerIdentifier(request: CategoryPageLayoutRequest?): String? = null

    // When
    // 1. request.viewLayoutPlacement == TOP, return only top section including title component (/api/v3/layout/browse)
    // 2. request.viewLayoutPlacement == FPS, return only FPS (/api/v3/layout/browse)
    // 3. else return both (/api/v3/layout/browse and /api/v2/layout/browse both can have this case)
    override fun getSections(
        request: CategoryPageLayoutRequest?,
        requestId: String,
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
    ): List<Section> {
        if (request == null) return listOf()
        // if the suffix matches the navigation path, we should disable the FPS components
        val navigationTree = navigationTreeService.getTree()
        val navigationPath = navigationTree.findNavigationPath(request.pathIdentifier!!)
        val requestInformation = actionScopedRequestInformation.getIfInScope()
        val isWeb = requestInformation?.isWeb == true
        val filterablePaginatedSection = getFilterablePaginatedSection(
            normalizedRequest = request,
            isWeb = isWeb,
            navigationPath = navigationPath,
            requestId = requestId,
            navigationTree = navigationTree,
            requestInformation = requestInformation,
        )
        val isApp = requestInformation?.isMobileApp == true

        val titleSDUIComponent = if (isApp || request.viewLayoutPlacement == ViewLayoutPlacement.FPS) {
            null
        } else {
            LayoutElementOrSduiComponent(
                sduiComponent = createTitleComponent(
                    navigationPath = request.pathIdentifier!!,
                    filterKeys = request.filterKeys,
                    layoutElementOrSduiComponents = layoutElementOrSduiComponents,
                    navigationTree = navigationTree,
                ),
            )
        }

        val topSection = createSection(
            layoutElementOrSduiComponents = listOfNotNull(titleSDUIComponent) + layoutElementOrSduiComponents,
            sectionIndex = 0,
            requestId = requestId,
            request = request,
            contentWidth = categoryPageGridHelper.getTopSectionContentWidth(isWeb),
        )

        return listOfNotNull(
            topSection,
            filterablePaginatedSection,
        )
    }

    override fun applyPageComponentStyling(components: List<Component>): List<Component> {
        return components.map { component ->
            val style = component.style ?: ComponentStyle()
            val componentName by lazy { component.loggingData?.componentName }
            if (component.bannerComponent != null
                || component.splitImageBannerComponent != null
                || (
                    component.carouselComponent != null
                        && componentName?.startsWith("browse_recommended_brands_recommender") != true
                        && componentName?.startsWith("browse_recently_viewed_recommender") != true
                    )
            ) {
                component.copy(style = style.copy(contentWidth = ContentWidth.DESKTOP_XLARGE))
            } else {
                component.copy(style = style.copy(contentWidth = ContentWidth.DESKTOP_LARGE))
            }
        }
    }

    override fun maybeAdjustSpacingForPage(
        componentsWithDefaultSpacing: List<Component>,
        request: CategoryPageLayoutRequest?,
    ): List<Component> {
        val componentsWithAdjustedSpacing = componentsWithDefaultSpacing.toMutableList()

        val firstVariant = componentsWithDefaultSpacing.firstOrNull()?.bannerComponent?.style?.variant
        // Remove padding specifically for image banners on browse pages
        if (firstVariant == BannerVariant.IMAGE_BANNER) {
            val topImageBanner = componentsWithDefaultSpacing[0]
            val alsoRemoveBottomPadding = componentsWithDefaultSpacing.size == 1

            componentsWithAdjustedSpacing[0] = topImageBanner.copy(
                style = topImageBanner.style?.copy(
                    topSpacing = Spacing.SPACING_NONE,
                    responsiveTopSpacing = null,
                    bottomSpacing = if (alsoRemoveBottomPadding) {
                        Spacing.SPACING_NONE
                    } else {
                        topImageBanner.style?.bottomSpacing
                    },
                    responsiveBottomSpacing = if (alsoRemoveBottomPadding) {
                        null
                    } else {
                        topImageBanner.style?.responsiveBottomSpacing
                    },
                ),
            )
        }

        // Remove bottom padding specifically for header right above product grid
        val lastComponent = componentsWithDefaultSpacing.lastOrNull()
        if (
            (lastComponent?.headerComponent != null || lastComponent?.headerCommunityComponent != null) &&
            lastComponent.style?.backgroundColor == null
        ) {
            componentsWithAdjustedSpacing[componentsWithAdjustedSpacing.lastIndex] = lastComponent.copy(
                style = lastComponent.style?.copy(
                    bottomSpacing = Spacing.SPACING_NONE,
                    responsiveBottomSpacing = null,
                ),
            )
        }

        return componentsWithAdjustedSpacing.map { component ->
            val style = component.style ?: return@map component
            val flushedStyle = CatNavRedesignTreatmentSpacing.adjustStyleForTreatment(
                component = component,
                style = style,
                categoryPathIdentifier = request?.pathIdentifier,
                navigationTree = { navigationTreeService.getTree() },
                requestInformation = { actionScopedRequestInformation.getIfInScope() },
                isInTreatment = ::isInCatNavRedesignTreatment,
            )
            if (flushedStyle == style) component else component.copy(style = flushedStyle)
        }
    }

    private fun isInCatNavRedesignTreatment(): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get()) ?: return false
        return settings.get(retailerSessionData, CATNAV_REDESIGN_XP_261120)
    }

    override fun isSectionRequiredForInteractivity(sectionIndex: Int, request: CategoryPageLayoutRequest?): Boolean =
        false

    private fun createTitleComponent(
        navigationPath: String,
        filterKeys: List<String>,
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
        navigationTree: CategoryTree,
    ): Component? {
        val pageTitleSection = browsePageTitleProvider.getPageTitleSection(
            pathIdentifier = navigationPath,
            filterKeys = filterKeys,
            layoutElementOrSduiComponents = layoutElementOrSduiComponents,
            navigationTree = navigationTree,
            retailerToken = getRetailerToken(),
        ) ?: return null

        val topSpacingComponentStyle = ComponentStyle(
            responsiveTopSpacing = ResponsiveSpacing(
                mobileAndAbove = Spacing.R,
                tabletAndAbove = Spacing.L,
            ),
            contentWidth = ContentWidth.DESKTOP_XLARGE,
        )

        val useHeaderCommunityComponent =
            headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(sessionDataProvider.get())

        return Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentType = TITLE_COMPONENT_TYPE,
            ),
            isRequiredForInteractivity = false,
            style = topSpacingComponentStyle,
            headerComponent = if (useHeaderCommunityComponent) {
                null
            } else {
                CategoryPageTitleHeaderFactory.buildHeaderComponent(pageTitleSection)
            },
            headerCommunityComponent = if (useHeaderCommunityComponent) {
                CategoryPageTitleHeaderFactory.buildHeaderCommunityComponent(pageTitleSection)
            } else {
                null
            },
        )
    }

    private fun getFilterablePaginatedSection(
        normalizedRequest: CategoryPageLayoutRequest,
        isWeb: Boolean,
        navigationPath: String?,
        requestId: String,
        navigationTree: CategoryTree,
        requestInformation: RequestInformation?,
    ): Section? {
        if (normalizedRequest.viewLayoutPlacement == ViewLayoutPlacement.TOP || navigationPath == null) return null

        val retailerToken = getRetailerToken()
        // if the suffix matches the navigation path, we should disable the FPS components
        if (retailerToken != null) {
            settings.get(retailerToken, DISABLE_SDUI_FPS_COMPONENTS_FOR_NAVIGATION_PATH_SUFFIX).map {
                if (navigationPath.endsWith(it)) return null
            }
        }

        val retailerUserSession by lazy {
            val userSession = sessionDataProvider.get()
            RetailerSessionData.fromSessionData(userSession)
        }

        val pageTemplate = pageTemplateSelector.getTemplate(
            // Current assumption is that page size is static, so we can always use the page size of first page.
            // The request must specific target page number if we want to support dynamic page size.
            pageNumber = 1,
            categoryPathIdentifier = normalizedRequest.pathIdentifier!!,
            navigationTree = navigationTree,
            requestInformation = requestInformation,
        ).template

        val section = createFilterablePaginatedSection(
            navigationPath = navigationPath,
            filterKeys = normalizedRequest.filterKeys,
            markIsRequiredForInteractivity = true,
            pageSize = if (isWeb) {
                pageTemplate.pageSize.toLong()
            } else {
                settings.get(retailerUserSession ?: return null, LayoutSetting.SDUI_APP_FPS_PAGE_SIZE)
            },
            contentWidth = categoryPageGridHelper.getFpsSectionContentWidth(
                isWeb = isWeb,
                categoryPathIdentifier = normalizedRequest.pathIdentifier,
            ),
            requestId = requestId,
            navigationTree = navigationTree,
            filterBarMode = scrollAwayFilterBarModeResolver.resolveForCategoryPage(
                sessionData = sessionDataProvider.get(),
                categoryPathIdentifier = normalizedRequest.pathIdentifier,
            ),
        ) ?: return null

        return categoryPageGridHelper.getFpsSectionTopPadding(requestInformation, normalizedRequest.pathIdentifier)
            ?.let { topPadding -> section.copy(style = section.style?.copy(responsiveTopPadding = topPadding)) }
            ?: section
    }

    override fun getFilterBarLoggingData(requestId: String): ComponentLoggingData {
        return trackFilteredComponentsExecutionTime("getFilterBarLoggingData") {
            categoryPageGridHelper.getFilterBarLoggingData(requestId)
        }
    }

    private fun <T> trackFilteredComponentsExecutionTime(taskName: String, block: () -> T): T {
        val pageComposerName = SDUIBrowsePageComposer::class.java.simpleName
        return SDUIPageComposerExecutionDurationMetric.trackExecutionTime(
            labels = listOf(
                SDUIPageComposerExecutionDurationMetric.Labels.TASK_NAME withValue "getFilteredComponents.$taskName",
                SDUIPageComposerExecutionDurationMetric.Labels.PAGE_COMPOSER_NAME withValue pageComposerName,
            ),
        ) {
            tracer.trace("SDUIPageComposer.$taskName") {
                block()
            }
        }
    }
}
