package com.faire.layout_compiler.page_template

import com.faire.layout.SDUIViewLayoutFactory
import com.faire.proto.data.DisplayPageType
import com.faire.proto.data.Section
import com.faire.proto.data.ViewLayout

object TemplateSectionRenderer {

    fun render(
        sections: List<TemplateSection>,
        components: SourceComponentMap,
        displayPageType: DisplayPageType,
        viewInstanceIdentifier: String?,
        requestId: String,
        containerIdentifier: String? = null,
    ): ViewLayout {
        val consumers = ViewportConsumers(components)
        var nextPosition = 1
        val allSections = sections.mapNotNull { section ->
            val rendered = renderSection(section, consumers, nextPosition)
            if (rendered != null) nextPosition++
            rendered
        }
        return SDUIViewLayoutFactory.createViewLayout(
            sections = allSections,
            displayPageType = displayPageType,
            viewInstanceIdentifier = viewInstanceIdentifier,
            requestId = requestId,
            containerIdentifier = containerIdentifier,
        )
    }

    private fun renderSection(
        section: TemplateSection,
        consumers: ViewportConsumers,
        sectionPosition: Int,
    ): Section? = when (section) {
        is TemplateSection.Flow -> renderFlowSection(section, consumers, sectionPosition)
        is TemplateSection.Stack -> renderStackSection(section, consumers, sectionPosition)
        is TemplateSection.ColumnList -> renderColumnSection(section, consumers, sectionPosition)
        is TemplateSection.FilterablePaginated -> renderFilterablePaginatedSection(section, sectionPosition)
    }
}
