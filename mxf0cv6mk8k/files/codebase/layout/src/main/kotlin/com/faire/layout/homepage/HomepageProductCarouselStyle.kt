package com.faire.layout.homepage

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.recommendations.sdui.RecommenderProductCarouselBuilder
import com.faire.layout.server_driven_ui_converters.utils.SDUIButtonComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUICarouselComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.CarouselStyle.LoopBehavior
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.SDUIButton

/**
 * The look shared by every logged-in homepage product carousel. Pass a [Cta]'s label as
 * `slateActionFallbackLabel` too: Slate reads the label from there.
 */
@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal object HomepageProductCarouselStyle {
    private const val CTA_CONTENT_DESCRIPTION = "CAROUSEL_CTA_BUTTON"

    val CAROUSEL_STYLE: SDUICarouselComponentFactory.StyleSpec =
        RecommenderProductCarouselBuilder.STANDARD_PRODUCT_CAROUSEL_STYLE.copy(loopBehavior = LoopBehavior.NO_LOOP)

    fun containerStyle(isMobileApp: Boolean): SDUIComponentContainerFactory.ComponentContainerStyleSpec =
        RecommenderProductCarouselBuilder.defaultContainerStyle(isMobileApp)

    /** [link] is sent unchanged; resolve it first if the app needs a deep link. */
    data class Cta(val label: String, val link: String) {
        fun button(isMobileApp: Boolean): SDUIButton? = SDUIButtonComponentFactory.buildButton(
            style = SDUIButtonComponentFactory.StyleSpec(variant = ButtonUIElement.ButtonVariant.TERTIARY),
            label = if (isMobileApp) "" else label,
            icon = if (isMobileApp) FaireIcon(type = FaireIcon.Type.ARROW) else null,
            onClick = listOf(Action(navigate = NavigateAction(link = link))),
            contentDescription = CTA_CONTENT_DESCRIPTION,
            loggingData = ElementLoggingData(),
        ).button
    }
}
