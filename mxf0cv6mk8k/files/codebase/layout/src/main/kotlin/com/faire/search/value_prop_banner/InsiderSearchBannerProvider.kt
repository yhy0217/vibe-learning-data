package com.faire.search.value_prop_banner

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.LayoutServiceSetting.INSIDER_GLOBAL_SEARCH_BANNER_XP_260911
import com.faire.layout.page_template.ProductSearchPageTemplates.Companion.VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT
import com.faire.layout.server_driven_ui_converters.utils.SDUIIconFactory
import com.faire.layout.server_driven_ui_converters.utils.SDUIMessagingBannerFactory.MessagingBannerActionSpec
import com.faire.localization.StringTranslator
import com.faire.proto.data.Action
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.LoggingAction
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Sizing
import com.faire.proto.slate.foundations.Color
import com.faire.retailers.insider.CoreInsiderEligibilityService
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val COMPONENT_SUFFIX_INSIDER = "_INSIDER"
private const val INSIDER_HUB_PATH = "/category/Insider"
private const val VALUE_PROP_BANNER_IMPRESSION_EVENT_KEY =
    "search-insider_value_prop_banner-action_category_impression"
private const val VALUE_PROP_BANNER_CLICK_EVENT_KEY =
    "search-insider_value_prop_banner-action_category_click"

private val ALLOWLISTED_QUERIES = setOf(
    "insider",
    "insider free shipping brands",
    "free shipping brands with insider",
    "insider free shipping",
    "insider brands",
    "faire insider",
)

@Singleton
@TagProductArea(ProductArea.INSIDER)
internal class InsiderSearchBannerProvider @Inject internal constructor(
    private val coreInsiderEligibilityService: CoreInsiderEligibilityService,
    private val settings: Settings,
    private val stringTranslator: StringTranslator,
) : ProgramSearchBannerProvider {
    override fun matchesQuery(query: String): Boolean =
        query.trim().lowercase() in ALLOWLISTED_QUERIES

    override fun shouldShow(context: SearchValuePropBannerContext): Boolean =
        coreInsiderEligibilityService.hasEligibleMembership(context.retailerSessionData.retailerToken) &&
            settings.getAndRecordAssignment(
                context.retailerSessionData,
                INSIDER_GLOBAL_SEARCH_BANNER_XP_260911,
            )

    override fun buildBanner(context: SearchValuePropBannerContext): List<Component> {
        val componentName = VALUE_PROP_GLOBAL_SEARCH_MESSAGING_BANNER_COMPONENT + COMPONENT_SUFFIX_INSIDER
        val loggingParameters = listOf(componentName, context.requestId.orEmpty())
        return listOf(
            ProgramSearchMessagingBannerBuilder.build(
                icon = SDUIIconFactory.createSDUIIcon(
                    type = FaireIcon.Type.INSIDER_KEY,
                    iconSize = Sizing.SIZING_S,
                    colorToken = ColorTokenKey.DECORATIVE_ICON_60,
                ),
                backgroundColor = Color.PROGRAM_SURFACE_INSIDER_PRIMARY,
                labelColor = Color.PROGRAM_TEXT_INSIDER,
                label = stringTranslator.get("layout.value_prop_global_search_banner.insider.title"),
                description = stringTranslator.get("layout.value_prop_global_search_banner.insider.description"),
                action = MessagingBannerActionSpec(
                    label = stringTranslator.get("layout.value_prop_global_search_banner.insider.shop_all"),
                    onClick = listOf(
                        Action(
                            logEvent = LoggingAction(
                                eventName = VALUE_PROP_BANNER_CLICK_EVENT_KEY,
                                parameters = loggingParameters,
                            ),
                        ),
                        Action(
                            navigate = NavigateAction(
                                link = INSIDER_HUB_PATH,
                            ),
                        ),
                    ),
                ),
                componentName = componentName,
                requestId = context.requestId,
                onView = listOf(
                    Action(
                        logEvent = LoggingAction(
                            eventName = VALUE_PROP_BANNER_IMPRESSION_EVENT_KEY,
                            parameters = loggingParameters,
                        ),
                    ),
                ),
            ),
        )
    }
}
