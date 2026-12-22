package com.faire.layout.page_template

import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.FIVE_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.FOUR_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.ONE_COLUMN
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.SIX_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.THREE_COLUMNS
import com.faire.layout.LayoutSectionEnums.TwelveColumnGridRowVariants.TWO_COLUMNS
import com.faire.layout.page_template.PageTemplates.EmptyComponent
import com.faire.layout.page_template.PageTemplates.PageTemplate.RowTemplate
import com.faire.layout.page_template.PageTemplates.RowComponent.Type
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.COMPONENT_CLASS
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.IS_UNUSED
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.TEMPLATE_NAME
import com.faire.layout.page_template.metrics.SDUIComponentsRenderedMetric.Labels.VIEWPORT
import com.faire.layout.server_driven_ui_converters.getQualifiedType
import com.faire.layout.server_driven_ui_converters.supportsWebClientSize
import com.faire.proto.data.AlertBannerComponent
import com.faire.proto.data.BrandInformationComponent
import com.faire.proto.data.ButtonComponent
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.Component
import com.faire.proto.data.DividerComponent
import com.faire.proto.data.GridComponent
import com.faire.proto.data.HeaderComponent
import com.faire.proto.data.MessagingBannerComponent
import com.faire.proto.data.ResponsiveComponentLayoutConfig
import com.faire.proto.data.ResponsiveComponentLayoutConfigs
import com.faire.proto.data.SimpleActionBannerComponent
import com.faire.proto.data.SpacerComponent
import com.faire.proto.data.TileWrapperComponent
import com.faire.proto.data.WebClientSize

private val logger = Logger.getLogger(ProductArea.SDUI)

/**
 * Page templates for a product area.
 * Defines the default page template and custom page templates for specific page numbers.
 */
abstract class PageTemplates<T : Any> {
    /**
     * The static page size for all pages.
     * All template must have the same page size (only counting primary product/brand tiles)
     * to ensure existing dependencies on pages size are not broken.
     */
    abstract val pageSize: Int

    /**
     * The name of the template.
     *
     * Used for metrics and logging.
     */
    val templateName: String = this::class.simpleName.orEmpty()

    abstract val primaryPageComponentType: T

    /**
     * The default page template to render all pages that do not have a custom page template.
     */
    abstract val defaultPage: PageTemplate<T>

    abstract fun getEmptyPageTemplate(pageNumber: Int): PageTemplate<T>

    /**
     * The custom page templates for specific page numbers.
     * Sorted map to ensure that the custom pages are in order from lowest to highest page number.
     */
    open val customPages: Map<Int, PageTemplate<T>> = mapOf()

    /**
     * Get the page template for a specific page number.
     */
    fun getPageTemplate(pageNumber: Int): PageTemplate<T> {
        return customPages[pageNumber] ?: defaultPage
    }

    /**
     * Get the offset to the start item for a specific page number.
     * TODO(weichuc) This should compute the potential different page sizes from [customPages] when [pageSize] const is relaxed.
     */
    fun getPageOffset(pageNumber: Int): Int {
        return (pageNumber - 1) * pageSize
    }

    fun createPageTemplate(
        layoutTemplate: PageTemplate.LayoutTemplate,
        aboveFilterLayoutTemplate: PageTemplate.LayoutTemplate? = null,
        variant: PageTemplate.Variant = PageTemplate.Variant.DEFAULT,
        pageSize: Int = this.pageSize,
        pageSizeByViewport: Map<WebClientSize, Int>? = null,
        templateName: String = this.templateName,
        primaryPageComponentType: T = this.primaryPageComponentType,
    ): PageTemplate<T> {
        return PageTemplate(
            primaryPageComponentType = primaryPageComponentType,
            templateName = templateName,
            variant = variant,
            pageSize = pageSize,
            pageSizeByViewport = pageSizeByViewport,
            layoutTemplate = layoutTemplate,
            aboveFilterLayoutTemplate = aboveFilterLayoutTemplate,
        )
    }

    /**
     * Template for a single page.
     * Defines the rows and the components in each row.
     */
    data class PageTemplate<T : Any>(
        val variant: Variant = Variant.DEFAULT,
        val primaryPageComponentType: T,
        /**
         * The layout template for the components above the FPS filter bar.
         * This is optional and can be null. Primarily used by carousel and navigation components.
         */
        val aboveFilterLayoutTemplate: LayoutTemplate? = null,
        val pageSize: Int,
        /**
         * Per-viewport override of the expected primary-component count, for templates whose rows
         * deliberately vary by breakpoint. Falls back to [pageSize] when a viewport is absent.
         */
        val pageSizeByViewport: Map<WebClientSize, Int>? = null,
        /**
         * The main FPS layout template for displaying the primary product/brand tiles.
         */
        val layoutTemplate: LayoutTemplate,
        /**
         * The name of the template.
         *
         * Used for metrics and logging.
         */
        val templateName: String,
    ) {
        val validatedPrimaryPageComponentType: Type = getComponentType(primaryPageComponentType)
            ?: error("Invalid primary page component type: $primaryPageComponentType")

        init {
            layoutTemplate.validatePageSize()
            if (variant != Variant.MOBILE_APP_NON_FIRST_PAGE_EMPTY_TEMPLATE) {
                layoutTemplate.validatePageHasContent()
            }
        }

        /**
         * Get the SDUI page layout config given the page components.
         *
         * Side effect: records [SDUIComponentsRenderedMetric] and logs unused components for both the
         * above-filter and main layouts, via [getLayoutConfig].
         */
        fun getFPSLayoutConfig(
            aboveFilterBarLayoutComponents: List<Component>?,
            components: List<Component>,
        ): PageLayoutConfig {
            return PageLayoutConfig(
                aboveFilterLayoutConfig = aboveFilterLayoutTemplate?.let { template ->
                    getLayoutConfig(aboveFilterBarLayoutComponents ?: listOf(), template)
                },
                layoutConfig = getLayoutConfig(components, layoutTemplate),
            )
        }

        /**
         * Lay out [components] against [template] and record usage for this single response.
         *
         * Side effect: increments [SDUIComponentsRenderedMetric] per viewport and logs an error for each
         * component in [components] that no viewport in [template] references. Use this when the
         * response is complete on its own; for a streamed page, use [computeLayoutConfig] per event and
         * then [recordComponentUsage] once over the joined events.
         */
        fun getLayoutConfig(
            components: List<Component>,
            template: LayoutTemplate,
        ): ResponsiveComponentLayoutConfigs {
            val layoutConfigs = computeLayoutConfig(
                components = components,
                template = template,
            )
            recordComponentUsage(
                components = components,
                layoutsByViewport = listOfNotNull(
                    template.mobileAndAbove?.let { WebClientSize.MOBILE to layoutConfigs.mobileAndAbove },
                    template.tabletAndAbove?.let { WebClientSize.TABLET to layoutConfigs.tabletAndAbove },
                    template.desktopAndAbove?.let { WebClientSize.DESKTOP to layoutConfigs.desktopAndAbove },
                    template.xLargeAndAbove?.let { WebClientSize.XLARGE_DESKTOP to layoutConfigs.xLargeAndAbove },
                ),
            )
            return layoutConfigs
        }

        /**
         * Lay out [components] against [template] with no side effects.
         *
         * Does not record [SDUIComponentsRenderedMetric] or log unused components. Intended for streamed
         * pages where one event's layout may reference components shipped in an earlier event
         * ([priorComponents]); call [recordComponentUsage] once over the joined events afterwards.
         */
        fun computeLayoutConfig(
            components: List<Component>,
            template: LayoutTemplate,
            priorComponents: List<Component> = listOf(),
        ): ResponsiveComponentLayoutConfigs {
            return getSDUIPageLayoutConfig(
                components = components,
                template = template,
                priorComponents = priorComponents,
            )
        }

        /**
         * Record usage for an already-computed layout.
         *
         * Side effect: increments [SDUIComponentsRenderedMetric] per viewport and logs an error for each
         * component in [components] that no viewport in [layoutConfigs] references. [layoutConfigs]
         * indices must be absolute into [components]; pass the concatenation of every streamed event's
         * components and per-viewport configs so a component referenced only by a later event is counted
         * as used. Viewports with no configs are treated as having no layout and are skipped.
         */
        fun recordComponentUsage(
            components: List<Component>,
            layoutConfigs: ResponsiveComponentLayoutConfigs,
        ) {
            recordComponentUsage(
                components = components,
                layoutsByViewport = listOfNotNull(
                    layoutConfigs.mobileAndAbove.takeUnless { it.isEmpty() }?.let { WebClientSize.MOBILE to it },
                    layoutConfigs.tabletAndAbove.takeUnless { it.isEmpty() }?.let { WebClientSize.TABLET to it },
                    layoutConfigs.desktopAndAbove.takeUnless { it.isEmpty() }?.let { WebClientSize.DESKTOP to it },
                    layoutConfigs.xLargeAndAbove.takeUnless { it.isEmpty() }?.let { WebClientSize.XLARGE_DESKTOP to it },
                ),
            )
        }

        private fun getSDUIPageLayoutConfig(
            components: List<Component>,
            template: LayoutTemplate,
            priorComponents: List<Component> = listOf(),
        ): ResponsiveComponentLayoutConfigs {
            val indexedComponents = priorComponents + components
            val componentIndexOffset = priorComponents.size
            val mobileAndAbove = getLayoutForViewport(
                viewPort = WebClientSize.MOBILE,
                rows = template.mobileAndAbove,
                components = indexedComponents,
                componentIndexOffset = componentIndexOffset,
            )
            val tabletAndAbove = getLayoutForViewport(
                viewPort = WebClientSize.TABLET,
                rows = template.tabletAndAbove,
                components = indexedComponents,
                componentIndexOffset = componentIndexOffset,
            )
            val desktopAndAbove = getLayoutForViewport(
                viewPort = WebClientSize.DESKTOP,
                rows = template.desktopAndAbove,
                components = indexedComponents,
                componentIndexOffset = componentIndexOffset,
            )
            val xLargeAndAbove = getLayoutForViewport(
                viewPort = WebClientSize.XLARGE_DESKTOP,
                rows = template.xLargeAndAbove,
                components = indexedComponents,
                componentIndexOffset = componentIndexOffset,
            )
            return ResponsiveComponentLayoutConfigs(
                mobileAndAbove = mobileAndAbove,
                tabletAndAbove = tabletAndAbove,
                desktopAndAbove = desktopAndAbove,
                xLargeAndAbove = xLargeAndAbove,
            )
        }

        private fun getLayoutForViewport(
            viewPort: WebClientSize,
            rows: List<RowTemplate>?,
            components: List<Component>,
            componentIndexOffset: Int = 0,
        ): List<ResponsiveComponentLayoutConfig> {
            if (rows == null) return listOf()
            return getLayoutForRows(
                viewPort = viewPort,
                rows = rows,
                components = components,
                componentIndexOffset = componentIndexOffset,
            )
        }

        private fun recordComponentUsage(
            components: List<Component>,
            layoutsByViewport: List<Pair<WebClientSize, List<ResponsiveComponentLayoutConfig>>>,
        ) {
            val usedIndicesByViewport = layoutsByViewport.associate { (viewport, layout) ->
                viewport to layout.mapToSet { it.componentIndex }
            }

            for ((viewport, usedComponentIndices) in usedIndicesByViewport) {
                for ((index, component) in components.withIndex()) {
                    if (!component.supportsWebClientSize(viewport)) continue
                    SDUIComponentsRenderedMetric.increment(
                        VIEWPORT withValue viewport,
                        TEMPLATE_NAME withValue templateName,
                        COMPONENT_CLASS withValue component.getQualifiedType(),
                        IS_UNUSED withValue (index !in usedComponentIndices),
                    )
                }
            }

            logUnusedComponents(
                components = components,
                usedIndicesByViewport = usedIndicesByViewport,
            )
        }

        private fun logUnusedComponents(
            components: List<Component>,
            usedIndicesByViewport: Map<WebClientSize, Set<Int?>>,
        ) {
            val referencedComponentIndices = usedIndicesByViewport.values.asSequence()
                .flatten()
                .filterNotNull()
                .toSet()
            val overflowExemptByViewport = usedIndicesByViewport.mapValues { (viewport, usedComponentIndices) ->
                exemptsOverflowPrimaryComponents(viewport, components, usedComponentIndices)
            }

            for ((index, component) in components.withIndex()) {
                if (index in referencedComponentIndices) continue

                val targetedViewports = usedIndicesByViewport.keys.filter { viewport ->
                    component.supportsWebClientSize(viewport)
                }
                if (targetedViewports.isEmpty()) continue
                if (isPrimaryComponent(component) && targetedViewports.all { overflowExemptByViewport.getValue(it) }) {
                    continue
                }

                logger.error(
                    "Component unused in SDUI Layout",
                    metadata = mapOf(
                        "template_name" to templateName,
                        "component_name" to (component.loggingData?.componentName ?: ""),
                        "component_instance_identifier" to (component.loggingData?.componentInstanceIdentifier ?: ""),
                        "component_class" to component.getQualifiedType(),
                    ),
                )
            }
        }

        /**
         * True when this viewport filled every primary slot [pageSizeByViewport] caps it to, so leftover
         * primary components are surplus. An unfilled slot means one failed to match, which is an error.
         */
        internal fun exemptsOverflowPrimaryComponents(
            viewport: WebClientSize,
            components: List<Component>,
            usedComponentIndices: Set<Int?>,
        ): Boolean {
            val primarySlotCount = pageSizeByViewport?.get(viewport) ?: return false
            if (primarySlotCount >= pageSize) return false

            val filledPrimarySlots = usedComponentIndices.count { index ->
                index != null && isPrimaryComponent(components.getOrNull(index))
            }
            return filledPrimarySlots == primarySlotCount
        }

        private fun isPrimaryComponent(component: Component?): Boolean =
            component != null && validatedPrimaryPageComponentType.extractFrom(component) != null

        private fun getLayoutForRows(
            viewPort: WebClientSize,
            rows: List<RowTemplate>,
            components: List<Component>,
            componentIndexOffset: Int = 0,
        ): List<ResponsiveComponentLayoutConfig> {
            val responsiveLayout = mutableListOf<ResponsiveComponentLayoutConfig>()

            val expectedComponents = rows.flatMap { it.components }
            val expectedComponentsWidth = rows.flatMap { row -> row.rowVariant.columnWidths.map { it.width } }

            val nonPrimarySlots = expectedComponents.filterNot { it.isPrimary }

            val componentIndexes = mutableMapOf<Any, Int>()
            for ((index, expectedComponent) in expectedComponents.withIndex()) {
                val isPrimarySlot = expectedComponent.isPrimarySlot(validatedPrimaryPageComponentType)
                val startingIndex = componentIndexes[expectedComponent]?.let { it + 1 }
                    ?: if (isPrimarySlot) componentIndexOffset else 0
                val componentIndex = findIndexOfFirstComponentOfTypeAfterIndex(
                    viewPort = viewPort,
                    components = components,
                    componentType = expectedComponent.getType(),
                    matchesComponentName = expectedComponent::matchesComponentName,
                    isExcluded = { component ->
                        isPrimarySlot && nonPrimarySlots.any { it.matches(component) }
                    },
                    startIndex = startingIndex,
                ) ?: continue // Skip to the next when component not found. Try to build the page using best effort.

                componentIndexes[expectedComponent] = componentIndex
                responsiveLayout.add(
                    ResponsiveComponentLayoutConfig(
                        componentWidth = expectedComponentsWidth[index],
                        componentIndex = componentIndex,
                    ),
                )
            }
            return responsiveLayout
        }

        private fun findIndexOfFirstComponentOfTypeAfterIndex(
            viewPort: WebClientSize,
            components: List<Component>,
            componentType: RowComponent.Type?,
            matchesComponentName: (String?) -> Boolean,
            isExcluded: (Component) -> Boolean,
            startIndex: Int,
        ): Int? {
            for (i in startIndex until components.size) {
                val component = components[i]
                if (!component.supportsWebClientSize(viewPort)) {
                    // Skip components that are not visible in the viewport.
                    continue
                }
                if (isExcluded(component)) {
                    continue
                }
                val target = componentType?.extractFrom(component)
                if (target != null && matchesComponentName(component.loggingData?.componentName)) {
                    return i
                }
            }
            return null
        }

        private fun LayoutTemplate.validatePageSize() {
            mobileAndAbove?.validatePageSize(WebClientSize.MOBILE)
            tabletAndAbove?.validatePageSize(WebClientSize.TABLET)
            desktopAndAbove?.validatePageSize(WebClientSize.DESKTOP)
            xLargeAndAbove?.validatePageSize(WebClientSize.XLARGE_DESKTOP)
        }

        private fun List<RowTemplate>.validatePageSize(viewPort: WebClientSize) {
            val expectedPageSize = pageSizeByViewport?.get(viewPort) ?: pageSize
            require(
                sumOf { it.countPrimaryPageComponentType(validatedPrimaryPageComponentType) } == expectedPageSize,
            ) {
                val componentTypes = this.map { it.components.map { it.getType() } }
                "The sum of the columns in all rows must be same as the page size, $expectedPageSize: $componentTypes"
            }
        }

        data class PageLayoutConfig(
            val aboveFilterLayoutConfig: ResponsiveComponentLayoutConfigs?,
            val layoutConfig: ResponsiveComponentLayoutConfigs,
        )

        data class LayoutTemplate(
            val mobileAndAbove: List<RowTemplate>?,
            val tabletAndAbove: List<RowTemplate>?,
            val desktopAndAbove: List<RowTemplate>?,
            val xLargeAndAbove: List<RowTemplate>?,
        )

        private fun LayoutTemplate.validatePageHasContent() {
            require(
                !mobileAndAbove.isNullOrEmpty()
                    || !tabletAndAbove.isNullOrEmpty()
                    || !desktopAndAbove.isNullOrEmpty()
                    || !xLargeAndAbove.isNullOrEmpty(),
            ) { "Layout template cannot be empty" }
        }

        data class RowTemplate(
            val rowVariant: TwelveColumnGridRowVariants,
            val components: List<RowComponent>,
        ) {
            init {
                require(rowVariant.columnWidths.size == components.size) {
                    "The number of columns in the row must match the number of components in the row"
                }
            }
        }

        enum class Variant {
            DEFAULT, // Default variant for the page template.
            MOBILE_APP_NON_FIRST_PAGE_EMPTY_TEMPLATE,
        }
    }

    data class RowComponent(
        // Component type
        val component: Any,
        // optional component name prefix.
        // Used to distinguish between components of the same type.
        val componentNamePrefix: String? = null,
        // optional set of acceptable component name prefixes, matched as an OR.
        // Used when a slot should accept any of several distinct component identities
        // (e.g. interchangeable carousels whose relative order is decided per-request).
        // Takes precedence over [componentNamePrefix] when set.
        val componentNamePrefixes: Set<String>? = null,
        val isPrimary: Boolean = true,
    ) {
        fun getType(): Type? {
            return getComponentType(this.component)
        }

        fun isPrimarySlot(primaryPageComponentType: Type): Boolean {
            return isPrimary && getType() == primaryPageComponentType
        }

        fun matches(candidate: Component): Boolean {
            return getType()?.extractFrom(candidate) != null &&
                matchesComponentName(candidate.loggingData?.componentName)
        }

        fun matchesComponentName(componentName: String?): Boolean {
            val prefixes = componentNamePrefixes ?: listOfNotNull(componentNamePrefix)
            return prefixes.isEmpty() || prefixes.any { componentName?.startsWith(it) == true }
        }

        enum class Type(
            /**
             * Extracts the specific component from a generic [Component] object.
             */
            private val extractor: (Component) -> Any?,
        ) {
            ALERT_BANNER({ it.alertBannerComponent }),
            BRAND_INFORMATION({ it.brandInformationComponent ?: it.brandDetailsComponent }),
            BUTTON({ it.buttonComponent }),
            CAROUSEL({ it.carouselComponent }),
            DIVIDER({ it.dividerComponent }),
            GRID({ it.gridComponent }),
            HEADER({ it.headerComponent ?: it.headerCommunityComponent }),
            MESSAGING_BANNER({ it.messagingBannerComponent }),
            SIMPLE_ACTION_BANNER({ it.simpleActionBannerComponent }),
            SPACER({ it.spacerComponent }),
            TILE_WRAPPER({ it.tileWrapperComponent }),
            /**
             * A special empty component used as a placeholder in a row.
             * Purely used on backend to indicate that there is no component in this position, but still pass the row size validation.
             */
            EMPTY({ null }),
            ;

            fun extractFrom(component: Component): Any? = extractor(component)
        }
    }

    /**
     * An empty component used as a placeholder in a row.
     * Purely used on backend to indicate that there is no component in this position, but still pass the row size validation.
     */
    data object EmptyComponent

    companion object {
        const val ASSIGNMENT_SPACER_PREFIX = "assignment_spacer"

        val emptyPageMessageRow = RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(
                RowComponent(HeaderComponent),
            ),
        )
        val sixColumnRow = RowTemplate(
            rowVariant = SIX_COLUMNS,
            components = listOf(
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
            ),
        )
        val fiveColumnRow = RowTemplate(
            rowVariant = FIVE_COLUMNS,
            components = listOf(
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
            ),
        )
        val fourColumnRow = RowTemplate(
            rowVariant = FOUR_COLUMNS,
            components = listOf(
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
            ),
        )
        val threeColumnRow = RowTemplate(
            rowVariant = THREE_COLUMNS,
            components = listOf(
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
            ),
        )
        val twoColumnRow = RowTemplate(
            rowVariant = TWO_COLUMNS,
            components = listOf(
                RowComponent(TileWrapperComponent),
                RowComponent(TileWrapperComponent),
            ),
        )
        val oneColumnRow = RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(
                RowComponent(TileWrapperComponent),
            ),
        )
        val alertBannerRow = RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(
                RowComponent(component = AlertBannerComponent),
            ),
        )
        val messagingBannerRow = RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(
                RowComponent(component = MessagingBannerComponent),
            ),
        )
        val assignmentRecordingSpacer = RowTemplate(
            rowVariant = ONE_COLUMN,
            components = listOf(
                RowComponent(component = SpacerComponent, componentNamePrefix = ASSIGNMENT_SPACER_PREFIX),
            ),
        )
    }
}

internal fun RowTemplate.countPrimaryPageComponentType(primaryPageComponentType: Type): Int {
    return components.count { it.isPrimarySlot(primaryPageComponentType) }
}

private fun getComponentType(component: Any): Type? {
    return when (component) {
        AlertBannerComponent -> Type.ALERT_BANNER
        BrandInformationComponent -> Type.BRAND_INFORMATION
        ButtonComponent -> Type.BUTTON
        CarouselComponent -> Type.CAROUSEL
        DividerComponent -> Type.DIVIDER
        GridComponent -> Type.GRID
        HeaderComponent -> Type.HEADER
        MessagingBannerComponent -> Type.MESSAGING_BANNER
        SimpleActionBannerComponent -> Type.SIMPLE_ACTION_BANNER
        SpacerComponent -> Type.SPACER
        TileWrapperComponent -> Type.TILE_WRAPPER
        EmptyComponent -> Type.EMPTY
        else -> {
            logger.error("Unknown component type: $component")
            null
        }
    }
}
