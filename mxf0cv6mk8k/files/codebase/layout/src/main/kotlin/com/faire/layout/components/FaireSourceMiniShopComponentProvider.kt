package com.faire.layout.components

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.UrlFactory
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.components.FaireSourceMiniShopSource.BRAND_PAGE
import com.faire.layout.components.FaireSourceMiniShopSource.PRODUCT_PAGE
import com.faire.layout.generateLayoutID
import com.faire.layout.server_driven_ui_converters.components.buildHeaderComponentWithSDUIText
import com.faire.layout.server_driven_ui_converters.utils.SDUIButtonFactory
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides SDUI header component for the Faire Source mini shop.
 * Can be used on multiple pages (product page, brand page, etc.) by parameterizing event names.
 */
@Singleton
internal class FaireSourceMiniShopComponentProvider @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
    private val moneyFormatter: MoneyFormatter,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
) {
    fun getHeaderComponent(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>?,
        brandName: String,
        requestId: String,
        source: FaireSourceMiniShopSource,
        isMobileApp: Boolean,
        responsiveHorizontalSpacing: ResponsiveSpacing = DEFAULT_HORIZONTAL_SPACING,
    ): Component {
        val parts = getHeaderParts(
            brandToken = brandToken,
            productToken = productToken,
            brandName = brandName,
            requestId = requestId,
            source = source,
            isMobileApp = isMobileApp,
        )
        val faireSourceHeader = buildHeaderComponentWithSDUIText(
            title = parts.title,
            subtitle = parts.subtitle,
            tagline = null,
        ).copy(
            suffixCtaElement = SDUIButtonFactory.createSDUIButton(
                variant = ButtonUIElement.ButtonVariant.PLAIN,
                label = parts.subtitleCta,
                onClick = listOf(parts.subtitleCtaAction),
                contentDescription = parts.subtitleCta,
                loggingData = ElementLoggingData(),
                size = ButtonUIElement.ButtonSize.SMALL,
            ),
            buttonList = listOf(parts.shopAllButton),
            buttonListElement = listOf(SDUIButtonFactory.convertButtonElementToSDUIButton(parts.shopAllButton)),
        )

        return Component(
            id = generateLayoutID(),
            loggingData = ComponentLoggingData(
                componentName = "${actionScopedRequestInformation.getOrThrow().platformId}_${source.value}_faire_source_mini_shop_header",
                requestId = requestId,
            ),
            onView = listOf(parts.headerViewAction),
            isRequiredForInteractivity = false,
            headerComponent = faireSourceHeader,
            style = Component.ComponentStyle(
                responsiveHorizontalSpacing = responsiveHorizontalSpacing,
            ),
        )
    }

    fun getCarouselHeader(
        brandToken: Token<BRAND>,
        brandName: String,
        requestId: String,
        source: FaireSourceMiniShopSource,
        isMobileApp: Boolean,
    ): FaireSourceMiniShopCarouselHeader {
        val parts = getHeaderParts(
            brandToken = brandToken,
            productToken = null,
            brandName = brandName,
            requestId = requestId,
            source = source,
            isMobileApp = isMobileApp,
        )
        return FaireSourceMiniShopCarouselHeader(
            title = parts.title,
            subTitle = parts.subtitle.copy(
                suffixCTA = parts.subtitleCta,
                suffixCTAOnClick = listOf(parts.subtitleCtaAction),
            ),
            ctaButton = if (isMobileApp) {
                parts.shopAllButton.copy(
                    variant = ButtonElement.ButtonVariant.TERTIARY,
                    text = null,
                    icon = FaireIcon(type = FaireIcon.Type.ARROW),
                )
            } else {
                parts.shopAllButton
            },
            shopAllLabel = parts.shopAllButton.text.orEmpty(),
            onView = listOf(parts.headerViewAction),
        )
    }

    private fun getHeaderParts(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>?,
        brandName: String,
        requestId: String,
        source: FaireSourceMiniShopSource,
        isMobileApp: Boolean,
    ): HeaderParts {
        val titleStyle = if (isMobileApp) {
            TextElement.TextElementStyle(
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
                decorator = TextElement.TextDecorator.EMPHASIS,
                type = TextStyleType.SUBHEADING,
            )
        } else {
            TextElement.TextElementStyle(
                color = ColorTokenKey.CORE_TEXT_PRIMARY,
                type = TextStyleType.PAGE_HEADER,
            )
        }
        val faireSourceShopUrl = faireFulfillmentEligibilityChecker.getFaireSourceShopUrl()
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        val subtitleCtaUrl = when (source) {
            PRODUCT_PAGE -> urlFactory.faireSourceAboutPage()
            BRAND_PAGE -> urlFactory.faireSourceShopPage(tab = FAIRE_SOURCE_ABOUT_TAB)
        }.toString()
        val formattedOrderMinimum = moneyFormatter.format(
            money = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(),
            showCents = NONZERO,
        )
        val headerContent = FaireSourceMiniShopHeaderContentResolver.resolveHeaderContent(
            source = source,
            brandName = brandName,
            isMobileApp = isMobileApp,
            stringTranslator = stringTranslator,
            formattedOrderMinimum = formattedOrderMinimum,
            subtitleCtaUrl = subtitleCtaUrl,
        )
        val eventTarget = productToken?.id ?: brandToken.id
        val ctaText = stringTranslator.get("layout.product.faire_source_mini_shop.cta")
        return HeaderParts(
            title = TextElement(
                style = titleStyle,
                text = headerContent.title,
            ),
            subtitle = TextElement(
                text = headerContent.subtitle,
                style = TextElement.TextElementStyle(
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    type = TextStyleType.PARAGRAPH,
                ),
            ),
            subtitleCta = headerContent.subtitleCta,
            subtitleCtaAction = headerContent.suffixCtaAction,
            shopAllButton = ButtonElement(
                variant = ButtonElement.ButtonVariant.PRIMARY,
                onClick = listOf(
                    Action(
                        navigate = NavigateAction(
                            link = faireSourceShopUrl,
                        ),
                    ),
                    Action(
                        logEvent = LoggingAction(
                            eventName = "${source.value}-faire_source_shop_all_cta-click",
                            parameters = listOf(eventTarget, requestId),
                        ),
                    ),
                ),
                contentDescription = ctaText,
                text = ctaText,
            ),
            headerViewAction = Action(
                logEvent = LoggingAction(
                    eventName = "${source.value}-faire_source_header-view",
                    parameters = listOf(eventTarget, requestId),
                ),
            ),
        )
    }

    private data class HeaderParts(
        val title: TextElement,
        val subtitle: TextElement,
        val subtitleCta: String,
        val subtitleCtaAction: Action,
        val shopAllButton: ButtonElement,
        val headerViewAction: Action,
    )

    companion object {
        private const val FAIRE_SOURCE_ABOUT_TAB = "about"

        /**
         * Default header container spacing (used by the product-page mini shop header): full-bleed on
         * desktop, regular inset on smaller viewports.
         */
        val DEFAULT_HORIZONTAL_SPACING: ResponsiveSpacing = ResponsiveSpacing(
            desktopAndAbove = Spacing.SPACING_NONE,
            mobileAndAbove = Spacing.R,
        )

        /**
         * Header container spacing for the brand-page mini shop header. Shared by both the legacy and
         * modernized brand-page recommenders so the rendered header stays identical across the
         * migration toggle.
         */
        val BRAND_PAGE_HORIZONTAL_SPACING: ResponsiveSpacing = ResponsiveSpacing(
            tabletAndAbove = Spacing.XXL,
            mobileAndAbove = Spacing.R,
        )
    }
}

internal data class FaireSourceMiniShopCarouselHeader(
    val title: TextElement,
    val subTitle: TextElement,
    val ctaButton: ButtonElement,
    val shopAllLabel: String,
    val onView: List<Action>,
)
