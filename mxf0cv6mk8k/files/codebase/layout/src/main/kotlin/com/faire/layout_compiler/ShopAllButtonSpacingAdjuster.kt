package com.faire.layout_compiler

import com.faire.app.AppHeaders
import com.faire.common.mapToSet
import com.faire.layout.OnClickEventNames.SHOP_ALL_BUTTON
import com.faire.proto.data.Component
import com.faire.proto.data.Component.ComponentStyle
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.WebClientSize

private const val WEB_PLATFORM_ID = "web"

internal object ShopAllButtonSpacingAdjuster {
    private val MINI_SHOP_SHOP_ALL_BUTTON_COMPONENT_NAMES: Set<String> =
        setOf(WEB_PLATFORM_ID, AppHeaders.APP_OS_IOS, AppHeaders.APP_OS_ANDROID)
            .mapToSet { platformId -> "$platformId$SHOP_ALL_BUTTON" }

    fun styleOverrides(
        components: List<Component>,
        styleAt: (Int) -> ComponentStyle,
    ): Map<Int, ComponentStyle> {
        val buttonIndex = components.indexOfFirst {
            it.loggingData?.componentName in MINI_SHOP_SHOP_ALL_BUTTON_COMPONENT_NAMES
        }
        if (buttonIndex == -1 || buttonIndex == components.lastIndex) return mapOf()

        val mobileOnly = components[buttonIndex].viewports == listOf(WebClientSize.MOBILE)

        return mapOf(
            buttonIndex to styleAt(buttonIndex).copy(bottomSpacing = Spacing.XL),
            buttonIndex + 1 to collapseTopSpacing(styleAt(buttonIndex + 1), mobileOnly),
        )
    }

    private fun collapseTopSpacing(style: ComponentStyle, mobileOnly: Boolean): ComponentStyle {
        if (!mobileOnly) {
            return style.copy(topSpacing = Spacing.SPACING_NONE, responsiveTopSpacing = null)
        }

        val existing = style.responsiveTopSpacing
        val preservedTabletAndAbove = existing?.tabletAndAbove ?: existing?.mobileAndAbove ?: style.topSpacing
        return style.copy(
            topSpacing = null,
            responsiveTopSpacing = (existing ?: ResponsiveSpacing()).copy(
                mobileAndAbove = Spacing.SPACING_NONE,
                tabletAndAbove = preservedTabletAndAbove,
            ),
        )
    }
}
