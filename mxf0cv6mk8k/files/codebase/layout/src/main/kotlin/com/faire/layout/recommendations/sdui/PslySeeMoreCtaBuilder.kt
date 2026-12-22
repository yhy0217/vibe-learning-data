package com.faire.layout.recommendations.sdui

import com.faire.common.UrlFactory
import com.faire.layout.seeMorePageUrl
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIButtonComponentFactory
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.SeeMoreRecommenderType
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val SHOP_ALL_KEY = "layout.server_driven_ui.shop_all"
private const val CAROUSEL_BUTTON_CONTENT_DESCRIPTION = "CAROUSEL_CTA_BUTTON"

@Singleton
internal class PslySeeMoreCtaBuilder @Inject internal constructor(
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val navigationResolver: SDUINavigationLinkResolver,
) {
    data class Cta(
        val text: String,
        val link: String,
    )

    fun build(
        title: String,
        isMobileApp: Boolean,
        seeMoreRecommenderType: SeeMoreRecommenderType = SeeMoreRecommenderType.POPULAR_WITH_STORES_LIKE_YOURS,
    ): Cta {
        val seeMoreUrl = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).seeMorePageUrl(
            seeMoreRecommenderType = seeMoreRecommenderType,
            isMobileApp = isMobileApp,
            pageTitle = title,
        )
        return Cta(text = stringTranslator.get(SHOP_ALL_KEY), link = seeMoreUrl.toString())
    }

    fun buildButton(cta: Cta, isMobile: Boolean): SDUIButton? {
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val resolvedLink = if (cta.link.startsWith("/")) {
            navigationResolver.resolveLink(urlFactory.ctaLinkedPage(cta.link))
        } else {
            urlFactory.tryParseAbsoluteUrl(cta.link)?.let { navigationResolver.resolveLink(it) } ?: cta.link
        }
        return SDUIButtonComponentFactory.buildButton(
            style = SDUIButtonComponentFactory.StyleSpec(variant = ButtonUIElement.ButtonVariant.TERTIARY),
            label = if (isMobile) "" else cta.text,
            icon = if (isMobile) FaireIcon(type = FaireIcon.Type.ARROW) else null,
            onClick = listOf(Action(navigate = NavigateAction(link = resolvedLink))),
            contentDescription = CAROUSEL_BUTTON_CONTENT_DESCRIPTION,
            loggingData = ElementLoggingData(),
        ).button
    }
}
