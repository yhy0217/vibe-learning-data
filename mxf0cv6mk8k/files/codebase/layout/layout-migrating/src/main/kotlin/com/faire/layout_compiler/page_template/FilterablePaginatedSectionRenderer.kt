package com.faire.layout_compiler.page_template

import com.faire.layout.SDUISectionFactory
import com.faire.proto.data.Section

internal fun renderFilterablePaginatedSection(
    section: TemplateSection.FilterablePaginated,
    sectionPosition: Int,
): Section = SDUISectionFactory.createFilterablePaginatedSection(
    sectionPosition = sectionPosition,
    isRequiredForInteractivity = section.isRequiredForInteractivity,
    style = section.style,
    filterBarConfiguration = section.filterBarConfiguration,
    interPageSpacing = section.interPageSpacing,
    pageFetchMode = section.pageFetchMode,
    numRowsRequiredForInteractivityByViewport = section.numRowsRequiredForInteractivityByViewport,
    getSDUIFilteredComponents = section.getSDUIFilteredComponents,
    getSDUINavigationTreeRequest = section.getSDUINavigationTreeRequest,
)
