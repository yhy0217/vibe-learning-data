package com.faire.search.value_prop_banner

import com.faire.common.UrlFactory
import com.faire.fbf.FaireFulfillmentEligibilityChecker
import com.faire.fbf.faire_source.FaireSourceMinimumOrderAmountResolver
import com.faire.layout.LayoutServiceSetting.FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIAlertBannerComponentFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIIconFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIMessagingBannerFactory.MessagingBannerActionSpec
import com.faire.layout.server_driven_ui_converters.utils.SDUITextFactory
import com.faire.localization.MoneyFormatter
import com.faire.localization.MoneyFormatter.ShowCents.NONZERO
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.AlertBannerComponent
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.ElementLoggingData
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.SDUIButton
import com.faire.proto.data.Sizing
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextDecorator
import com.faire.proto.data.TextJustification
import com.faire.proto.data.TextStyleType
import com.faire.proto.data.WebClientSize
import com.faire.proto.slate.foundations.Color
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val FAIRE_SOURCE_GLOBAL_SEARCH_QUERY_REGEX =
    Regex("""\b(?:faire\s*sourced?|fair\s*source)\b""", RegexOption.IGNORE_CASE)
private const val VALUE_PROP_BANNER_IMPRESSION_EVENT_KEY =
    "search-faire_source_value_prop_banner-action_category_impression"
private const val VALUE_PROP_BANNER_CLICK_EVENT_KEY =
    "search-faire_source_value_prop_banner-action_category_click"
private const val COMPONENT_SUFFIX_FAIRE_SOURCE = "_FAIRE_SOURCE"

@Singleton
internal class FaireSourceSearchBannerProvider @Inject internal constructor(
    private val faireFulfillmentEligibilityChecker: FaireFulfillmentEligibilityChecker,
    private val faireSourceMinimumOrderAmountResolver: FaireSourceMinimumOrderAmountResolver,
    private val stringTranslator: StringTranslator,
    private val moneyFormatter: MoneyFormatter,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val settings: Settings,
) : ProgramSearchBannerProvider {
    override fun matchesQuery(query: String): Boolean {
        return FAIRE_SOURCE_GLOBAL_SEARCH_QUERY_REGEX.containsMatchIn(query)
    }

    override fun shouldShow(context: SearchValuePropBannerContext): Boolean {
        return faireFulfillmentEligibilityChecker.isFaireSourceEligibleRetailer(
            retailerToken = context.retailerSessionData.retailerToken,
        )
    }

    override fun buildBanner(context: SearchValuePropBannerContext): List<Component> {
        val useMessagingBanner = !context.isMobileApp ||
            settings.get(context.retailerSessionData, FAIRE_SOURCE_GLOBAL_SEARCH_MESSAGING_BANNER_261020)
        if (useMessagingBanner) {
            return listOf(buildMessagingBanner(context))
        }
        return listOf(buildLegacyAlertBanner(context))
    }

    private fun buildMessagingBanner(context: SearchValuePropBannerContext): Component {
        val componentName = VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT + COMPONENT_SUFFIX_FAIRE_SOURCE
        return ProgramSearchMessagingBannerBuilder.build(
            icon = SDUIIconFactory.createSDUIIcon(
                type = FaireIcon.Type.FAIRE_SOURCE_CARDS,
                iconSize = Sizing.SIZING_S,
                colorToken = ColorTokenKey.FAIRE_SOURCE_TEXT_PRIMARY,
            ),
            backgroundColor = Color.PROGRAM_SURFACE_FAIRE_SOURCE_PRIMARY,
            labelColor = Color.PROGRAM_TEXT_FAIRE_SOURCE,
            label = stringTranslator.get("layout.value_prop_global_search_banner.faire_source.messaging_banner.title"),
            description = stringTranslator.get(
                "layout.value_prop_global_search_banner.faire_source.messaging_banner.description",
                formatFaireSourceMinimum(),
            ),
            action = MessagingBannerActionSpec(
                label = stringTranslator.get(
                    "layout.value_prop_global_search_banner.faire_source.messaging_banner.shop_all",
                ),
                onClick = buildShopPageOnClick(context, componentName),
            ),
            componentName = componentName,
            requestId = context.requestId,
            onView = buildImpressionOnView(context, componentName),
        )
    }

    private fun buildLegacyAlertBanner(context: SearchValuePropBannerContext): Component {
        val componentName = VALUE_PROP_GLOBAL_SEARCH_ALERT_BANNER_COMPONENT + "_FAIRE_SOURCE_MOBILE"

        val ctaButton = SDUIButton(
            button = ButtonUIElement(
                label = stringTranslator.get("layout.value_prop_global_search_banner.faire_source.cta"),
                variant = ButtonUIElement.ButtonVariant.PLAIN,
                size = ButtonUIElement.ButtonSize.SMALL,
            ),
            onClick = buildShopPageOnClick(context, componentName),
            loggingData = ElementLoggingData(instanceIdentifier = componentName),
        )

        return SDUIAlertBannerComponentFactory.buildComponent(
            componentContainerStyle = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                    responsiveTopSpacing = ResponsiveSpacing(
                        tabletAndAbove = Spacing.L,
                        mobileAndAbove = Spacing.XS,
                    ),
                    responsiveBottomSpacing = ResponsiveSpacing(
                        tabletAndAbove = Spacing.SPACING_NONE,
                        mobileAndAbove = Spacing.SPACING_NONE,
                    ),
                ),
            ),
            alertBannerStyle = SDUIAlertBannerComponentFactory.StyleSpec(
                backgroundColor = ColorTokenKey.FAIRE_SOURCE_SURFACE_PRIMARY,
                variant = AlertBannerComponent.AlertBannerStyle.Variant.MULTILINE_LEFT_ALIGNED,
            ),
            text = SDUIAlertBannerComponentFactory.TextSpec(
                title = SDUITextFactory.createSDUIText(
                    content = stringTranslator.get("layout.value_prop_global_search_banner.faire_source.title"),
                    type = TextStyleType.PARAGRAPH,
                    color = ColorTokenKey.FAIRE_SOURCE_TEXT_PRIMARY,
                    decorators = listOf(TextDecorator.EMPHASIS),
                    textJustification = TextJustification.START,
                ),
                description = SDUITextFactory.createSDUIText(
                    content = stringTranslator.get(
                        "layout.value_prop_global_search_banner.faire_source.description",
                        formatFaireSourceMinimum(),
                    ),
                    type = TextStyleType.PARAGRAPH,
                    color = ColorTokenKey.CORE_TEXT_PRIMARY,
                    textJustification = TextJustification.START,
                ),
            ),
            icon = SDUIAlertBannerComponentFactory.IconSpec(
                icon = SDUIIconFactory.createSDUIIcon(
                    type = FaireIcon.Type.FAIRE_SOURCE_CARDS,
                    iconSize = Sizing.SIZING_M,
                    colorToken = ColorTokenKey.FAIRE_SOURCE_TEXT_PRIMARY,
                ),
            ),
            buttons = SDUIAlertBannerComponentFactory.ButtonSpec(
                ctaTextButton = ctaButton,
            ),
            loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = componentName,
                requestId = context.requestId,
                requiredForPageLoadAnalytics = false,
                componentContainerData = null,
                componentInstanceIdentifier = null,
            ),
            viewports = listOf(
                WebClientSize.MOBILE,
                WebClientSize.TABLET,
                WebClientSize.DESKTOP,
                WebClientSize.XLARGE_DESKTOP,
            ),
            onView = buildImpressionOnView(context, componentName),
        )
    }

    private fun formatFaireSourceMinimum(): String {
        return moneyFormatter.format(
            money = faireSourceMinimumOrderAmountResolver.getFaireSourceMinimumOrderAmount(),
            showCents = NONZERO,
        )
    }

    private fun buildShopPageOnClick(context: SearchValuePropBannerContext, componentName: String): List<Action> {
        // Plain web URLs for in-app navigation (e.g. /source), consistent with other search banner paths.
        val urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true)
        return listOf(
            Action(
                logEvent = LoggingAction(
                    eventName = VALUE_PROP_BANNER_CLICK_EVENT_KEY,
                    parameters = listOf(componentName, context.requestId.orEmpty()),
                ),
            ),
            Action(
                navigate = NavigateAction(
                    link = sduiNavigationLinkResolver.resolveLink(
                        httpUrl = urlFactory.faireSourceShopPage(),
                    ),
                ),
            ),
        )
    }

    private fun buildImpressionOnView(context: SearchValuePropBannerContext, componentName: String): List<Action> {
        return listOf(
            Action(
                logEvent = LoggingAction(
                    eventName = VALUE_PROP_BANNER_IMPRESSION_EVENT_KEY,
                    parameters = listOf(componentName, context.requestId.orEmpty()),
                ),
            ),
        )
    }
}
