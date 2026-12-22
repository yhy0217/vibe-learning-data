package com.faire.layout.server_driven_ui_page_composers

import com.faire.proto.data.Component
import com.faire.proto.data.Section
import com.faire.proto.data.ViewLayout

/**
 * Flat list of [Component]s attached to this [Section] for section types that declare inline components.
 *
 * [com.faire.proto.data.FilterablePaginatedSection] is intentionally omitted: it does not embed layout
 * components (tiles load via FPS).
 */
fun Section.directComponents(): List<Component> {
    return buildList {
        columnSection?.components?.let(::addAll)
        layoutSection?.components?.let(::addAll)
        rotatingSection?.components?.let(::addAll)
    }
}

/**
 * Returns a copy of this [Section] with [components] substituted into whichever section-type field
 * (`columnSection`/`layoutSection`/`rotatingSection`) is actually set — the inverse of [directComponents].
 */
fun Section.withComponents(components: List<Component>): Section {
    return when {
        columnSection != null -> copy(columnSection = columnSection?.copy(components = components))
        layoutSection != null -> copy(layoutSection = layoutSection?.copy(components = components))
        rotatingSection != null -> copy(rotatingSection = rotatingSection?.copy(components = components))
        else -> this
    }
}

/**
 * Flat list of all [Component]s rendered across every section of this [ViewLayout].
 */
fun ViewLayout.renderedComponents(): List<Component> =
    content.flatMap { it.directComponents() }
