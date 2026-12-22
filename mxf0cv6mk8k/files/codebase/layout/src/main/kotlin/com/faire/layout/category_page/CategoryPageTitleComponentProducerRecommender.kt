package com.faire.layout.category_page

import com.faire.category.CategoryPathIdentifiers.NEW_PRODUCTS
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.layout.CatNavLayoutSetting.CATNAV_REDESIGN_XP_261120
import com.faire.layout.browse.layout_recommenders.global_layout_recommenders.BrowseFullWidthTitleBannerImageRecommender
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageCommunityCategoryBannerLayoutGlobalRecommender
import com.faire.layout.category_page.global_layout_recommenders.CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender
import com.faire.layout.category_page.global_layout_recommenders.InsiderShoppingPageUpsellBannerRecommender
import com.faire.layout.category_page.utils.BrowsePageTitleProvider
import com.faire.layout.category_page.utils.CategoryPageTitleHeaderFactory
import com.faire.layout.general_components.HeaderCommunityComponentResolver
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.proto.data.CategoryPageLayoutRequest
import com.faire.proto.data.Component
import com.faire.proto.data.ContentWidth
import com.faire.proto.data.ResponsiveSpacing
import com.faire.proto.data.Spacing
import com.faire.proto.data.ViewLayoutPlacement
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val TITLE_COMPONENT_TYPE = "TITLE_COMPONENT"

private val TITLE_SUPPRESSING_BANNER_RECOMMENDER_CLASS_NAMES = setOf(
    BrowseFullWidthTitleBannerImageRecommender::class.simpleName!!,
    CategoryPageCommunityCategoryBannerLayoutGlobalRecommender::class.simpleName!!,
    CategoryPageFeaturedNAMCollectionsBannerSduiProducerRecommender::class.simpleName!!,
    InsiderShoppingPageUpsellBannerRecommender::class.simpleName!!,
)

/**
 * Synthesizes the category page's title component for the page-template rendering path,
 * independently of [com.faire.layout.server_driven_ui_page_composers.SDUIBrowsePageComposer]'s
 * `createTitleComponent`, which builds the equivalent component for the legacy rendering path. Only
 * relevant for web `viewLayoutPlacement == TOP` requests, since app requests never render a title,
 * and non-TOP placements return the FPS grid instead.
 */
@Singleton
@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class CategoryPageTitleComponentProducerRecommender @Inject internal constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val browsePageTitleProvider: BrowsePageTitleProvider,
    private val headerCommunityComponentResolver: HeaderCommunityComponentResolver,
    private val settings: Settings,
) : ComponentProducerRecommender<CategoryPageTitleComponentData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return@produced null
            val isApp = actionScopedRequestInformation.getOrThrow().isMobileApp
            if (isApp || request.viewLayoutPlacement == ViewLayoutPlacement.FPS) return@produced null
            CategoryPageTitleComponentData()
        }
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CategoryPageTitleComponentData,
        batch: TileBatch,
    ): List<Component> {
        val request = context.typedRequest<CategoryPageLayoutRequest>() ?: return listOf()
        val pathIdentifier = request.pathIdentifier ?: return listOf()
        // An empty sibling-components list means getPageTitleSection's own suppression check never
        // fires here — finalAdjustment is the suppression gate for this path instead, since a
        // recommender's convert() doesn't see sibling recommenders' output.
        val titleSection = browsePageTitleProvider.getPageTitleSection(
            pathIdentifier = pathIdentifier,
            filterKeys = request.filterKeys,
            layoutElementOrSduiComponents = listOf(),
            navigationTree = context.navigationTree,
            retailerToken = context.retailerTokenOptional,
        ) ?: return listOf()
        val adjustedTitleSection = if (shouldHideSubtitle(context, pathIdentifier)) {
            titleSection.copy(subtitle = null)
        } else {
            titleSection
        }
        return listOf(createTitleComponent(context, adjustedTitleSection))
    }

    private fun shouldHideSubtitle(context: LayoutCompilerContext, pathIdentifier: String): Boolean {
        val isNewProductsPage = pathIdentifier.startsWith("$NEW_PRODUCTS|") || pathIdentifier.endsWith("|$NEW_PRODUCTS")
        return isNewProductsPage && CatNavRedesignTreatmentSpacing.isTreatmentPage(
            categoryPathIdentifier = pathIdentifier,
            navigationTree = context.navigationTree,
            requestInformation = actionScopedRequestInformation.getOrThrow(),
            isInTreatment = {
                RetailerSessionData.fromSessionData(context.sessionData)
                    ?.let { settings.get(it, CATNAV_REDESIGN_XP_261120) } == true
            },
        )
    }

    private fun createTitleComponent(
        context: LayoutCompilerContext,
        titleSection: BrowsePageTitleProvider.TitleSection,
    ): Component {
        val useHeaderCommunityComponent =
            headerCommunityComponentResolver.shouldUseHeaderCommunityComponent(context.sessionData)

        val container = SDUIComponentContainerFactory.createContainer(
            componentType = TITLE_COMPONENT_TYPE,
            styleSpec = SDUIComponentContainerFactory.ComponentContainerStyleSpec(
                verticalSpacing = SDUIComponentContainerFactory.VerticalSpacing.ResponsiveSpacing(
                    responsiveTopSpacing = ResponsiveSpacing(mobileAndAbove = Spacing.R, tabletAndAbove = Spacing.L),
                ),
                contentWidth = ContentWidth.DESKTOP_XLARGE,
            ),
            loggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
                componentName = TITLE_COMPONENT_TYPE,
                componentInstanceIdentifier = null,
                requiredForPageLoadAnalytics = false,
                requestId = context.requestId,
            ),
        )

        return container.copy(
            headerComponent = if (useHeaderCommunityComponent) {
                null
            } else {
                CategoryPageTitleHeaderFactory.buildHeaderComponent(titleSection)
            },
            headerCommunityComponent = if (useHeaderCommunityComponent) {
                CategoryPageTitleHeaderFactory.buildHeaderCommunityComponent(titleSection)
            } else {
                null
            },
        )
    }

    override fun finalAdjustment(
        context: LayoutCompilerContext,
        ownData: CategoryPageTitleComponentData,
        allRecommenderData: List<RecommenderData>,
    ): CategoryPageTitleComponentData? {
        val suppressedByTitleBanner = allRecommenderData.any {
            it.recommenderClassName in TITLE_SUPPRESSING_BANNER_RECOMMENDER_CLASS_NAMES &&
                it.type != ComponentType.NO_OP_LAYOUT_ELEMENT
        }
        return if (suppressedByTitleBanner) null else ownData
    }
}

internal data class CategoryPageTitleComponentData(
    override val recommenderClassName: String? = null,
) : RecommenderData {
    override val identifier: String? = null
    override val onClickEventName: String? = null
    override val type: ComponentType? = null
}
