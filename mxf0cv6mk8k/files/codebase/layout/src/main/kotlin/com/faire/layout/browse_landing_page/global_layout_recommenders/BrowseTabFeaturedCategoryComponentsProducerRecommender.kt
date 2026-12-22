package com.faire.layout.browse_landing_page.global_layout_recommenders

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.infra.FaireCdns.FASTLY_CDN_BASE_URL
import com.faire.layout.OnClickEventNames.BROWSE_TAB_FEATURED_CATEGORY_IMAGE_FAN_NAVIGATION
import com.faire.layout.browse_landing_page.BrowseTabRemovalTreatmentResolver
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtils
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtils.Companion.CATEGORY_TILE_BOTTOM_SPACING
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtils.Companion.CATEGORY_TILE_NUM_COLUMNS
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtils.Companion.NUM_COLUMNS
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtils.Companion.VERTICAL_BOTTOM_SPACING
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.navigation.FeaturedNavCardResolver
import com.faire.navigation.cards.CuratedNavigationSectionIds.BRAND_VALUES
import com.faire.navigation.cards.CuratedNavigationSectionIds.FEATURED_BRANDS
import com.faire.navigation.cards.CuratedNavigationSectionIds.HOLIDAY_SEASONAL
import com.faire.producers.api.Produces
import com.faire.proto.data.Action
import com.faire.proto.data.AssignSettingAction
import com.faire.proto.data.ClientPlatformType
import com.faire.proto.data.Component
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.NavigationAccordionComponent
import com.faire.proto.data.NavigationComponent
import com.faire.proto.data.NavigationVisibility.VISIBLE
import com.faire.proto.data.Tile
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val SUPPORTED_SECTION_IDENTIFIERS = setOf(
    HOLIDAY_SEASONAL,
    BRAND_VALUES,
    FEATURED_BRANDS,
)

private const val PLACEHOLDER_IMAGE_URL = "f17989bac0702d154c656ef1434ab4a48891df322cccb6b138036f81cba505e9.jpeg"

@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
class BrowseTabFeaturedCategoryComponentsProducerRecommender @Inject internal constructor(
    private val featuredNavCardResolver: FeaturedNavCardResolver,
    private val browseTabTileGridUtils: BrowseTabTileGridUtils,
    private val browseTabRemovalTreatmentResolver: BrowseTabRemovalTreatmentResolver,
) : ComponentProducerRecommender<BrowseTabFeaturedCategoryComponentsUpdatedData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailerToken = context.retailerTokenOptional ?: return@produced null
            val clientPlatformType = when {
                context.requestInformation.isAndroidApp -> ClientPlatformType.APP_ANDROID
                context.requestInformation.isIosApp -> ClientPlatformType.APP_IOS
                else -> return@produced null
            }
            val navCard = featuredNavCardResolver.getFeaturedNavCard(
                platformType = clientPlatformType,
                navigationTree = context.navigationTree,
                retailerToken = retailerToken,
            ) ?: return@produced null

            val featuredGroups = navCard.components.mapNotNull { cardComponent ->
                val accordion = cardComponent.accordionComponent ?: return@mapNotNull null
                buildFeaturedGroupData(accordion = accordion)
            }

            if (featuredGroups.isEmpty()) return@produced null

            BrowseTabFeaturedCategoryComponentsUpdatedData(
                identifier = null,
                onClickEventName = BROWSE_TAB_FEATURED_CATEGORY_IMAGE_FAN_NAVIGATION,
                type = ComponentType.CATEGORY_TILE_GRID,
                featuredGroups = featuredGroups,
            )
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrowseTabFeaturedCategoryComponentsUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        return data.featuredGroups.mapNotNull { groupData -> buildGridComponent(context, groupData) }
    }

    private fun buildFeaturedGroupData(accordion: NavigationAccordionComponent): FeaturedNavGroupData? {
        val sectionIdentifier = accordion.uniqueIdentifier?.removeSuffix("_accordion") ?: return null
        val isSupportedSection = sectionIdentifier in SUPPORTED_SECTION_IDENTIFIERS
        if (accordion.visibility != VISIBLE || !isSupportedSection) {
            return null
        }

        val title = accordion.title?.text ?: return null
        val items = accordion.subComponents
            .asSequence()
            .filter { it.visibility == VISIBLE }
            .mapNotNull(::buildFeaturedItemData)
            .toList()

        if (items.isEmpty()) return null

        return FeaturedNavGroupData(
            sectionIdentifier = sectionIdentifier,
            displayName = title,
            items = items,
        )
    }

    private fun buildFeaturedItemData(component: NavigationComponent): FeaturedNavItemData? {
        val identifier = component.uniqueIdentifier ?: return null

        val textWithImageLink = component.textWithImageLink
        if (textWithImageLink != null) {
            return FeaturedNavItemData(
                identifier = identifier,
                displayText = textWithImageLink.text ?: return null,
                url = textWithImageLink.url ?: return null,
                nestedNavigationCardIdentifier = textWithImageLink.navigationCard?.uniqueIdentifier,
                categoryPathIdentifier = textWithImageLink.categoryPathIdentifier,
                hardcodedImageUrl = textWithImageLink.image?.url,
                identifiersForAssignment = component.identifiersForAssignment,
            )
        }

        val textLink = component.textLink ?: return null
        return FeaturedNavItemData(
            identifier = identifier,
            displayText = textLink.text?.text ?: return null,
            url = textLink.url ?: return null,
            nestedNavigationCardIdentifier = textLink.navigationCard?.uniqueIdentifier,
            categoryPathIdentifier = textLink.categoryPathIdentifier,
            hardcodedImageUrl = null,
            identifiersForAssignment = component.identifiersForAssignment,
        )
    }

    private fun buildGridComponent(
        context: LayoutCompilerContext,
        groupData: FeaturedNavGroupData,
    ): Component? {
        val isInTreatment = browseTabRemovalTreatmentResolver.isInTreatment(context)
        val tiles = groupData.items.mapIndexed { index, itemData ->
            if (isInTreatment) {
                buildCategoryTile(context, itemData, index)
            } else {
                buildTile(context = context, itemData = itemData, tilePosition = index)
            }
        }

        if (tiles.isEmpty()) return null

        val loggingData = SDUIComponentContainerFactory.ComponentLoggingSpec(
            componentName = getRecommenderClassName(),
            componentInstanceIdentifier = groupData.sectionIdentifier,
            requiredForPageLoadAnalytics = false,
            requestId = context.requestId,
        )
        return browseTabTileGridUtils.buildBrowseTabGrid(
            titleContent = groupData.displayName,
            tiles = tiles,
            loggingData = loggingData,
            numColumns = if (isInTreatment) CATEGORY_TILE_NUM_COLUMNS else NUM_COLUMNS,
            bottomSpacing = if (isInTreatment) CATEGORY_TILE_BOTTOM_SPACING else VERTICAL_BOTTOM_SPACING,
        )
    }

    private fun buildCategoryTile(
        context: LayoutCompilerContext,
        itemData: FeaturedNavItemData,
        tilePosition: Int,
    ): Tile = browseTabTileGridUtils.buildCategoryTile(
        instanceIdentifier = itemData.identifier,
        tilePosition = tilePosition,
        imageUrl = resolveImageUrl(context, itemData),
        displayText = itemData.displayText,
        onClick = listOf(Action(navigate = NavigateAction(link = itemData.url))),
        isMobileApp = context.requestInformation.isMobileApp,
        onView = itemData.identifiersForAssignment.map {
            Action(assignSetting = AssignSettingAction(settingName = it))
        },
    )

    private fun buildTile(
        context: LayoutCompilerContext,
        itemData: FeaturedNavItemData,
        tilePosition: Int,
    ): Tile = browseTabTileGridUtils.buildNavigationTile(
        instanceIdentifier = itemData.identifier,
        tilePosition = tilePosition,
        firstImageUrl = resolveImageUrl(context, itemData),
        displayText = itemData.displayText,
        onClick = listOf(Action(navigate = NavigateAction(link = itemData.url))),
        onView = itemData.identifiersForAssignment.map {
            Action(assignSetting = AssignSettingAction(settingName = it))
        },
    )

    private fun resolveImageUrl(context: LayoutCompilerContext, itemData: FeaturedNavItemData): String? {
        if (itemData.hardcodedImageUrl != null) return itemData.hardcodedImageUrl
        val promotionHubImageUrl = itemData.categoryPathIdentifier
            ?.let { featuredNavCardResolver.getPromotionHubImage(it)?.url }
        if (promotionHubImageUrl != null) return promotionHubImageUrl
        return browseTabTileGridUtils.getCategoryImageUrl(
            navigationTree = context.navigationTree,
            categoryPathIdentifier = itemData.categoryPathIdentifier,
            fallbackImageUrl = "$FASTLY_CDN_BASE_URL/$PLACEHOLDER_IMAGE_URL",
        )
    }
}

data class FeaturedNavGroupData(
    val sectionIdentifier: String,
    val displayName: String,
    val items: List<FeaturedNavItemData>,
)

data class FeaturedNavItemData(
    val identifier: String,
    val displayText: String,
    val url: String,
    val nestedNavigationCardIdentifier: String?,
    val categoryPathIdentifier: String?,
    val hardcodedImageUrl: String?,
    val identifiersForAssignment: List<String>,
)

data class BrowseTabFeaturedCategoryComponentsUpdatedData(
    override val recommenderClassName: String? = null,
    override val identifier: String?,
    override val onClickEventName: String?,
    override val type: ComponentType,
    val featuredGroups: List<FeaturedNavGroupData>,
) : RecommenderData
