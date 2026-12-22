package com.faire.layout_compiler.page_template

import com.faire.layout.ResponsiveValue
import com.faire.layout_compiler.ComponentRecommender
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSDUINavigationTreeRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize
import kotlin.reflect.KClass

// ---------------------------------------------------------------------------
// Builders
// ---------------------------------------------------------------------------

class ComponentGroupBuilder(private val source: RecommenderSource.Source) {
    private var displayConfig: ResponsiveValue<ComponentGroupDisplayConfig>? = null

    fun responsive(
        mobileAndAbove: ComponentGroupDisplayConfig,
        tabletAndAbove: ComponentGroupDisplayConfig,
        desktopAndAbove: ComponentGroupDisplayConfig,
        xLargeAndAbove: ComponentGroupDisplayConfig,
    ): ResponsiveValue<ComponentGroupDisplayConfig> {
        val config = ResponsiveValue.responsive(
            mobileAndAbove = mobileAndAbove,
            tabletAndAbove = tabletAndAbove,
            desktopAndAbove = desktopAndAbove,
            xLargeAndAbove = xLargeAndAbove,
        )
        displayConfig = config
        return config
    }

    internal fun build(): FlowComponentGroup {
        val config = checkNotNull(displayConfig) {
            "componentGroup must call responsive(...) to configure display settings"
        }
        return FlowComponentGroup(source = source, responsive = config)
    }
}

class FlowSectionBuilder {
    private val groups = mutableListOf<FlowComponentGroup>()
    var rowSpacing: ResponsiveValue<Spacing>? = null
    var columnSpacing: ResponsiveValue<Spacing>? = null
    var numComponentsRequiredForInteractivity: Int? = null

    fun componentGroup(
        source: RecommenderSource.Source,
        block: ComponentGroupBuilder.() -> Unit,
    ) {
        val builder = ComponentGroupBuilder(source)
        builder.block()
        groups.add(builder.build())
    }

    internal fun build(
        isRequiredForInteractivity: Boolean,
        style: SectionStyle,
    ): TemplateSection.Flow {
        require(groups.isNotEmpty()) { "flowSection must contain at least one componentGroup" }
        return TemplateSection.Flow(
            componentGroups = groups.toList(),
            isRequiredForInteractivity = isRequiredForInteractivity,
            style = style,
            rowSpacing = rowSpacing,
            columnSpacing = columnSpacing,
            numComponentsRequiredForInteractivity = numComponentsRequiredForInteractivity,
        )
    }
}

class StackComponentGroupBuilder(private val source: RecommenderSource.Source) {
    private var maxComponentsConfig: ResponsiveValue<Int>? = null

    fun responsive(
        mobileAndAbove: Int,
        tabletAndAbove: Int,
        desktopAndAbove: Int,
        xLargeAndAbove: Int,
    ): ResponsiveValue<Int> {
        val config = ResponsiveValue.responsive(
            mobileAndAbove = mobileAndAbove,
            tabletAndAbove = tabletAndAbove,
            desktopAndAbove = desktopAndAbove,
            xLargeAndAbove = xLargeAndAbove,
        )
        maxComponentsConfig = config
        return config
    }

    internal fun build(): StackComponentGroup {
        val config = checkNotNull(maxComponentsConfig) {
            "componentGroup block must call responsive(...) to configure maxComponents"
        }
        return StackComponentGroup(source = source, maxComponents = config)
    }
}

class StackSectionBuilder {
    private val groups = mutableListOf<StackComponentGroup>()
    var numComponentsRequiredForInteractivity: Int? = null

    fun componentGroup(source: RecommenderSource.Source) {
        groups.add(StackComponentGroup(source = source, maxComponents = ResponsiveValue.uniform(Int.MAX_VALUE)))
    }

    fun componentGroup(
        source: RecommenderSource.Source,
        block: StackComponentGroupBuilder.() -> Unit,
    ) {
        val builder = StackComponentGroupBuilder(source)
        builder.block()
        groups.add(builder.build())
    }

    internal fun build(
        isRequiredForInteractivity: Boolean,
        style: SectionStyle?,
        rowSpacing: ResponsiveValue<Spacing>,
    ): TemplateSection.Stack {
        require(groups.isNotEmpty()) { "stackSection must call componentGroup(...)" }
        return TemplateSection.Stack(
            componentGroups = groups.toList(),
            isRequiredForInteractivity = isRequiredForInteractivity,
            style = style,
            rowSpacing = rowSpacing,
            numComponentsRequiredForInteractivity = numComponentsRequiredForInteractivity,
        )
    }
}

class ColumnBuilder {
    private val groups = mutableListOf<ColumnComponentGroup>()

    fun componentGroup(source: RecommenderSource.Source, maxComponents: Int = Int.MAX_VALUE) {
        groups.add(ColumnComponentGroup(source, maxComponents))
    }

    internal fun build(): TemplateSection.ColumnList.Column =
        TemplateSection.ColumnList.Column(sources = groups.toList())
}

class ColumnListSectionBuilder {
    var responsiveColumns: ResponsiveValue<List<TemplateSection.ColumnList.Column>>? = null
    var componentSpacing: ResponsiveValue<Spacing>? = null
    var columnSpacing: ResponsiveValue<Spacing>? = null
    var numComponentsRequiredForInteractivity: Int? = null

    internal fun build(isRequiredForInteractivity: Boolean, style: SectionStyle): TemplateSection.ColumnList {
        val resolvedColumns = checkNotNull(responsiveColumns) { "columnSection must set responsiveColumns" }
        val resolvedComponentSpacing = checkNotNull(componentSpacing) { "columnSection must set componentSpacing" }
        val resolvedColumnSpacing = checkNotNull(columnSpacing) { "columnSection must set columnSpacing" }
        return TemplateSection.ColumnList(
            responsiveColumns = resolvedColumns,
            componentSpacing = resolvedComponentSpacing,
            columnSpacing = resolvedColumnSpacing,
            isRequiredForInteractivity = isRequiredForInteractivity,
            style = style,
            numComponentsRequiredForInteractivity = numComponentsRequiredForInteractivity,
        )
    }
}

class TemplateBuilder(val config: RecommenderSource) {
    private val sections = mutableListOf<TemplateSection>()

    fun flowSection(
        isRequiredForInteractivity: Boolean,
        style: SectionStyle = SectionStyle(),
        block: FlowSectionBuilder.() -> Unit,
    ) {
        val builder = FlowSectionBuilder()
        builder.block()
        sections.add(builder.build(isRequiredForInteractivity, style))
    }

    fun stackSection(
        isRequiredForInteractivity: Boolean,
        style: SectionStyle?,
        rowSpacing: ResponsiveValue<Spacing>,
        block: StackSectionBuilder.() -> Unit,
    ) {
        val builder = StackSectionBuilder()
        builder.block()
        sections.add(builder.build(isRequiredForInteractivity, style, rowSpacing))
    }

    fun columnListSection(
        isRequiredForInteractivity: Boolean,
        style: SectionStyle = SectionStyle(),
        block: ColumnListSectionBuilder.() -> Unit,
    ) {
        val builder = ColumnListSectionBuilder()
        builder.block()
        sections.add(builder.build(isRequiredForInteractivity, style))
    }

    fun filterablePaginatedSection(
        isRequiredForInteractivity: Boolean,
        style: SectionStyle = SectionStyle(),
        filterBarConfiguration: FilterablePaginatedSection.FilterBarConfiguration? = FilterablePaginatedSection.FilterBarConfiguration(),
        interPageSpacing: ResponsiveSpacing? = null,
        pageFetchMode: FilterablePaginatedSection.PageFetchMode? = null,
        numRowsRequiredForInteractivityByViewport: Map<WebClientSize, Int> = mapOf(),
        // DEPRECATED: only for callers whose clients still read these off the placeholder section
        // instead of driving `/filtered-components` pagination themselves.
        getSDUIFilteredComponents: GetSDUIFilteredComponentsRequest? = null,
        getSDUINavigationTreeRequest: GetSDUINavigationTreeRequest? = null,
    ) {
        sections.add(
            TemplateSection.FilterablePaginated(
                isRequiredForInteractivity = isRequiredForInteractivity,
                style = style,
                filterBarConfiguration = filterBarConfiguration,
                interPageSpacing = interPageSpacing,
                pageFetchMode = pageFetchMode,
                numRowsRequiredForInteractivityByViewport = numRowsRequiredForInteractivityByViewport,
                getSDUIFilteredComponents = getSDUIFilteredComponents,
                getSDUINavigationTreeRequest = getSDUINavigationTreeRequest,
            ),
        )
    }

    internal fun build(): List<TemplateSection> = sections.toList()
}

// ---------------------------------------------------------------------------
// PageTemplate result
// ---------------------------------------------------------------------------

data class PageTemplate(
    val config: RecommenderSource,
    val sectionsBuilder: (SourceComponentMap) -> List<TemplateSection>,
) {
    /**
     * Orders recommender class names by where their source is first used across the template's
     * rendered sections. Sections gated on component data (e.g. skipped when a source is empty)
     * never render against [SourceComponentMap.empty], so their recommenders wouldn't be seen by
     * the walk below - any classes declared on [config] but not seen in a rendered section are
     * appended at the end instead of being silently dropped.
     */
    fun orderedRecommenderClassNames(recommenderByClassName: Map<String?, ComponentRecommender<*, *>>): List<String> {
        val orderedSources = LinkedHashSet<RecommenderSource.Source>()
        for (section in sectionsBuilder(SourceComponentMap.empty())) {
            section.collectSourcesInto(orderedSources)
        }

        val orderedClasses = LinkedHashSet<KClass<out ComponentRecommender<*, *>>>()
        for (source in orderedSources) {
            orderedClasses.addAll(source.recommenders)
        }
        for (source in config.sources) {
            orderedClasses.addAll(source.recommenders)
        }

        // recommenderByClassName can hold more than one key for the same recommender (e.g. an
        // identifier-based recommender with a class name override is also keyed by its own simple
        // name as an alias) - always resolve through getRecommenderClassName() so the returned name
        // is the same dispatch key elements are actually stamped and looked up with, regardless of
        // which map key happened to be used to find the instance.
        val nameByClass = recommenderByClassName.values.associateBy({ it::class }, { it.getRecommenderClassName() })
        return orderedClasses.mapNotNull { nameByClass[it] }
    }

    private fun TemplateSection.collectSourcesInto(sources: MutableSet<RecommenderSource.Source>) {
        when (this) {
            is TemplateSection.Flow -> for (group in componentGroups) sources.add(group.source)
            is TemplateSection.Stack -> for (group in componentGroups) sources.add(group.source)
            is TemplateSection.ColumnList -> {
                val responsiveColumnLists = listOf(
                    responsiveColumns.mobileAndAbove,
                    responsiveColumns.tabletAndAbove,
                    responsiveColumns.desktopAndAbove,
                    responsiveColumns.xLargeAndAbove,
                )
                for (columns in responsiveColumnLists) {
                    for (column in columns) {
                        for (group in column.sources) sources.add(group.source)
                    }
                }
            }
            is TemplateSection.FilterablePaginated -> Unit
        }
    }

    companion object {
        const val NUM_COMPONENTS_REQUIRED_FOR_INTERACTIVITY = 3
    }
}

// ---------------------------------------------------------------------------
// Top-level entry point
// ---------------------------------------------------------------------------

fun <C : RecommenderSource> pageTemplate(
    config: C,
    block: TemplateBuilder.(sources: C, components: SourceComponentMap) -> Unit,
): PageTemplate = PageTemplate(config) { components ->
    val builder = TemplateBuilder(config)
    builder.block(config, components)
    builder.build()
}

// ---------------------------------------------------------------------------
// Responsive helpers (complementing ResponsiveValue.responsive)
// ---------------------------------------------------------------------------

fun responsive(
    mobileAndAbove: Spacing,
    tabletAndAbove: Spacing,
    desktopAndAbove: Spacing,
    xLargeAndAbove: Spacing,
): ResponsiveValue<Spacing> = ResponsiveValue.responsive(
    mobileAndAbove = mobileAndAbove,
    tabletAndAbove = tabletAndAbove,
    desktopAndAbove = desktopAndAbove,
    xLargeAndAbove = xLargeAndAbove,
)

fun responsive(
    mobileAndAbove: List<TemplateSection.ColumnList.Column>,
    tabletAndAbove: List<TemplateSection.ColumnList.Column>? = null,
    desktopAndAbove: List<TemplateSection.ColumnList.Column>? = null,
    xLargeAndAbove: List<TemplateSection.ColumnList.Column>? = null,
): ResponsiveValue<List<TemplateSection.ColumnList.Column>> = ResponsiveValue.responsive(
    mobileAndAbove = mobileAndAbove,
    tabletAndAbove = tabletAndAbove ?: mobileAndAbove,
    desktopAndAbove = desktopAndAbove ?: tabletAndAbove ?: mobileAndAbove,
    xLargeAndAbove = xLargeAndAbove ?: desktopAndAbove ?: tabletAndAbove ?: mobileAndAbove,
)

fun responsive(
    mobileAndAbove: ComponentGroupDisplayConfig,
    tabletAndAbove: ComponentGroupDisplayConfig,
    desktopAndAbove: ComponentGroupDisplayConfig,
    xLargeAndAbove: ComponentGroupDisplayConfig,
): ResponsiveValue<ComponentGroupDisplayConfig> = ResponsiveValue.responsive(
    mobileAndAbove = mobileAndAbove,
    tabletAndAbove = tabletAndAbove,
    desktopAndAbove = desktopAndAbove,
    xLargeAndAbove = xLargeAndAbove,
)
