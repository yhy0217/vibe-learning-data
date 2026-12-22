package com.faire.layout_compiler.page_template

import com.faire.layout.ResponsiveValue
import com.faire.proto.data.FilterablePaginatedSection
import com.faire.proto.data.GetSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSDUINavigationTreeRequest
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SectionStyle
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize

sealed interface TemplateSection {

    data class Flow(
        val componentGroups: List<FlowComponentGroup>,
        val isRequiredForInteractivity: Boolean,
        val style: SectionStyle = SectionStyle(),
        val rowSpacing: ResponsiveValue<Spacing>? = null,
        val columnSpacing: ResponsiveValue<Spacing>? = null,
        val numComponentsRequiredForInteractivity: Int? = null,
    ) : TemplateSection

    data class Stack(
        val componentGroups: List<StackComponentGroup>,
        val isRequiredForInteractivity: Boolean,
        val style: SectionStyle?,
        val rowSpacing: ResponsiveValue<Spacing>,
        val numComponentsRequiredForInteractivity: Int? = null,
    ) : TemplateSection

    data class ColumnList(
        val responsiveColumns: ResponsiveValue<List<Column>>,
        val componentSpacing: ResponsiveValue<Spacing>,
        val columnSpacing: ResponsiveValue<Spacing>,
        val isRequiredForInteractivity: Boolean,
        val style: SectionStyle = SectionStyle(),
        val numComponentsRequiredForInteractivity: Int? = null,
    ) : TemplateSection {
        data class Column(val sources: List<ColumnComponentGroup>)
    }

    data class FilterablePaginated(
        val isRequiredForInteractivity: Boolean,
        val style: SectionStyle = SectionStyle(),
        val filterBarConfiguration: FilterablePaginatedSection.FilterBarConfiguration? =
            FilterablePaginatedSection.FilterBarConfiguration(),
        val interPageSpacing: ResponsiveSpacing? = null,
        val pageFetchMode: FilterablePaginatedSection.PageFetchMode? = null,
        val numRowsRequiredForInteractivityByViewport: Map<WebClientSize, Int> = mapOf(),
        // DEPRECATED: only for callers whose clients still read these off the placeholder section
        // instead of driving `/filtered-components` pagination themselves.
        val getSDUIFilteredComponents: GetSDUIFilteredComponentsRequest? = null,
        val getSDUINavigationTreeRequest: GetSDUINavigationTreeRequest? = null,
    ) : TemplateSection
}

data class ColumnComponentGroup(
    val source: RecommenderSource.Source,
    val maxComponents: Int = Int.MAX_VALUE,
)

fun columns(vararg column: TemplateSection.ColumnList.Column): List<TemplateSection.ColumnList.Column> = column.toList()

fun column(block: ColumnBuilder.() -> Unit): TemplateSection.ColumnList.Column =
    ColumnBuilder().apply(block).build()
