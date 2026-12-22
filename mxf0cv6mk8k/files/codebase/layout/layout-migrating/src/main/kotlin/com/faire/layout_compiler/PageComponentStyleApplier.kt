package com.faire.layout_compiler

import com.faire.layout.server_driven_ui_page_composers.directComponents
import com.faire.layout.server_driven_ui_page_composers.withComponents
import com.faire.proto.data.Section
import com.faire.proto.data.ViewLayout

/**
 * Applies [LayoutCompiler.componentStyleAdjustments] to every component rendered by the
 * page-template path, in place of the per-page section rewriting each compiler previously had to do
 * by hand.
 *
 * The lambda is invoked once per section, with that section's own components — so a returned map
 * entry's index is always "position within this section," never a running count across the whole
 * page. Pages with more than one styleable section (e.g. BrowseLandingPage's top-nav/main/bottom
 * sections) just get the lambda invoked once per section; none of today's compilers need a rule that
 * spans section boundaries, so this costs nothing in practice.
 */
object PageComponentStyleApplier {
    fun apply(viewLayout: ViewLayout, compiler: LayoutCompiler<*>): ViewLayout {
        return viewLayout.copy(content = viewLayout.content.map { section -> styleSection(section, compiler) })
    }

    private fun styleSection(section: Section, compiler: LayoutCompiler<*>): Section {
        val components = section.directComponents()
        if (components.isEmpty()) return section

        val adjustments = compiler.componentStyleAdjustments(components)
        if (adjustments.isEmpty()) return section

        val styled = components.mapIndexed { i, component ->
            if (adjustments.containsKey(i)) component.copy(style = adjustments.getValue(i)) else component
        }
        return section.withComponents(styled)
    }
}
