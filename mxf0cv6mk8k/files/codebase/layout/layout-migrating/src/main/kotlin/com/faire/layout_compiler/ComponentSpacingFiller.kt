package com.faire.layout_compiler

import com.faire.proto.data.Component
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing

/**
 * Fills a component's top/bottom spacing with the page default, mirroring
 * [BaseSDUIPageComposer]'s legacy `applySpacingToComponents` behavior:
 * - Legacy `LayoutElement`s and spacers get flat NONE spacing (they already get
 *   spacing from their client-side container), regardless of any spacing already set.
 * - Any other component that already has a spacing field set is left untouched.
 * - Otherwise the page default is applied as responsive spacing, the same on app and web.
 */
object ComponentSpacingFiller {
    fun fillIfUnset(
        component: Component,
        default: ResponsiveSpacing,
    ): Component.ComponentStyle {
        val style = component.toComponentStyle()

        if (component.layoutElement != null || component.spacerComponent != null) {
            return style.copy(
                responsiveTopSpacing = null,
                responsiveBottomSpacing = null,
                topSpacing = Spacing.SPACING_NONE,
                bottomSpacing = Spacing.SPACING_NONE,
            )
        }

        val hasSpacing = style.topSpacing != null || style.bottomSpacing != null ||
            style.responsiveTopSpacing != null || style.responsiveBottomSpacing != null
        if (hasSpacing) return style

        return style.copy(responsiveTopSpacing = default, responsiveBottomSpacing = default)
    }
}
