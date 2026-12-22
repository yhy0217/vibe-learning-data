package com.faire.layout.homepage.mobile_specific_recommenders

import com.faire.category.CategoryTree
import com.faire.category.navigation.NavigationLinkConstants.BRAND_UPDATES_IDENTIFIER
import com.faire.category.navigation.NavigationTreeSetting.MOBILE_BROWSE_TAB_REMOVAL_261008
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.UrlFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.browse_landing_page.BrowseTabTopGridBrandUpdatesBadgeResolver
import com.faire.layout.browse_landing_page.BrowseTabTopGridCardBuilder
import com.faire.layout.homepage.market_specials_based_recommenders.MarketHeroBannerRecommendationService.Payload
import com.faire.layout.server_driven_ui_converters.SDUINavigationLinkResolver
import com.faire.layout.server_driven_ui_converters.SlateDesignTokenConverter
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.localization.StringTranslator
import com.faire.navigation.NavigationDataClassMapper
import com.faire.navigation.ValentinesDayShopAssignmentRecorder
import com.faire.navigation.ValidatedNavigationCard
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.HomeCategoryPillsComponent
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.NavigationComponent
import com.faire.proto.data.NavigationVisibility
import com.faire.proto.data.ServerColor
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val CATEGORIES_IDENTIFIER = "categories"
private const val CATEGORIES_TEXT_KEY = "navigation.categories"

/**
 * The row of pills above the Home feed for Retailer app sessions in the Browse tab removal experiment: a Categories
 * pill, then Browse's curated top grid entries. Every pill only navigates.
 */
@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
class HomepageCategoryPillsProducerRecommender @Inject internal constructor(
    private val settings: Settings,
    private val browseTabTopGridCardBuilder: BrowseTabTopGridCardBuilder,
    private val navigationDataClassMapper: NavigationDataClassMapper,
    private val browseTabTopGridBrandUpdatesBadgeResolver: BrowseTabTopGridBrandUpdatesBadgeResolver,
    private val stringTranslator: StringTranslator,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val sduiNavigationLinkResolver: SDUINavigationLinkResolver,
    private val valentinesDayShopAssignmentRecorder: ValentinesDayShopAssignmentRecorder,
    private val slateDesignTokenConverter: SlateDesignTokenConverter,
) : ComponentProducerRecommender<HomepageCategoryPillsData>() {

    @Produces
    fun produces(context: LayoutCompilerContext, marketHeroPayload: Payload?): RecommenderData? {
        return produced(context) {
            if (!context.requestInformation.isMobileApp) return@produced null
            val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return@produced null
            if (!settings.get(retailerSessionData, MOBILE_BROWSE_TAB_REMOVAL_261008)) return@produced null
            val retailerToken = context.retailerTokenOptional ?: return@produced null

            val topGridCard = browseTabTopGridCardBuilder.getBrowseTabTopGridCard()
            val topGridComponents = valentinesDayShopAssignmentRecorder.gateAssignmentOnPeakDemand(
                retailerToken = retailerToken,
                components = mapCard(topGridCard, retailerToken, context.navigationTree),
            )
            val backgroundColor = slateDesignTokenConverter.convertBackgroundServerColor(
                marketHeroPayload?.skeleton?.backgroundColor,
            )

            HomepageCategoryPillsData(
                pills = listOf(categoriesPill(context)) + topGridComponents.mapNotNull { component ->
                    toPillData(component = component, retailerToken = retailerToken)
                },
                // Includes hidden entries, so retailers gated out of an entry still get exposure for its experiment.
                settingsToAssignOnView = topGridComponents.flatMap { it.identifiersForAssignment }.distinct(),
                backgroundColor = backgroundColor,
                variant = HomeCategoryPillsComponent.Variant.MARKET.takeIf {
                    context.displayPage == LayoutElement.DisplayPage.FAIRE_MARKET_HOMEPAGE_V2 && backgroundColor != null
                },
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: HomepageCategoryPillsData,
        batch: TileBatch,
    ): List<Component> = listOfNotNull(
        SDUIHomeCategoryPillsComponentFactory.buildComponent(
            pills = data.pills.map { pill ->
                SDUIHomeCategoryPillsComponentFactory.buildPill(
                    identifier = pill.identifier,
                    text = pill.text,
                    icon = pill.icon,
                    url = pill.url,
                    notificationBadgeText = pill.badgeText,
                    requestId = context.requestId,
                )
            },
            settingsToAssignOnView = data.settingsToAssignOnView,
            requestId = context.requestId,
            backgroundColor = data.backgroundColor,
            variant = data.variant,
        ),
    )

    private fun mapCard(
        card: ValidatedNavigationCard,
        retailerToken: Token<RETAILER>,
        navigationTree: CategoryTree,
    ): List<NavigationComponent> = navigationDataClassMapper.mapNavigationCardToProto(
        validatedNavigationCard = card,
        retailerToken = retailerToken,
        navigationTree = navigationTree,
    ).components.mapNotNull { it.navigationComponent }

    private fun categoriesPill(context: LayoutCompilerContext): HomepageCategoryPillData =
        HomepageCategoryPillData(
            identifier = CATEGORIES_IDENTIFIER,
            text = stringTranslator.get(context.localeKey, CATEGORIES_TEXT_KEY),
            icon = FaireIcon(type = FaireIcon.Type.GRID),
            url = sduiNavigationLinkResolver.resolveLink(
                urlFactoryBuilderProvider.get().build(viewOnTheWeb = true).browse(),
            ),
        )

    private fun toPillData(component: NavigationComponent, retailerToken: Token<RETAILER>): HomepageCategoryPillData? {
        if (component.visibility != NavigationVisibility.VISIBLE) return null

        val link = component.textWithImageLink ?: return null
        val text = link.text ?: return null
        val url = link.url ?: return null
        return HomepageCategoryPillData(
            identifier = component.uniqueIdentifier,
            text = text,
            url = url,
            badgeText = badgeText(component = component, retailerToken = retailerToken),
        )
    }

    private fun badgeText(component: NavigationComponent, retailerToken: Token<RETAILER>): String? =
        when (component.uniqueIdentifier) {
            BRAND_UPDATES_IDENTIFIER -> browseTabTopGridBrandUpdatesBadgeResolver.badgeText(retailerToken)
            else -> null
        }
}

data class HomepageCategoryPillsData(
    override val recommenderClassName: String? = null,
    override val identifier: String? = null,
    override val onClickEventName: String? = null,
    override val type: ComponentType? = null,
    val pills: List<HomepageCategoryPillData>,
    val settingsToAssignOnView: List<String> = listOf(),
    val backgroundColor: ServerColor? = null,
    val variant: HomeCategoryPillsComponent.Variant? = null,
) : RecommenderData

data class HomepageCategoryPillData(
    val identifier: String?,
    val text: String,
    val url: String,
    val icon: FaireIcon? = null,
    val badgeText: String? = null,
)
