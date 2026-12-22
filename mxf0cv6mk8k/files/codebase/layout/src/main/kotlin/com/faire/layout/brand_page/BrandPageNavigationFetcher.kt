package com.faire.layout.brand_page

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.core.http.safeExecute
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.enrichment.products.ShouldShowVerticalImageChecker
import com.faire.layout.CoreLayoutSetting.BRAND_PAGE_GRID_SDUI_ENABLED_260706
import com.faire.layout.LayoutEntitiesProvider
import com.faire.layout.brand_page.shared.brand_page_navigation.service.BrandPageCategoryRailResolver
import com.faire.layout.brand_page.shared.brand_page_navigation.service.BrandPageFeaturedNodesOrderer
import com.faire.layout.brand_page.shared.brand_page_navigation.service.BrandPageNavigationNodeMapper
import com.faire.layout.brand_page.shared.brand_page_navigation.service.BrandPageNavigationSelector
import com.faire.layout.services.BrandPageNavigationNode
import com.faire.layout.services.BrandPageNavigationNode.NodeType.ABOUT
import com.faire.layout.services.BrandPageNavigationNode.NodeType.COLLECTIONS
import com.faire.layout.services.BrandPageNavigationNode.NodeType.PREVIOUSLY_ORDERED
import com.faire.layout.services.GetBrandCategoryNavigationResponse
import com.faire.layout.services.NavigationSection
import com.faire.layout.services.NavigationSection.SectionType
import com.faire.localization.StringTranslator
import com.faire.proto.data.BrandPageCategoryNavigationNode
import com.faire.proto.data.GetBrandPageCategoryNavigationDataRequest
import com.faire.proto.data.GetBrandPageCategoryNavigationDataResponse
import com.faire.proto.data.Image
import com.faire.proto.data.ResultsSubsetCount
import com.faire.proto.data.SearchMakerProductsRequest.ClientSize
import com.faire.proto.data.SearchServiceClient
import com.faire.search.filters.SearchFilterKeys.NEW_ARRIVALS_KEY
import com.faire.search.filters.brands.NewArrivalsCountFormatter
import com.faire.search.settings.BrandPagePreorderTabSetting.BRAND_PAGE_PREORDER_TAB_261026
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FEATURED_SECTION_DISPLAY_NAME_KEY = "layout.brand_page.navigation.section.featured"
private const val PREORDER_SECTION_DISPLAY_NAME_KEY = "layout.brand_page.navigation.section.preorder"
private const val ATS_SECTION_DISPLAY_NAME_KEY = "layout.brand_page.navigation.section.ats_categories"
private const val CATEGORIES_SECTION_DISPLAY_NAME_KEY = "layout.brand_page.navigation.section.categories"
private const val PREVIOUSLY_ORDERED_DISPLAY_NAME_KEY = "layout.brand_page.navigation.node.previously_ordered"
private const val COLLECTIONS_DISPLAY_NAME_KEY = "layout.brand_page.navigation.node.collections"
private const val ABOUT_NODE_DISPLAY_NAME_KEY = "layout.brand_page.navigation.node.about"

@Singleton
internal class BrandPageNavigationFetcher @Inject constructor(
    private val layoutEntitiesProvider: LayoutEntitiesProvider,
    private val searchServiceClient: SearchServiceClient,
    private val stringTranslator: StringTranslator,
    private val sessionDataProvider: SessionDataProvider,
    private val buyItAgainRecommenderService: BuyItAgainRecommenderService,
    private val brandPublishedCollectionsService: BrandPublishedCollectionsService,
    private val brandCatnavNodeImageFetcher: BrandCatnavNodeImageFetcher,
    private val shouldShowVerticalImageChecker: ShouldShowVerticalImageChecker,
    private val settings: Settings,
    private val newArrivalsWindowsEligibility: NewArrivalsWindowsEligibility,
    private val brandPageCategoryRailCollapseResolver: BrandPageCategoryRailCollapseResolver,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) {
    fun getNavigation(
        brandToken: Token<BRAND>,
        clientSize: ClientSize,
        selectedCategoryKey: String?,
        query: String?,
    ): GetBrandCategoryNavigationResponse {
        val brand = layoutEntitiesProvider.getLayoutBrand(brandToken)
        if (brand.active != true) throw notFound(brandToken)

        val navigationData = searchServiceClient.GetBrandPageCategoryNavigationData()
            .safeExecute(
                GetBrandPageCategoryNavigationDataRequest(
                    brandToken = brandToken.id,
                    categoryKey = selectedCategoryKey.takeIf { clientSize == ClientSize.DESKTOP },
                ),
            ) { _, _ ->
                GetBrandPageCategoryNavigationDataResponse()
            }

        // Each node includes its full child subtree inline. Display order: Featured, Preorder, then Available
        // to ship. Without a Preorder section the "Available to ship" contrast is moot, so the section is
        // simply labeled "Categories".
        val dropsSeasons = clientSize != ClientSize.DESKTOP &&
            navigationData.preorderCategories.isNotEmpty() &&
            isPreorderTabEnabled()
        val preorderCategories = if (dropsSeasons) {
            listOf()
        } else {
            navigationData.preorderCategories
        }
        val atsSectionDisplayNameKey = if (preorderCategories.isEmpty()) {
            CATEGORIES_SECTION_DISPLAY_NAME_KEY
        } else {
            ATS_SECTION_DISPLAY_NAME_KEY
        }
        val useSduiNodeType = sessionDataProvider.get()
            ?.let { settings.get(it, BRAND_PAGE_GRID_SDUI_ENABLED_260706) } ?: false
        val specialNodes = navigationData.specialCategories.map { node ->
            val mapped = BrandPageNavigationNodeMapper.toNode(
                node,
                renderAsShortcut = false,
                useSduiNodeType = useSduiNodeType,
            )
            if (node.filterKey == NEW_ARRIVALS_KEY) {
                val decision = newArrivalsWindowsEligibility.forTabRow(sessionDataProvider.get(), node.resultsSubsetCount)
                when (decision) {
                    NewArrivalsWindowsDecision.NOT_ELIGIBLE -> mapped
                    NewArrivalsWindowsDecision.CONTROL -> mapped.copy(settingsToAssignOnView = decision.settingsToAssignOnView)
                    NewArrivalsWindowsDecision.TREATMENT -> withWeeklyBadge(
                        mapped.copy(settingsToAssignOnView = decision.settingsToAssignOnView),
                        node.resultsSubsetCount,
                    )
                }
            } else {
                mapped
            }
        }
        val sections = listOfNotNull(
            buildFeaturedSection(
                specialNodes,
                previouslyOrderedNode = previouslyOrderedNode(brandToken),
                collectionsNode = collectionsNode(brandToken),
                aboutNode = aboutNode(clientSize),
            ),
            buildSection(
                PREORDER_SECTION_DISPLAY_NAME_KEY,
                SectionType.PREORDER,
                preorderCategories,
                useSduiNodeType = useSduiNodeType,
            ),
            buildSection(
                atsSectionDisplayNameKey,
                SectionType.AVAILABLE_TO_SHIP,
                navigationData.categoryNodes,
                useSduiNodeType = useSduiNodeType,
                leadingNode = desktopLeadingNode(clientSize, specialNodes, navigationData.scopedTabKey),
            ),
        )

        // Mark every node carrying the resolved selection key (All Products can render in two sections); clients
        // derive the expansion path themselves.
        val selectedKey = BrandPageNavigationSelector.resolveSelectedKey(
            categoryKey = selectedCategoryKey,
            query = query,
            availableKeys = sections.flatMap { it.nodes }.flatMap(::nodeKeys).toSet(),
            tabKeys = specialNodes.mapNotNullToSet { it.key },
        )

        val imagedFilterKeys = navigationData.specialCategories.drop(1).mapNotNull { it.filterKey } +
            navigationData.categoryNodes.flatMap(::collectFilterKeys) +
            preorderCategories.flatMap(::collectFilterKeys)
        val imageByFilterKey = brandCatnavNodeImageFetcher.getNodeImages(brandToken, imagedFilterKeys)

        val isCategoryRailAvailable = BrandPageCategoryRailResolver.isAvailable(
            clientSize = clientSize,
            categoryKey = selectedCategoryKey,
            query = query,
            scopedTabKey = navigationData.scopedTabKey,
            sections = sections,
        )
        val railCollapseDecision = brandPageCategoryRailCollapseResolver.resolve(
            sessionData = sessionDataProvider.get(),
            clientSize = clientSize,
            query = query,
            isCategoryRailAvailable = isCategoryRailAvailable,
            catalogProductCount = navigationData.specialCategories
                .firstOrNull { it.filterKey == BrandPageNavigationSelector.DEFAULT_SELECTED_KEY }
                ?.productCount,
            railCategoryNodeCount = navigationData.categoryNodes.size + preorderCategories.size,
        )

        return GetBrandCategoryNavigationResponse(
            sections = sections.map { section ->
                section.copy(nodes = section.nodes.map { decorateNode(it, imageByFilterKey, selectedKey) })
            },
            shouldShowVerticalImage = shouldShowVerticalImageChecker.shouldShowVerticalImageEvaluate(brandToken),
            isCategoryRailAvailable = isCategoryRailAvailable,
            isCategoryRailClosedByDefault = railCollapseDecision.isClosedByDefault,
            settingsToAssignOnCategoryRailView = railCollapseDecision.settingsToAssignOnView,
        )
    }

    private fun withWeeklyBadge(node: BrandPageNavigationNode, subsetCount: ResultsSubsetCount?): BrandPageNavigationNode {
        val weeklyCount = subsetCount?.count ?: return node
        return node.copy(
            badgeText = NewArrivalsCountFormatter.capped(weeklyCount),
            badgeCount = weeklyCount,
        )
    }

    private fun nodeKeys(node: BrandPageNavigationNode): List<String> {
        return listOfNotNull(node.key) + node.children.flatMap(::nodeKeys)
    }

    private fun decorateNode(
        node: BrandPageNavigationNode,
        imageByFilterKey: Map<String, Image>,
        selectedKey: String?,
    ): BrandPageNavigationNode {
        val withImage = imageByFilterKey[node.key]?.let { node.copy(image = it) } ?: node
        return withImage.copy(
            isSelected = selectedKey != null && withImage.key == selectedKey,
            children = withImage.children.map { decorateNode(it, imageByFilterKey, selectedKey) },
        )
    }

    private fun collectFilterKeys(node: BrandPageCategoryNavigationNode): List<String> {
        return listOfNotNull(node.filterKey) + node.children.flatMap(::collectFilterKeys)
    }

    // Previously Ordered renders for retailers with at least one delivered order from this brand. Its count = number of
    // distinct products the retailer has previously ordered from the brand; its image = most recently purchased
    // product's image.
    private fun previouslyOrderedNode(brandToken: Token<BRAND>): BrandPageNavigationNode? {
        val retailerToken = sessionDataProvider.get()?.retailerToken ?: return null
        val summary = buyItAgainRecommenderService.getPreviouslyOrderedSummary(retailerToken, brandToken)
        if (summary.productCount == 0L) return null
        return metaNode(
            BrandPageNavigationSelector.PREVIOUSLY_ORDERED_NODE_KEY,
            PREVIOUSLY_ORDERED_DISPLAY_NAME_KEY,
            PREVIOUSLY_ORDERED,
            image = summary.mostRecentlyPurchasedImage,
            resultCountText = summary.productCount.toString(),
        )
    }

    // Collections renders when the brand has at least one published collection visible to the viewer. Its count
    // matches the brand page's collection metadata endpoint (published, non-empty, visibility-filtered); its image
    // is read live from the first (by ordering) of those visible collections, so a collection the retailer can't
    // see never supplies the image.
    private fun collectionsNode(brandToken: Token<BRAND>): BrandPageNavigationNode? {
        val summary = brandPublishedCollectionsService.getPublishedCollectionsSummary(brandToken)
        if (summary.count == 0L) return null
        return metaNode(
            BrandPageNavigationSelector.COLLECTIONS_NODE_KEY,
            COLLECTIONS_DISPLAY_NAME_KEY,
            COLLECTIONS,
            image = summary.collectionImage,
            resultCountText = summary.count.toString(),
        )
    }

    private fun isPreorderTabEnabled(): Boolean {
        return RetailerSessionData.fromSessionData(sessionDataProvider.get())
            ?.let { settings.get(it, BRAND_PAGE_PREORDER_TAB_261026) }
            ?: false
    }

    // About is a desktop-only node; it renders last in the Featured section.
    private fun aboutNode(clientSize: ClientSize): BrandPageNavigationNode? {
        if (clientSize != ClientSize.DESKTOP) return null
        return metaNode(BrandPageNavigationSelector.ABOUT_NODE_KEY, ABOUT_NODE_DISPLAY_NAME_KEY, ABOUT)
    }

    private fun desktopLeadingNode(
        clientSize: ClientSize,
        specialNodes: List<BrandPageNavigationNode>,
        scopedTabKey: String?,
    ): BrandPageNavigationNode? {
        if (clientSize != ClientSize.DESKTOP) return null
        val allProductsNode = specialNodes.firstOrNull() ?: return null
        val scopedTabNode = scopedTabKey?.let { key -> specialNodes.firstOrNull { it.key == key } }
        return scopedTabNode?.copy(displayName = allProductsNode.displayName) ?: allProductsNode
    }

    private fun buildFeaturedSection(
        specialNodes: List<BrandPageNavigationNode>,
        previouslyOrderedNode: BrandPageNavigationNode?,
        collectionsNode: BrandPageNavigationNode?,
        aboutNode: BrandPageNavigationNode?,
    ): NavigationSection? {
        val nodes = BrandPageFeaturedNodesOrderer.order(
            specialNodes = specialNodes,
            previouslyOrderedNode = previouslyOrderedNode,
            collectionsNode = collectionsNode,
            aboutNode = aboutNode,
            isMobileApp = actionScopedRequestInformation.getIfInScope()?.isMobileApp == true,
        )
        if (nodes.isEmpty()) return null
        return NavigationSection(
            displayName = stringTranslator.get(FEATURED_SECTION_DISPLAY_NAME_KEY),
            sectionType = SectionType.FEATURED,
            nodes = nodes,
        )
    }

    private fun buildSection(
        displayNameKey: String,
        sectionType: SectionType,
        sourceNodes: List<BrandPageCategoryNavigationNode>,
        useSduiNodeType: Boolean,
        leadingNode: BrandPageNavigationNode? = null,
    ): NavigationSection? {
        if (sourceNodes.isEmpty()) return null
        return NavigationSection(
            displayName = stringTranslator.get(displayNameKey),
            sectionType = sectionType,
            // Top-level nodes (ATS C2, Preorder seasons) are shortcuts; their descendants are not.
            nodes = listOfNotNull(leadingNode) + sourceNodes.map {
                BrandPageNavigationNodeMapper.toNode(it, renderAsShortcut = true, useSduiNodeType = useSduiNodeType)
            },
        )
    }

    private fun metaNode(
        key: String,
        displayNameKey: String,
        nodeType: BrandPageNavigationNode.NodeType,
        image: Image? = null,
        resultCountText: String? = null,
    ): BrandPageNavigationNode {
        return BrandPageNavigationNode(
            key = key,
            displayName = stringTranslator.get(displayNameKey),
            nodeType = nodeType,
            renderAsShortcut = false,
            image = image,
            resultCountText = resultCountText,
        )
    }
}
