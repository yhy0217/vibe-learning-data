package com.faire.layout.recommendations.sdui

import com.faire.common.UrlFactory
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.NavigateAction
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CAROUSEL_BUTTON_CONTENT_DESCRIPTION = "CAROUSEL_CTA_BUTTON"

/**
 * Builds the carousel header CTA [ButtonElement] that
 * [com.faire.layout.server_driven_ui_converters.components.SDUICarouselComponentConverter] derives from a
 * `LayoutElement`'s `ctaText` / `ctaLink`, so modernized carousel recommenders pass an identical
 * `legacyCtaButton` to [RecommenderProductCarouselBuilder.buildProductCarousel].
 *
 * Mobile clients get an arrow-icon-only tertiary button; web gets the CTA text. A relative link is
 * resolved through [SDUINavigationLinkResolver] exactly as the legacy converter does.
 */
@Singleton
internal class RecommenderCarouselCtaButtonResolver @Inject internal constructor(
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val navigationResolver: SDUINavigationLinkResolver,
) {
    fun resolve(isMobile: Boolean, ctaText: String?, ctaLink: String?): ButtonElement? {
        if (!isMobile && ctaText.isNullOrBlank()) return null
        if (ctaLink.isNullOrBlank()) return null

        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val resolvedLink = if (ctaLink.startsWith("/")) {
            navigationResolver.resolveLink(urlFactory.ctaLinkedPage(ctaLink))
        } else {
            urlFactory.tryParseAbsoluteUrl(ctaLink)
                ?.let { navigationResolver.resolveLink(it) }
                ?: ctaLink
        }

        return ButtonElement(
            variant = ButtonElement.ButtonVariant.TERTIARY,
            contentDescription = CAROUSEL_BUTTON_CONTENT_DESCRIPTION,
            icon = if (isMobile) FaireIcon(type = FaireIcon.Type.ARROW) else null,
            text = if (isMobile) null else ctaText,
            onClick = listOf(Action(navigate = NavigateAction(link = resolvedLink))),
        )
    }
}
