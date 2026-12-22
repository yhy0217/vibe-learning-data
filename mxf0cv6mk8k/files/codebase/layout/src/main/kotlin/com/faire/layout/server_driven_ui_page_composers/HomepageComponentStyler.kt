package com.faire.layout.server_driven_ui_page_composers

import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth

internal object HomepageComponentStyler {
    private const val GROW_WITH_FAIRE_BANNER_NAME_PREFIX = "homepage_grow_with_faire_banner"

    fun applyContentWidth(components: List<Component>, isMobileApp: Boolean): List<Component> {
        if (isMobileApp) return components

        return components.map { component ->
            val componentName by lazy { component.loggingData?.componentName }
            if (componentName?.startsWith(GROW_WITH_FAIRE_BANNER_NAME_PREFIX) == true) return@map component

            val style = component.style ?: Component.ComponentStyle()
            component.copy(style = style.copy(contentWidth = ContentWidth.DESKTOP_XLARGE))
        }
    }
}
