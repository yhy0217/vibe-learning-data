package com.faire.layout_compiler

/**
 * Enum representing the platform for layout components.
 * This maps LayoutElement.Platform for non-deprecated values.
 * WEB_DESKTOP and WEB_MOBILE are not use in BE so they are mapped to WEB.
 * Used during migration from LayoutElement to newer systems.
 */
enum class ComponentPlatform {
    PLATFORM_UNKNOWN,
    WEB,
    APP,
}
