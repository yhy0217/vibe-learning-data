package com.faire.layout.server_driven_ui_page_composers

import com.faire.proto.data.Component
import com.faire.proto.data.Section
import com.faire.proto.data.WebClientSize

object HomepageAboveFoldComponentCounter {
    private val countedViewports = listOf(
        WebClientSize.MOBILE,
        WebClientSize.TABLET,
        WebClientSize.DESKTOP,
        WebClientSize.XLARGE_DESKTOP,
    )

    fun countNonSpacerComponentsByViewport(sections: List<Section>): Map<WebClientSize, Int> {
        return countNonSpacerComponentsByViewportFromComponents(sections.flatMap { it.directComponents() })
    }

    fun countNonSpacerComponentsByViewportFromComponents(components: List<Component>): Map<WebClientSize, Int> {
        val countByViewport = countedViewports.associateWith { 0 }.toMutableMap()

        for (component in components) {
            if (component.isSpacer()) continue

            val componentViewports = component.viewports.ifEmpty { countedViewports }
            for (viewport in componentViewports) {
                if (viewport in countedViewports) {
                    countByViewport[viewport] = countByViewport.getValue(viewport) + 1
                }
            }
        }

        return countByViewport
    }

    private fun Component.isSpacer(): Boolean = spacerComponent != null
}
