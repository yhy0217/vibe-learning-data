package com.faire.layout_compiler

import com.faire.category.CategoryTree
import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.CoreLayoutSetting.LAYOUT_SECTION_RESPONSIVE_LAYOUTS
import com.faire.layout.LayoutElementOrSduiComponent
import com.faire.layout.SDUISectionFactory
import com.faire.layout.generateLayoutID
import com.faire.layout.server_driven_ui_converters.getLayoutElementType
import com.faire.product_tiles.ProductTileSetting
import com.faire.proto.data.ColumnSection
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.FilterablePaginatedSection.FilterBarConfiguration
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSDUINavigationTreeRequest
import com.faire.proto.data.LayoutElement.Type.NO_OP_LAYOUT_ELEMENT
import com.faire.proto.data.LayoutSection
import com.faire.proto.data.PageIdentifier
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.ResponsiveFloats
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Section
import com.faire.proto.data.SectionLoggingData
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayout
import com.faire.proto.data.ViewLoggingData
import com.faire.proto.data.WebClientSize
import com.faire.settings.Settings
import com.squareup.wire.Message
import jakarta.inject.Inject

private const val COLUMN_SECTION_NUM_OF_COMPONENTS_FOR_INTERACTIVITY = 3
private val logger = Logger.getLogger(ProductArea.SDUI)

/**
 * Base composer class for any page partially or fully backed by SDUI.
 */
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
abstract class BaseSDUIPageComposer<T : Message<T, *>> {
    @Inject
    lateinit var sessionDataProvider: SessionDataProvider

    @Inject
    lateinit var retailerTokenProvider: ActionScopedOptional<RetailerToken>

    @Inject
    protected lateinit var requestInformationProvider: ActionScopedOptional<RequestInformation>

    @Inject
    protected lateinit var settings: Settings

    @Inject
    protected lateinit var layoutElementConverter: LayoutElementConverter

    abstract fun getDisplayPageType(): DisplayPageType

    abstract fun getViewInstanceIdentifier(request: T?): String?

    abstract fun getContainerIdentifier(request: T?): String?

    // Support content for SDUI layout API. This method will be used in layout consolidation which
    // layout elements can be passed in as a parameter.
    open fun getSections(
        request: T?,
        requestId: String,
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
    ): List<Section> {
        return listOfNotNull(
            createSection(
                layoutElementOrSduiComponents = layoutElementOrSduiComponents,
                sectionIndex = 0,
                requestId = requestId,
                request = request,
            ),
        )
    }

    fun getComponents(
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
        requestId: String,
        componentLoggingData: List<ComponentLoggingData> = listOf(),
        request: T? = null,
    ): List<Component> {
        val convertedComponents = layoutElementConverter.getConvertedComponents(
            layoutElementOrSduiComponents,
            requestId,
        )

        // Sync component positions with the request
        val componentsWithPositionOverrides = overrideComponentLoggingData(
            components = convertedComponents,
            overrideData = componentLoggingData,
        )

        val styledComponents = applyPageComponentStyling(componentsWithPositionOverrides)

        return applySpacingToComponents(styledComponents, request)
    }

    open fun applyPageComponentStyling(components: List<Component>): List<Component> {
        return components
    }

    fun applyComponentStyling(components: List<Component>, request: T? = null): List<Component> {
        val styledComponents = applyPageComponentStyling(components)
        return applySpacingToComponents(styledComponents, request)
    }

    open fun getFilterBarLoggingData(requestId: String): ComponentLoggingData? = null

    fun getSDUIPage(
        request: T?,
        requestId: String,
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
        numberOfComponentsRequiredForInteractivity: Int = DEFAULT_NUM_COMPONENTS_REQUIRED_FOR_INTERACT,
    ): ViewLayout {
        val sections = getSections(request, requestId, layoutElementOrSduiComponents)
        if (sections.isEmpty()) {
            return ViewLayout()
        }

        return ViewLayout(
            id = generateLayoutID(),
            loggingData = ViewLoggingData(
                viewDisplayPage = getDisplayPageType(),
                requestId = requestId,
                viewInstanceIdentifier = getViewInstanceIdentifier(request),
                containerIdentifier = getContainerIdentifier(request),
            ),
            content = sections.mapIndexed { index, section ->
                section.copy(
                    loggingData = section.loggingData?.copy(sectionPosition = index + 1),
                )
            },
            numberOfComponentsRequiredForInteractivity = numberOfComponentsRequiredForInteractivity,
        )
    }

    @Suppress("DEPRECATION")
    fun createFilterablePaginatedSection(
        navigationPath: String?,
        filterKeys: List<String>,
        markIsRequiredForInteractivity: Boolean = false,
        pageSize: Long,
        contentWidth: ContentWidth?,
        requestId: String,
        navigationTree: CategoryTree,
        filterBarMode: FilterBarConfiguration.FilterBarMode?,
    ): Section? {
        if (navigationPath == null) {
            return null
        }

        val sessionData = sessionDataProvider.get()
        val retailerToken = sessionData?.retailerToken ?: return null

        val requestInfo = requestInformationProvider.getIfInScope()
        val isApp = requestInfo?.isMobileApp == true
        val isProductBasedPage = navigationTree.findCategoryByPathIdentifier(navigationPath)?.isProductBased == true

        val isGridImmersionEnabled = RetailerSessionData.fromSessionData(sessionData)?.let { retailerSessionData ->
            settings.get(retailerSessionData, ProductTileSetting.MOBILE_PRODUCT_TILE_GRID_IMMERSION_251103)
        } ?: false

        val responsiveHorizontalSpacing = if (isApp) {
            if (isGridImmersionEnabled && isProductBasedPage) {
                ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE)
            } else {
                ResponsiveSpacing(mobileAndAbove = Spacing.R)
            }
        } else {
            null
        }

        val filterBarConfiguration = FilterBarConfiguration(
            loggingData = getFilterBarLoggingData(requestId),
            filterBarMode = filterBarMode,
        )

        return Section(
            id = generateLayoutID(),
            loggingData = SectionLoggingData(
                sectionType = FilterablePaginatedSection::class.java.simpleName,
            ),
            isRequiredForInteractivity = markIsRequiredForInteractivity,
            style = SectionStyle(
                contentWidth = contentWidth,
                responsiveHorizontalPadding = responsiveHorizontalSpacing,
            ),
            filterablePaginatedSection = FilterablePaginatedSection(
                // DEPRECATED: getSDUIFilteredComponents and PageIdentifier are deprecated.
                // Clients no longer read this field - they supply their own content fetchers per screen.
                // This is populated only for backward compatibility with older client versions.
                // See PageIdentifier proto documentation for migration details.
                getSDUIFilteredComponents = GetSDUIFilteredComponentsRequest(
                    pageIdentifier = PageIdentifier(categoryPage = PageIdentifier.CategoryPageIdentifier(navigationPath)),
                    filterKeys = filterKeys,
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
                filterBarConfiguration = filterBarConfiguration,
                interPageSpacing = if (isApp) {
                    ResponsiveSpacing(mobileAndAbove = Spacing.XS)
                } else {
                    null
                },
            ),
        )
    }

    fun createSection(
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
        sectionIndex: Int,
        requestId: String,
        sectionType: String = ColumnSection::class.java.simpleName,
        request: T? = null,
        contentWidth: ContentWidth? = null,
    ): Section? {
        if (layoutElementOrSduiComponents.isEmpty()) {
            return null
        }

        val isFirstSectionOnPage = sectionIndex == 0
        val components = getComponents(layoutElementOrSduiComponents, requestId, request = request)
        val isSectionRequiredForInteractivity = isSectionRequiredForInteractivity(sectionIndex, request)
        val sectionComponents = if (isFirstSectionOnPage) {
            markComponentsWithRequiredForInteractivity(components, isSectionRequiredForInteractivity)
        } else {
            components
        }
        val sectionStyle = contentWidth?.let {
            SectionStyle(
                contentWidth = contentWidth,
            )
        }

        if (sectionType == LayoutSection::class.java.simpleName) {
            return Section(
                id = generateLayoutID(),
                loggingData = SectionLoggingData(
                    sectionType = sectionType,
                    sectionPosition = sectionIndex + 1,
                ),
                isRequiredForInteractivity = isSectionRequiredForInteractivity,
                style = sectionStyle,
                layoutSection = LayoutSection(
                    layout = SDUISectionFactory.createFlowLayout(
                        // if there are no valid component widths for the section, return null
                        // better to return null than return a section with an unexpected layout, or throw an exception
                        componentWidths = getAndReduceLayoutSectionWidths(
                            layoutElementOrSduiComponents,
                            components.size,
                        ) ?: return null,
                    ),
                    components = sectionComponents,
                ),
            )
        }

        return SDUISectionFactory.createLayoutSection(
            components = sectionComponents,
            layout = SDUISectionFactory.createStackLayout(
                rowSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.SPACING_NONE),
            ),
            sectionPosition = sectionIndex + 1,
            isRequiredForInteractivity = isSectionRequiredForInteractivity,
            style = sectionStyle,
        )
    }

    open fun isSectionRequiredForInteractivity(sectionIndex: Int, request: T? = null): Boolean {
        return isFirstSectionOnPage(sectionIndex)
    }

    private fun overrideComponentLoggingData(
        components: List<Component>,
        overrideData: List<ComponentLoggingData>,
    ): List<Component> {
        if (overrideData.isEmpty()) return components
        return components.map { component ->
            val expectedLoggingData = overrideData.singleOrNull { loggingOverrideData ->
                loggingOverrideData.componentName == component.loggingData!!.componentName &&
                    loggingOverrideData.componentInstanceIdentifier == component.loggingData!!.componentInstanceIdentifier
            }
            component.copy(
                loggingData = expectedLoggingData ?: component.loggingData,
            )
        }
    }

    private fun isFirstSectionOnPage(sectionIndex: Int): Boolean = sectionIndex == 0

    private fun markComponentsWithRequiredForInteractivity(
        components: List<Component>,
        isSectionRequiredForInteractivity: Boolean,
    ): List<Component> {
        if (!isSectionRequiredForInteractivity) return components.map { it.copy(isRequiredForInteractivity = false) }

        val allWebClientSizes = WebClientSize.entries.filter { it != WebClientSize.WEB_CLIENT_SIZE_UNKNOWN }

        val mutableComponents = components.toMutableList()
        val numMarkedRequired: MutableMap<WebClientSize?, Int> = allWebClientSizes.associateWith { 0 }.toMutableMap()
        var numMarkedRequiredForAnyViewport = 0

        for (index in mutableComponents.indices) {
            val component = mutableComponents[index]
            val componentViewports = component.viewports.ifEmpty { allWebClientSizes }
            // TODO(philipbao): Refine the `isRequiredForInteractivity` design to be a responsive property to accomodate more
            val shouldMarkAsRequired = (
                numMarkedRequiredForAnyViewport < COLUMN_SECTION_NUM_OF_COMPONENTS_FOR_INTERACTIVITY
                    || componentViewports.any { viewport ->
                        numMarkedRequired.getValue(viewport) < COLUMN_SECTION_NUM_OF_COMPONENTS_FOR_INTERACTIVITY
                    }
                )
            if (shouldMarkAsRequired) {
                mutableComponents[index] = component.copy(isRequiredForInteractivity = true)
                if (
                    component.spacerComponent == null &&
                    component.dividerComponent == null &&
                    component.layoutElement?.type != NO_OP_LAYOUT_ELEMENT
                ) {
                    numMarkedRequiredForAnyViewport += 1
                    for (componentViewport in componentViewports) {
                        numMarkedRequired[componentViewport] = numMarkedRequired.getValue(componentViewport) + 1
                    }
                }
            }
        }
        return mutableComponents
    }

    fun getRetailerToken(): Token<RETAILER>? = retailerTokenProvider.getIfInScope()?.token

    private fun applySpacingToComponents(
        components: List<Component>,
        request: T?,
    ): List<Component> {
        val isApp = requestInformationProvider.getIfInScope()?.isMobileApp == true
        val maxViewportComponentIndex = WebClientSize.entries.associateWith { -1 }.toMutableMap()
        val viewportComponentIndex = WebClientSize.entries.associateWith { -1 }.toMutableMap()

        for (component in components) {
            val applicableViewports = component.viewports.ifEmpty { WebClientSize.entries }
            for (viewport in applicableViewports) {
                maxViewportComponentIndex[viewport] = maxViewportComponentIndex.getValue(viewport) + 1
            }
        }

        val componentsWithDefaultSpacing = components.map { component ->
            val applicableViewports = component.viewports.ifEmpty { WebClientSize.entries }
            for (viewport in applicableViewports) {
                viewportComponentIndex[viewport] = viewportComponentIndex.getValue(viewport) + 1
            }
            val componentStyle = component.style ?: Component.ComponentStyle()

            if (component.layoutElement != null || component.spacerComponent != null) {
                return@map component.copy(
                    style = componentStyle.copy(
                        responsiveTopSpacing = null,
                        responsiveBottomSpacing = null,
                        topSpacing = Spacing.SPACING_NONE,
                        bottomSpacing = Spacing.SPACING_NONE,
                    ),
                )
            }

            // Ignore components already have spacing assigned.
            if (
                componentStyle.topSpacing != null
                || componentStyle.bottomSpacing != null
                || componentStyle.responsiveTopSpacing != null
                || componentStyle.responsiveBottomSpacing != null
            ) {
                return@map component
            }

            val defaultSpacing = getDefaultSpacingForPage()

            component.copy(
                style = if (isApp) {
                    componentStyle.copy(
                        topSpacing = defaultSpacing.mobileAndAbove,
                        bottomSpacing = defaultSpacing.mobileAndAbove,
                    )
                } else {
                    componentStyle.copy(
                        responsiveTopSpacing = defaultSpacing,
                        responsiveBottomSpacing = defaultSpacing,
                        topSpacing = null,
                        bottomSpacing = null,
                    )
                },
            )
        }

        return maybeAdjustSpacingForPage(componentsWithDefaultSpacing, request)
    }

    open fun getDefaultSpacingForPage(): ResponsiveSpacing {
        return ResponsiveSpacing(
            mobileAndAbove = Spacing.R,
            tabletAndAbove = Spacing.L,
        )
    }

    open fun maybeAdjustSpacingForPage(componentsWithDefaultSpacing: List<Component>, request: T?): List<Component> {
        return componentsWithDefaultSpacing
    }

    private fun getAndReduceLayoutSectionWidths(
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
        numComponents: Int,
    ): ResponsiveFloats? {
        return getLayoutSectionWidths(
            layoutElementOrSduiComponents = layoutElementOrSduiComponents,
            numComponents = numComponents,
        )
    }

    private fun getLayoutSectionWidths(
        layoutElementOrSduiComponents: List<LayoutElementOrSduiComponent>,
        numComponents: Int,
    ): ResponsiveFloats? {
        val layoutElementTypes = layoutElementOrSduiComponents.map {
            it.layoutElement?.type ?: it.sduiComponent?.getLayoutElementType()
        }

        val sectionWidth = settings.get(LAYOUT_SECTION_RESPONSIVE_LAYOUTS)[layoutElementTypes]

        if (sectionWidth == null) {
            logger.warn("No responsive widths found for layout element types $layoutElementTypes")
            return null
        }

        return ResponsiveFloats(
            mobileAndAbove = sectionWidth.mobileAndAbove
                .flatMap { it.columnWidths.map { widthEnum -> widthEnum.width } }
                .take(numComponents),
            tabletAndAbove = sectionWidth.tabletAndAbove
                .flatMap { it.columnWidths.map { widthEnum -> widthEnum.width } }
                .take(numComponents),
            desktopAndAbove = sectionWidth.desktopAndAbove
                .flatMap { it.columnWidths.map { widthEnum -> widthEnum.width } }
                .take(numComponents),
        )
    }

    companion object {
        const val DEFAULT_NUM_COMPONENTS_REQUIRED_FOR_INTERACT = 3 // # component to kick start user's interact with
    }
}
