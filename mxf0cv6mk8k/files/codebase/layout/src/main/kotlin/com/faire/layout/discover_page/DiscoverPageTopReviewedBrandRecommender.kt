package com.faire.layout.discover_page

import com.faire.brand.reviews.BrandReviewSummaryFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.enrichment.search.SuggestedBrandCTATextFormatter
import com.faire.events.DataFetchIdentifiers
import com.faire.layout.LeanProductTilesWithBrands
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.layout_compiler.typedRequest
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.settings.ThreeVariantXP
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.filters.SearchFilterKeys
import com.faire.search.producers.SearchPageProductTilesProducerGraph
import com.faire.seo.support.CoreSeoSettings
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.proto.data.RpcProduct as RpcProductProto

private const val MAX_PRODUCTS_PER_BRAND_TILE = 12
private const val SEARCH_PAGE_SIZE = 60L

/**
 * Surfaces a single carousel of products from the highest-rated brand among the discover-page
 * query's search results, when no related brand is resolved by
 * [DiscoverPageRelatedBrandSearchRecommender].
 *
 * Mutually exclusive with the related-brand recommender: bails out as soon as the search
 * response carries a `suggestedBrandToken`. Brand selection runs through
 * [DiscoverFeaturedBrandRanker] with `maxBrands = 1`.
 *
 * The 3-variant experiment [CoreSeoSettings.DISCOVER_PAGE_TOP_REVIEWED_BRAND_052526] decides:
 *   - CONTROL: this recommender returns null; the discover page renders its default hero only.
 *   - VARIANT_2: emits the carousel; the FE renders a condensed hero alongside it.
 *   - VARIANT_3: emits the carousel; the FE renders the regular hero alongside it.
 *
 * The carousel is filled from a brand-filtered follow-up search, so it surfaces up to
 * [MAX_PRODUCTS_PER_BRAND_TILE] of the chosen brand's most query-relevant products even when
 * the brand only had a few products in the page-1 ranked results. Both search calls share the
 * request-scoped producer-graph cache, but use different `filterKeys` so they are two
 * distinct RPCs.
 *
 * Experiment assignment is recorded inside this recommender after the mutual-exclusion check
 * passes (i.e., only for users in the no-related-brand branch where the variant actually
 * changes their experience). The page-1 producer-graph call needed for the mutual-exclusion
 * check is memoized within the request scope — [DiscoverPageRelatedBrandSearchRecommender]
 * already invoked it with the same arguments — so it's a cache hit, not an extra RPC. The
 * brand-filtered follow-up search is gated on the variant being non-CONTROL, so CONTROL users
 * still bail before the only expensive RPC.
 *
 * When the request includes `brandToken`, this recommender returns null without searching.
 */
@Singleton
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageTopReviewedBrandRecommender @Inject constructor(
    private val settings: Settings,
    private val searchPageProductTilesProducerGraph: SearchPageProductTilesProducerGraph,
    private val brandReviewSummaryFetcher: BrandReviewSummaryFetcher,
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val suggestedBrandCTATextFormatter: SuggestedBrandCTATextFormatter,
) : GlobalLayoutRecommender() {
    override val config = RecommenderConfig(shuffleTokens = true, populateTokenBasedLayoutData = false)

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.PRODUCT_TILE_GRID,
                placement = LayoutElement.Placement.ABOVE_TITLE,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.DISCOVER_PAGE_TOP_REVIEWED_BRAND_CAROUSEL,
            ),
        )
    }

    override fun updateOrRemoveElement(
        context: LayoutCompilerContext,
        layoutElement: LayoutElement,
    ): LayoutElement? {
        val request = context.typedRequest<DiscoverPageLayoutRequest>()!!
        if (request.brandToken != null) return null

        val sessionData = context.sessionData
        val query = request.query ?: return null
        val dataFetchIdentifiers = context.dataFetchIdentifiers ?: return null

        val candidatesResponse = searchProducts(
            query = query,
            filterKeys = listOf(),
            pageSize = SEARCH_PAGE_SIZE,
            sessionData = sessionData,
            dataFetchIdentifiers = dataFetchIdentifiers,
            requestInformation = context.requestInformation,
        )
        if (candidatesResponse.suggestedBrandToken != null) return null

        val variant = settings.getAndRecordAssignment(
            sessionData,
            CoreSeoSettings.DISCOVER_PAGE_TOP_REVIEWED_BRAND_052526,
        )
        if (variant == ThreeVariantXP.Bucket.CONTROL) return null

        val candidateTiles = toLeanTiles(candidatesResponse.gridProducts)
            .products[LegacyRenderingConfig.DISCOVER].orEmpty()
        if (candidateTiles.isEmpty()) return null

        val topBrand = pickTopBrand(candidateTiles) ?: return null

        val brandResponse = searchProducts(
            query = query,
            filterKeys = listOf(SearchFilterKeys.BRAND_KEY_PREFIX + topBrand.id),
            pageSize = MAX_PRODUCTS_PER_BRAND_TILE.toLong(),
            sessionData = sessionData,
            dataFetchIdentifiers = dataFetchIdentifiers,
            requestInformation = context.requestInformation,
        )
        if (brandResponse.gridProducts.isEmpty()) return null
        val productTilesData = toLeanTiles(brandResponse.gridProducts)
        val productTiles = productTilesData.products[LegacyRenderingConfig.DISCOVER].orEmpty()
            .take(MAX_PRODUCTS_PER_BRAND_TILE)
        if (productTiles.isEmpty()) return null
        val brandInfo = productTilesData.brands[topBrand.id] ?: return null

        return layoutElement.copy(
            layoutElementData = productTiles.map { LayoutElementData(leanProductTile = it) },
            brandsByToken = mapOf(topBrand.id to brandInfo),
            ctaText = suggestedBrandCTATextFormatter.getFormattedCtaText(brandInfo.activeProductsCount),
        )
    }

    /**
     * Runs a discover-page search via [SearchPageProductTilesProducerGraph] and returns the raw
     * `searchProductsRpcSduiResponse`. Called twice per request — once with empty `filterKeys`
     * for the page-1 candidate set (used for the mutual-exclusion check on
     * `suggestedBrandToken` and for picking the top brand) and once with `BRAND_KEY_PREFIX` +
     * brand token to fill the carousel from the chosen brand's most query-relevant products.
     */
    private fun searchProducts(
        query: String,
        filterKeys: List<String>,
        pageSize: Long,
        sessionData: SessionData,
        dataFetchIdentifiers: DataFetchIdentifiers,
        requestInformation: RequestInformation?,
    ): SearchProductsRpcSduiResponse {
        return searchPageProductTilesProducerGraph.produce(
            query = query,
            pageNumber = 1L,
            pageSize = pageSize,
            filterKeys = filterKeys,
            returnRetrievalAndRankingDebugInfo = false,
            doQuerySpellCheck = false,
            requestId = dataFetchIdentifiers.rootDataFetchId,
            dataFetchIdentifiers = dataFetchIdentifiers,
            referrerType = null,
            inputType = null,
            enableBrandOffFaireQueryRewrite = true,
            sessionData = sessionData,
            imageId = null,
            requestInformation = requestInformation,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
        ).searchProductsRpcSduiResponse
    }

    /**
     * Converts the search service's RPC products into layout-side [LeanProductTile]s and the
     * accompanying brand metadata map, scoped to [LegacyRenderingConfig.DISCOVER].
     */
    private fun toLeanTiles(
        gridProducts: List<RpcProductProto>,
    ): LeanProductTilesWithBrands {
        val products = gridProducts.map { ProductForEnrichment.fromProto(it) }
        return layoutRpcLeanProductTileAdapter.toLeanProductTiles(
            products = products,
            productsByRenderingConfig = mapOf(LegacyRenderingConfig.DISCOVER to products.map { it.token }),
            displayPage = ComponentDisplayPage.DISCOVER_PAGE,
        )
    }

    /**
     * Picks the highest-rated eligible brand from the candidate tiles, or null if no brand
     * clears the [DiscoverFeaturedBrandRanker] eligibility floors. Batched-fetches
     * [com.faire.brand.reviews.BrandReviewSummaryFetcher.BrandReviewSummary]s for the
     * candidate brand tokens to feed the ranker.
     */
    private fun pickTopBrand(rankedTiles: List<LeanProductTile>): Token<BRAND>? {
        val candidateBrandTokens: Set<Token<BRAND>> = rankedTiles
            .mapNotNullToSet { it.product?.brandToken?.toToken<BRAND>() }
        if (candidateBrandTokens.isEmpty()) return null

        val brandReviewSummariesByBrand = brandReviewSummaryFetcher
            .getBrandReviewSummaries(candidateBrandTokens)

        return DiscoverFeaturedBrandRanker.pickTopBrands(
            productTiles = rankedTiles,
            brandReviewSummariesByBrand = brandReviewSummariesByBrand,
            maxBrands = 1,
        ).singleOrNull()
    }
}
