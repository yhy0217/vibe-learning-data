package com.faire.layout.browse_landing_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers
import com.faire.category.CategoryPathIdentifiers.APPAREL_PREORDER
import com.faire.category.CategoryPathIdentifiers.SHOWROOM
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_BABY
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_FOOTWEAR
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_KIDS
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_MEN
import com.faire.category.CategoryPathIdentifiers.SHOWROOM_WOMEN
import com.faire.category.CategoryTree
import com.faire.category.CategoryUrlIds.C1_APPAREL
import com.faire.category.CategoryUrlIds.C1_FOOTWEAR
import com.faire.category.CategoryUrlIds.C1_KIDS_BABY
import com.faire.category.CategoryUrlIds.C1_MEN
import com.faire.category.CategoryUrlIds.C1_WOMEN
import com.faire.common.getRelative
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.layout.OnClickEventNames.BROWSE_LANDING_PAGE_C1_TO_C2_IMAGE_FAN_NAVIGATION
import com.faire.layout.browse_landing_page.BrowseTabC1Links
import com.faire.layout.browse_landing_page.BrowseTabCategoryBatchRanker
import com.faire.layout.browse_landing_page.BrowseTabRemovalTreatmentResolver
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtils
import com.faire.layout.browse_landing_page.BrowseTabTileGridUtils.Companion.MAX_RENDERED_TILES
import com.faire.layout.browse_landing_page.BrowseTabTopGridImages
import com.faire.layout.server_driven_ui_converters.utils.SDUIComponentContainerFactory
import com.faire.layout.server_driven_ui_page_composers.BrowseTabComponentOrdererUtil
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.layout_compiler.layout_enrichment.VisualNavCategoryTileResolver
import com.faire.localization.StringTranslator
import com.faire.navigation.ApparelRetailersOnCoreTreeAssignmentRecorder
import com.faire.navigation.cards.NavigationSurfaceC1s
import com.faire.producers.api.Produces
import com.faire.proto.data.Action
import com.faire.proto.data.Category
import com.faire.proto.data.Component
import com.faire.proto.data.NavigateAction
import com.faire.proto.data.Tile
import com.faire.recommendations.CategoryRecommendationHelper
import com.faire.recommendations.RecommenderRetailer
import com.faire.recommendations.fromLayoutRetailer
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_FETCHED_C2S_PER_C1 = 8
private const val SHOP_ALL_STRING_KEY = "categories.shop_all"

@Singleton
@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
class BrowseTabC1C2ComponentsProducerRecommender @Inject internal constructor(
    private val categoryRecommendationHelper: CategoryRecommendationHelper,
    private val visualNavCategoryTileResolver: VisualNavCategoryTileResolver,
    private val categoryCtaLinkUtil: CategoryCtaLinkUtil,
    private val browseTabTileGridUtils: BrowseTabTileGridUtils,
    private val stringTranslator: StringTranslator,
    private val browseTabComponentOrdererUtil: BrowseTabComponentOrdererUtil,
    private val browseTabCategoryBatchRanker: BrowseTabCategoryBatchRanker,
    private val browseTabRemovalTreatmentResolver: BrowseTabRemovalTreatmentResolver,
    private val discoverySpeedBundleH127XpResolver: DiscoverySpeedBundleH127XpResolver,
    private val apparelRetailersOnCoreTreeAssignmentRecorder: ApparelRetailersOnCoreTreeAssignmentRecorder,
) : ComponentProducerRecommender<BrowseTabC1C2ComponentUpdatedData>() {

    @Produces
    fun produces(context: LayoutCompilerContext): RecommenderData? {
        return produced(context) {
            val retailer = context.retailer?.let { RecommenderRetailer.fromLayoutRetailer(it) } ?: return@produced null
            apparelRetailersOnCoreTreeAssignmentRecorder.recordAssignment(retailer.token)
            val tree = context.navigationTree

            val c1Groups = if (isDiscoverySpeedBundleEnabled(context)) {
                produceBatchedC1Groups(tree = tree, retailer = retailer)
            } else {
                produceSequentialC1Groups(tree = tree, retailer = retailer)
            }

            if (c1Groups.isEmpty()) return@produced null

            BrowseTabC1C2ComponentUpdatedData(
                identifier = null,
                onClickEventName = BROWSE_LANDING_PAGE_C1_TO_C2_IMAGE_FAN_NAVIGATION,
                type = ComponentType.CATEGORY_TILE_GRID,
                categoryGroups = c1Groups,
            )
        }
    }

    private fun isDiscoverySpeedBundleEnabled(context: LayoutCompilerContext): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return false
        return discoverySpeedBundleH127XpResolver.isWave1Active(
            retailerSessionData = retailerSessionData,
            recordAssignment = true,
        )
    }

    private fun produceBatchedC1Groups(
        tree: CategoryTree,
        retailer: RecommenderRetailer,
    ): List<C1GroupData> {
        val visibleC1s = BrowseTabC1Links.resolveVisibleBrowseTabC1s(tree)
        if (visibleC1s.isEmpty()) return listOf()

        val preparedByC1Path = buildMap {
            for (c1NavNode in visibleC1s) {
                val prepared = prepareC1Candidates(tree = tree, c1NavNode = c1NavNode) ?: continue
                put(prepared.c1Path, prepared)
            }
        }

        val allCandidates = buildList {
            addAll(visibleC1s)
            for (prepared in preparedByC1Path.values) {
                addAll(prepared.rankableC2s)
            }
        }
        val requestRanker = browseTabCategoryBatchRanker.createRequestRanker(
            retailer = retailer,
            candidateCategories = allCandidates,
        )

        val rankedC1s = requestRanker.rankC1s(visibleC1s)
        return rankedC1s.mapNotNull { c1NavNode ->
            val c1Path = c1NavNode.pathIdentifier ?: return@mapNotNull null
            val prepared = preparedByC1Path[c1Path] ?: return@mapNotNull null
            val rankedCategories = requestRanker.rankC2s(
                categories = prepared.rankableC2s,
                maxCategories = MAX_FETCHED_C2S_PER_C1,
            )
            buildC1GroupData(prepared = prepared, rankedCategories = rankedCategories)
        }
    }

    private fun produceSequentialC1Groups(
        tree: CategoryTree,
        retailer: RecommenderRetailer,
    ): List<C1GroupData> {
        val rankedC1s = browseTabComponentOrdererUtil.rankC1Categories(
            candidateCategories = BrowseTabC1Links.resolveVisibleBrowseTabC1s(tree),
            recommenderRetailer = retailer,
            navigationTree = tree,
            categoryRecommendationHelper = categoryRecommendationHelper,
            sourceName = getRecommenderClassName(),
        )

        return rankedC1s.mapNotNull { c1NavNode ->
            val prepared = prepareC1Candidates(tree = tree, c1NavNode = c1NavNode) ?: return@mapNotNull null
            val rankedCategories = categoryRecommendationHelper.rankCategoriesForRetailerEmbeddingBased(
                categories = prepared.rankableC2s,
                retailer = retailer,
                sourceName = getRecommenderClassName(),
                useV2 = true,
                categoryTree = tree,
                maxCategories = MAX_FETCHED_C2S_PER_C1,
                fallback = { prepared.rankableC2s.take(MAX_FETCHED_C2S_PER_C1) },
            )
            buildC1GroupData(prepared = prepared, rankedCategories = rankedCategories)
        }
    }

    private fun prepareC1Candidates(
        tree: CategoryTree,
        c1NavNode: Category,
    ): PreparedC1Candidates? {
        val c1Path = c1NavNode.pathIdentifier ?: return null
        val c1UrlId = c1NavNode.urlId ?: return null
        val c1DisplayName = c1NavNode.name ?: return null
        val c1Category = tree.findCategoryByPathIdentifier(c1Path) ?: return null

        val injectedPreorderAndShowroomSpecs = injectedPreorderAndShowroomTileSpecs(c1UrlId)
        val injectedPreorderAndShowroomCategories = injectedPreorderAndShowroomSpecs
            .mapNotNull { tree.findCategoryByPathIdentifier(it.pathIdentifier) }
        val candidateCategories = c1Category.subCategories + injectedPreorderAndShowroomCategories
        val rankableC2s = candidateCategories.filterNot { c2 ->
            c2.pathIdentifier?.let(CategoryPathIdentifiers::isMerchandisingNodePathIdentifier) ?: false
        }

        return PreparedC1Candidates(
            c1Path = c1Path,
            c1DisplayName = c1DisplayName,
            injectedPreorderAndShowroomSpecs = injectedPreorderAndShowroomSpecs,
            rankableC2s = rankableC2s,
        )
    }

    private fun buildC1GroupData(
        prepared: PreparedC1Candidates,
        rankedCategories: List<Category>,
    ): C1GroupData? {
        val injectedPreorderAndShowroomSpecByPath =
            prepared.injectedPreorderAndShowroomSpecs.associateBy { it.pathIdentifier }
        val tiles = rankedCategories.mapNotNull { it.pathIdentifier }
            .map { pathId ->
                injectedPreorderAndShowroomSpecByPath[pathId] ?: BrowseTabTileSpec(pathIdentifier = pathId)
            }
        if (tiles.isEmpty()) return null

        return C1GroupData(
            c1PathIdentifier = prepared.c1Path,
            c1DisplayName = prepared.c1DisplayName,
            tiles = tiles,
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: BrowseTabC1C2ComponentUpdatedData,
        batch: TileBatch,
    ): List<Component> {
        val isInTreatment = browseTabRemovalTreatmentResolver.isInTreatment(context)
        return data.categoryGroups.mapNotNull { categoryGroup ->
            if (isInTreatment) {
                buildCategoryGridComponent(context, categoryGroup)
            } else {
                buildGridComponent(context, categoryGroup)
            }
        }
    }

    private fun buildGridComponent(context: LayoutCompilerContext, c1GroupData: C1GroupData): Component? {
        val c1 = context.navigationTree.findCategoryByPathIdentifier(c1GroupData.c1PathIdentifier) ?: return null

        val tiles = buildRenderedTiles(context, c1, c1GroupData) { tile, position ->
            browseTabTileGridUtils.buildNavigationTile(
                instanceIdentifier = tile.pathIdentifier,
                tilePosition = position,
                firstImageUrl = tile.imageUrl,
                displayText = tile.name,
                onClick = tile.onClick,
            )
        }

        if (tiles.isEmpty()) return null

        return browseTabTileGridUtils.buildBrowseTabGrid(
            titleContent = c1GroupData.c1DisplayName,
            tiles = tiles,
            loggingData = componentLoggingSpec(context, c1GroupData),
            ctaLink = categoryCtaLinkUtil.getCtaLinkUrl(categories = listOf(c1))?.getRelative(),
        )
    }

    private fun buildCategoryGridComponent(context: LayoutCompilerContext, c1GroupData: C1GroupData): Component? {
        val c1 = context.navigationTree.findCategoryByPathIdentifier(c1GroupData.c1PathIdentifier) ?: return null
        val shopAllLink = categoryCtaLinkUtil.getCtaLinkUrl(categories = listOf(c1))?.getRelative()
        val shopAllSlots = if (shopAllLink != null) 1 else 0
        val subcategoryTiles = buildRenderedTiles(
            context = context,
            c1 = c1,
            c1GroupData = c1GroupData,
            reservedSlots = shopAllSlots,
        ) { tile, position ->
            browseTabTileGridUtils.buildCategoryTile(
                instanceIdentifier = tile.pathIdentifier,
                tilePosition = position,
                imageUrl = tile.imageUrl,
                displayText = tile.name,
                onClick = tile.onClick,
                isMobileApp = context.requestInformation.isMobileApp,
            )
        }

        if (subcategoryTiles.isEmpty()) return null

        val shopAllTile = shopAllLink?.let { link ->
            browseTabTileGridUtils.buildCategoryTile(
                instanceIdentifier = c1GroupData.c1PathIdentifier,
                tilePosition = 0,
                imageUrl = browseTabTileGridUtils.getCategoryImageUrl(
                    navigationTree = context.navigationTree,
                    categoryPathIdentifier = c1GroupData.c1PathIdentifier,
                    fallbackImageUrl = BrowseTabTopGridImages.placeholderImage,
                ),
                displayText = stringTranslator.get(SHOP_ALL_STRING_KEY),
                onClick = listOf(Action(navigate = NavigateAction(link = link))),
                isMobileApp = context.requestInformation.isMobileApp,
            )
        }

        return browseTabTileGridUtils.buildBrowseTabGrid(
            titleContent = c1GroupData.c1DisplayName,
            tiles = listOfNotNull(shopAllTile) + subcategoryTiles,
            loggingData = componentLoggingSpec(context, c1GroupData),
            numColumns = BrowseTabTileGridUtils.CATEGORY_TILE_NUM_COLUMNS,
            bottomSpacing = BrowseTabTileGridUtils.CATEGORY_TILE_BOTTOM_SPACING,
        )
    }

    private fun componentLoggingSpec(
        context: LayoutCompilerContext,
        c1GroupData: C1GroupData,
    ): SDUIComponentContainerFactory.ComponentLoggingSpec = SDUIComponentContainerFactory.ComponentLoggingSpec(
        componentName = getRecommenderClassName(),
        componentInstanceIdentifier = c1GroupData.c1PathIdentifier,
        requiredForPageLoadAnalytics = false,
        requestId = context.requestId,
    )

    private fun buildRenderedTiles(
        context: LayoutCompilerContext,
        c1: Category,
        c1GroupData: C1GroupData,
        reservedSlots: Int = 0,
        toTile: (ResolvedTile, Int) -> Tile,
    ): List<Tile> {
        // Fetch MAX_FETCHED_C2S_PER_C1 tiles but only render up to MAX_RENDERED_TILES tiles
        // the extra 2 tiles are fetched as a fallback in case there is a randering issue with any tile
        return c1GroupData.tiles
            .asSequence()
            .mapNotNull { resolveTile(context, c1, it) }
            .take(MAX_RENDERED_TILES - reservedSlots)
            .mapIndexed { index, tile -> toTile(tile, reservedSlots + index) }
            .toList()
    }

    private fun resolveTile(
        context: LayoutCompilerContext,
        c1: Category,
        tileSpec: BrowseTabTileSpec,
    ): ResolvedTile? {
        val tileCategory = context.navigationTree.findCategoryByPathIdentifier(tileSpec.pathIdentifier) ?: return null
        // Injected Showroom tiles carry a localized title override (e.g. "Showroom Women"); regular
        // C2 tiles resolve their name from the category itself.
        val tileName = tileSpec.titleOverride
            ?: visualNavCategoryTileResolver.getName(
                navigateToCategory = tileCategory,
                navigateFromCategory = c1,
                navigationTree = context.navigationTree,
            ) ?: return null
        val ctaLinkUrl = categoryCtaLinkUtil.getCtaLinkUrl(
            categories = context.navigationTree.findPathCategoriesByPathIdentifier(tileSpec.pathIdentifier),
        ) ?: return null

        return ResolvedTile(
            pathIdentifier = tileSpec.pathIdentifier,
            name = tileName,
            imageUrl = browseTabTileGridUtils.getCategoryImageUrl(
                navigationTree = context.navigationTree,
                navigateToCategory = tileCategory,
                navigateFromCategory = c1,
            ),
            onClick = listOf(Action(navigate = NavigateAction(link = ctaLinkUrl.getRelative()))),
        )
    }

    /**
     * Tiles injected into [c1UrlId]'s grid: the Showroom subcategory tile(s) (each pointing at its
     * real sublevel Showroom category with a localized title override) followed by Preorder Apparel.
     * Empty for non-injectable C1s. These are ranked alongside the C1's real C2 subcategories.
     */
    private fun injectedPreorderAndShowroomTileSpecs(c1UrlId: String): List<BrowseTabTileSpec> {
        if (c1UrlId !in NavigationSurfaceC1s.URL_IDS_WITH_SHOWROOM_AND_PREORDER_INJECTION) return listOf()
        val showroomTiles = BrowseTabInjectedTiles.showroomTilesFor(c1UrlId).map { spec ->
            BrowseTabTileSpec(
                pathIdentifier = spec.pathIdentifier,
                titleOverride = spec.titleKey?.let { stringTranslator.get(it) },
            )
        }
        return showroomTiles + BrowseTabTileSpec(pathIdentifier = APPAREL_PREORDER)
    }
}

private data class PreparedC1Candidates(
    val c1Path: String,
    val c1DisplayName: String,
    val injectedPreorderAndShowroomSpecs: List<BrowseTabTileSpec>,
    val rankableC2s: List<Category>,
)

private data class ResolvedTile(
    val pathIdentifier: String,
    val name: String,
    val imageUrl: String?,
    val onClick: List<Action>,
)

data class C1GroupData(
    val c1PathIdentifier: String,
    val c1DisplayName: String,
    val tiles: List<BrowseTabTileSpec>,
)

/**
 * A single tile in a browse-tab C1×C2 grid. A tile is named after (unless [titleOverride] is set),
 * navigates to, and shows the image of one category ([pathIdentifier]). [titleOverride] carries the
 * localized title for injected Showroom subcategory tiles (e.g. "Showroom Women") whose category
 * display name ("Women") would otherwise collide with the C1's real subcategory tiles.
 */
data class BrowseTabTileSpec(
    val pathIdentifier: String,
    val titleOverride: String? = null,
)

/**
 * Per-C1 definition of which Showroom subcategory tiles are injected into the browse-tab C1×C2 grid,
 * and the localized string key for each tile's title. Each tile points at its real sublevel Showroom
 * category so navigation and image resolve naturally:
 *  - Women / Men / Footwear inject their single Showroom subcategory.
 *  - Kids & Baby injects both the Kids and the Baby Showroom subcategories.
 *  - Apparel injects the top-level Showroom (no title override — its name resolves to "Showroom").
 *
 * Preorder Apparel is injected separately by the recommender and is not part of this map.
 */
internal object BrowseTabInjectedTiles {
    data class ShowroomTileSpec(val pathIdentifier: String, val titleKey: String?)

    private val SHOWROOM_TILES_BY_C1: Map<String, List<ShowroomTileSpec>> = mapOf(
        C1_APPAREL to listOf(ShowroomTileSpec(SHOWROOM, titleKey = null)),
        C1_WOMEN to listOf(ShowroomTileSpec(SHOWROOM_WOMEN, "browse_landing_page.c1c2.showroom_women")),
        C1_MEN to listOf(ShowroomTileSpec(SHOWROOM_MEN, "browse_landing_page.c1c2.showroom_men")),
        C1_FOOTWEAR to listOf(ShowroomTileSpec(SHOWROOM_FOOTWEAR, "browse_landing_page.c1c2.showroom_footwear")),
        C1_KIDS_BABY to listOf(
            ShowroomTileSpec(SHOWROOM_KIDS, "browse_landing_page.c1c2.showroom_kids"),
            ShowroomTileSpec(SHOWROOM_BABY, "browse_landing_page.c1c2.showroom_baby"),
        ),
    )

    fun showroomTilesFor(c1UrlId: String): List<ShowroomTileSpec> = SHOWROOM_TILES_BY_C1[c1UrlId].orEmpty()
}

data class BrowseTabC1C2ComponentUpdatedData(
    override val recommenderClassName: String? = null,
    override val identifier: String?,
    override val onClickEventName: String?,
    override val type: ComponentType,
    val categoryGroups: List<C1GroupData>,
) : RecommenderData
