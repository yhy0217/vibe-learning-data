package com.faire.layout.product_page

import com.faire.core.session.RetailerSessionData
import com.faire.layout.SduiCarouselSetting.SDUI_SLATE_CAROUSEL_261006
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.TextStyleType
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val LEGACY_STYLE = ProductPageGridSubtitleStyleResolver.Style(type = TextStyleType.PARAGRAPH, color = null)

@Singleton
internal class ProductPageGridSubtitleStyleResolver @Inject constructor(
    private val settings: Settings,
) {
    data class Style(
        val type: TextStyleType,
        val color: ColorTokenKey?,
    )

    fun resolve(context: LayoutCompilerContext): Style {
        val retailerSession = RetailerSessionData.fromSessionData(context.sessionData) ?: return LEGACY_STYLE
        if (!settings.get(retailerSession, SDUI_SLATE_CAROUSEL_261006)) return LEGACY_STYLE
        return Style(
            type = TextStyleType.LABEL,
            color = ColorTokenKey.CORE_TEXT_SECONDARY.takeIf { context.platform == LayoutElement.Platform.APP },
        )
    }
}
