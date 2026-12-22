package com.faire.layout.logged_out_store_type_page

import com.faire.category.CategoryTree
import com.faire.common.getRelative
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getFirstImageByTags
import com.faire.core.protos.getUniqueDisplayName
import com.faire.images.ImageTags.CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG
import com.faire.layout.LayoutPriorities
import com.faire.layout.OnClickEventNames
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.layout_enrichment.CategoryCtaLinkUtil
import com.faire.layout_compiler.typedRequest
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryTile
import com.faire.proto.data.ComponentLoggingData
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.Placement.TOP
import com.faire.proto.data.LayoutElement.Platform.WEB
import com.faire.proto.data.LayoutElement.Type.CATEGORY_NAV_TILE_CAROUSEL
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LoggedOutStoreTypePageLayoutRequest
import com.faire.seo.category_meta_tags.lowercaseWhenNotGerman
import com.faire.taxonomy.GoogleStoreTypeCategoryMappingProvider
import com.faire.taxonomy.GoogleStoreTypeTopC1Resolver
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_C2_TILES = 6

// Best-effort target, not a render gate: when the eligible pool is smaller the carousel still renders
// (down to minTileOverride = 1) and we emit a warn log so under-filled store types are visible.
private const val SOFT_MIN_C2_TILES = 5

private val logger = Logger.getLogger(ProductArea.LOGGED_OUT_RETAILERS)

/**
 * Global recommender that contributes the C2 subcategory carousel to the logged-out store-type landing page.
 *
 * The carousel is a `CATEGORY_NAV_TILE_CAROUSEL` whose tiles come from the ordered candidate pool built by
 * [LoggedOutStoreTypePageSubcategoryCarouselOrdering.orderedC2Candidates]: the Dynamo `C2` rank list entries
 * under the top mapped C1, then the remaining C2 children of that C1 in navigation-tree order, and — only
 * when those cannot fill the carousel — the Dynamo-ranked C2s under other C1s followed by the C2 children of
 * the remaining mapped C1s. Up to six valid tiles are included, targeting at least [SOFT_MIN_C2_TILES] unique
 * C2s.
 *
 * The `nux_google_store_type_to_category_mapping` Dynamo values are category **urlIds**, not category path
 * identifiers, so the top C1 is the highest-ranked mapped C1 on the page's tree, resolved via
 * [GoogleStoreTypeTopC1Resolver.findTopC1Category] (the same path the sibling store-type recommenders use).
 *
 * The component renders horizontal landscape tiles and does not flex to portrait imagery, so we only accept
 * the curated logged-out landscape nav image. C2s without a matching curated landscape image or without a CTA
 * link are dropped (the cap is applied AFTER filtering, so sparse imagery on early-ranked C2s does not yield
 * an undersized carousel). The carousel title is sourced from a locale-aware display name resolved via
 * [GoogleStoreTypeSlugResolver].
 */
@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LoggedOutStoreTypePageSubcategoryCarouselRecommender @Inject internal constructor(
    private val googleStoreTypeCategoryMappingProvider: GoogleStoreTypeCategoryMappingProvider,
    private val googleStoreTypeTopC1Resolver: GoogleStoreTypeTopC1Resolver,
    private val categoryCtaLinkUtil: CategoryCtaLinkUtil,
    private val stringTranslator: StringTranslator,
    private val googleStoreTypeSlugResolver: GoogleStoreTypeSlugResolver,
) : GlobalLayoutRecommender() {

    // Three opt-outs from the LayoutElementRecommender defaults:
    //   * `shuffleTokens = false` — the Dynamo-rank-then-nav-tree ordering above is curated; the default
    //     true would Gaussian-shuffle tokens at runtime on LOGGED_OUT_STORE_TYPE_PAGE (the displayPage
    //     gate inside maybeShuffleTokensInLayoutElement only excludes CATEGORY_PAGE). Same opt-out as
    //     LoggedOutCategoryPageTopC3InC1GlobalRecommender, the analogous CATEGORY_NAV_TILE_CAROUSEL
    //     recommender.
    //   * `populateTokenBasedLayoutData = false` — this recommender writes `layoutElementData` directly
    //     in `updateOrRemoveElement`, so the default true would drive CategoryLayoutElementDataPopulator
    //     into its unsupported displayPage branch on every request. There is no precedent of the exact
    //     same shape on this surface; other recommenders that populate `layoutElementData` directly
    //     (e.g. LoggedOutCategoryPageRankedShopByC2GlobalRecommender,
    //     ShowroomCategoryPageAppCategoryTilesGlobalRecommender) opt out for the same reason despite
    //     using different LayoutElement types.
    //   * `minTileOverride = 1` — `RecommenderDataFilter.filterIfInsufficientElements` gates carousels by
    //     `tokens.size + layoutElementData.size >= minTileOverride`, and the default falls back to the
    //     production `LAYOUT_ELEMENT_DATA_MIN_LIMIT = 5`. Because we set BOTH `tokens` and
    //     `layoutElementData` to the same N tiles, the implicit threshold is `2N >= 5`, which silently
    //     drops 1- and 2-tile carousels even though `if (tiles.isEmpty()) return null` already gates the
    //     empty case. Mirrors LoggedOutCategoryPageSubcategoriesImageFanTileNavigationRecommender for
    //     the same reason: any non-empty result here is intended to render.
    override val config = RecommenderConfig(
        shuffleTokens = false,
        populateTokenBasedLayoutData = false,
        minTileOverride = 1,
    )

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = CATEGORY_NAV_TILE_CAROUSEL,
                placement = TOP,
                platform = WEB,
                priority = LayoutPriorities.C1_TO_C2_VISUAL_NAV,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<LoggedOutStoreTypePageLayoutRequest>() ?: return null
        val slug = request.googleStoreTypeSlug?.takeIf { it.isNotBlank() } ?: return null
        // Bail before touching Dynamo when the slug does not resolve to a real Google store type. The compiler
        // populates `loggedOutGoogleStoreType` via GoogleStoreTypeSlugResolver (in-memory Redis-cached on the
        // hot path) during setAdditionalContext, so this gate is essentially free. Without it, arbitrary
        // ≤128-char slugs on this public, anonymous-shopper + crawler endpoint would each trigger a Redis
        // miss + Dynamo Query + cached empty-map write through GoogleStoreTypeCategoryMappingProvider.
        val googleStoreType = context.loggedOutGoogleStoreType ?: return null

        val navigationTree = context.navigationTree
        val topC1Category =
            googleStoreTypeTopC1Resolver.findTopC1Category(googleStoreType, navigationTree) ?: return null
        val topC1PathIdentifier = topC1Category.pathIdentifier?.takeIf { it.isNotBlank() } ?: return null

        // Dynamo partition keys are the canonical Google store type (e.g. "Clothing store"), not the URL slug.
        val categoriesByLevel = googleStoreTypeCategoryMappingProvider.getAllCategoriesForStoreType(googleStoreType)
        val candidates = LoggedOutStoreTypePageSubcategoryCarouselOrdering.orderedC2Candidates(
            navigationTree = navigationTree,
            topC1Category = topC1Category,
            categoriesByLevel = categoriesByLevel,
        )

        val tiles = candidates
            .asSequence()
            .mapNotNull { c2 -> buildCategoryTileData(navigationTree, c2) }
            .take(MAX_C2_TILES)
            .toList()

        if (tiles.isEmpty()) {
            return null
        }

        // Best-effort target: warn only when the carousel renders but couldn't reach SOFT_MIN_C2_TILES. The
        // fully-suppressed (zero-tile) case returns above and is intentionally not logged here — it is the
        // expected outcome for store types with no renderable C2s, not an under-fill worth flagging.
        if (tiles.size < SOFT_MIN_C2_TILES) {
            logger.warn(
                "SubcategoryCarousel: under-filled after candidate expansion",
                mapOf(
                    "localeKey" to context.localeKey,
                    "googleStoreTypeSlug" to slug,
                    "googleStoreType" to googleStoreType,
                    "topC1PathIdentifier" to topC1PathIdentifier,
                    "tileCount" to tiles.size,
                    "candidateCount" to candidates.size,
                ),
            )
        }

        val displayName = googleStoreTypeSlugResolver.findLocalizedDisplayName(
            slug = slug,
            localeKey = context.localeKey,
        ) ?: return null

        val mainText = stringTranslator.get(
            "layout.logged_out_store_type_page.subcategory_carousel.title",
            mapOf("storeTypeName" to displayName.lowercaseWhenNotGerman(context.localeKey)),
        )

        // Merge into the compiler-prepared placeholder so the compiler-set `displayPage`, `identifier`, and
        // `recommenderClassName` are preserved.
        return layoutElement.copy(
            mainText = mainText,
            onClickEventName = OnClickEventNames.LOGGED_OUT_STORE_TYPE_PAGE_SUBCATEGORY_CAROUSEL,
            secondaryIdentifier = slug,
            categoryPageIdentifier = topC1PathIdentifier,
            tokens = tiles.mapNotNull { it.categoryTile?.categoryPathIdentifier },
            layoutElementData = tiles,
            loggingData = ComponentLoggingData(
                componentContainerDefinition = null, // Does not contain product or brand tiles
            ),
        )
    }

    private fun buildCategoryTileData(navigationTree: CategoryTree, c2: Category): LayoutElementData? {
        val pathId = c2.pathIdentifier ?: return null
        // The carousel is a horizontal landscape component and won't flex to portrait imagery, so we only
        // accept the curated logged-out landscape nav image. Skip any C2 missing that asset.
        val image = c2.getFirstImageByTags(listOf(CURATED_LOGGED_OUT_CATEGORY_LANDSCAPE_NAV_IMAGE_TAG))
            ?: return null

        val pathCategories = navigationTree.findPathCategoriesByPathIdentifier(pathId)
        val ctaLink = categoryCtaLinkUtil.getCtaLinkUrl(pathCategories)?.getRelative() ?: return null

        return LayoutElementData(
            categoryTile = CategoryTile(
                name = c2.getUniqueDisplayName(),
                urlId = c2.urlId,
                categoryPathIdentifier = pathId,
                ctaLink = ctaLink,
                image = image,
                // SDUIImageTileConverter maps null/UNKNOWN to PORTRAIT_TILE on web; the curated landscape
                // assets above would render in portrait style. RECTANGLE_WITH_ROUNDED_CORNERS maps to
                // LANDSCAPE_IMAGE_CUTOUT, matching CategoryLayoutElementDataPopulator's analogous landscape
                // carousel.
                variant = CategoryTile.CategoryTileVariant.RECTANGLE_WITH_ROUNDED_CORNERS,
            ),
        )
    }
}
