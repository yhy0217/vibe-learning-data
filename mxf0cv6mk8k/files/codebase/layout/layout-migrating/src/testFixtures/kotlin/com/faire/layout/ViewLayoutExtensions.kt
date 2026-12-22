package com.faire.layout

import com.faire.proto.data.Component
import com.faire.proto.data.FilterablePaginatedSection.FilterBarConfiguration.FilterBarMode
import com.faire.proto.data.Section
import com.faire.proto.data.ViewLayout

fun ViewLayout.getComponents(): List<Component> {
    return this.content.flatMap { it.columnSection?.components ?: listOf() } +
        this.content.flatMap { it.layoutSection?.components ?: listOf() }
}

fun ViewLayout.getComponentByName(
    componentName: String?,
): Component? = this.getComponentsByName(componentName).singleOrNull()

fun ViewLayout.getComponentsByName(
    componentName: String?,
): List<Component> {
    if (componentName.isNullOrBlank()) {
        return listOf()
    }
    return this.getComponents().filter { component ->
        component.loggingData?.componentName == componentName
    }
}

fun ViewLayout.getFilterBarMode(): FilterBarMode? =
    content.single { it.filterablePaginatedSection != null }.getFilterBarMode()

fun Section.getFilterBarMode(): FilterBarMode? =
    filterablePaginatedSection!!.filterBarConfiguration!!.filterBarMode
