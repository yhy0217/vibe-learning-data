package com.faire.layout.discover_page

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.common.toTokenOrNull
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.enrichment.search.SuggestedBrandCTATextFormatter
import com.faire.events.DataFetchIdentifiers
import com.faire.layout.LayoutServiceSetting
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductForEnrichment
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.GlobalLayoutRecommender
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.layout_calculator.LayoutCalculatorContext
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.layout_compiler.typedRequest
import com.faire.product.OwningBrandCache
import com.faire.proto.data.DiscoverPageLayoutRequest
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElementData
import com.faire.proto.data.SearchBrandProductsRpcRequest.Caller
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchBrandProductsClient
import com.faire.search.client.utils.RequestPaginationData
import com.faire.search.producers.SearchPageProductTilesProducerGraph
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.proto.data.RpcProduct as RpcProductProto

private val logger = Logger.getLogger(ProductArea.SEO)
private val slowLogger = SlowLogger(logger)

private const val NO_SUGGESTED_BRAND_LOG_KEY = "discover-page-related-brand-no-suggested-brand"
private const val EMPTY_BRAND_PRODUCTS_LOG_KEY = "discover-page-related-brand-empty-products"
private const val MISSING_BRAND_INFO_LOG_KEY = "discover-page-related-brand-missing-brand-info"
private const val CAROUSEL_RENDERED_LOG_KEY = "discover-page-related-brand-carousel-rendered"
private const val MISMATCHED_FEATURED_PRODUCT_LOG_KEY = "discover-page-related-brand-mismatched-featured-product"
private const val BRAND_CAROUSEL_MAX_PRODUCTS = 11L
private const val UNFILTERED_SEARCH_PAGE_SIZE = 60L

@Singleton
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageRelatedBrandSearchRecommender @Inject constructor(
    private val searchPageProductTilesProducerGraph: SearchPageProductTilesProducerGraph,
    private val searchBrandProductsClient: SearchBrandProductsClient,
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val suggestedBrandCTATextFormatter: SuggestedBrandCTATextFormatter,
    private val owningBrandCache: OwningBrandCache,
    private val settings: Settings,
) : GlobalLayoutRecommender() {
    // prevent layout compiler from populating additional layoutElementData
    override val config = RecommenderConfig(
        shuffleTokens = true,
        populateTokenBasedLayoutData = false,
    )

    override fun recommend(context: LayoutCalculatorContext): List<LayoutElement> {
        return listOf(
            LayoutElement(
                type = LayoutElement.Type.PRODUCT_TILE_GRID,
                placement = LayoutElement.Placement.ABOVE_TITLE,
                platform = LayoutElement.Platform.WEB,
                onClickEventName = OnClickEventNames.DISCOVER_PAGE_BRAND_CAROUSEL,
            ),
        )
    }

    override fun updateOrRemoveElement(context: LayoutCompilerContext, layoutElement: LayoutElement): LayoutElement? {
        val sessionData = context.sessionData
        if (!shouldShowRelatedBrandCarousel(sessionData)) return null

        val request = context.typedRequest<DiscoverPageLayoutRequest>()!!
        val query = request.query ?: return null

        val knownBrandToken = request.brandToken

        // Minted at the discover-page Action boundary (apiGetDiscoverPageLayout) and threaded
        // through LayoutCompiler.getLayoutElements onto the context. requireNotNull() to fail loud
        // if a caller stops populating it; this recommender cannot synthesize a valid
        // serviceDataFetchId from middle-layer code.
        val dataFetchIdentifiers = requireNotNull(context.dataFetchIdentifiers) {
            "DataFetchIdentifiers must be populated on LayoutCompilerContext for the discover-page flow"
        }

        val (suggestedBrandToken, brandRelatedProducts) = if (knownBrandToken != null) {
            knownBrandToken to getProductsForBrand(
                brandToken = knownBrandToken,
                sessionData = sessionData,
                requestId = dataFetchIdentifiers.rootDataFetchId,
            )
        } else {
            val searchResponse = getSearchResultsForQuery(
                query = query,
                sessionData = sessionData,
                context = context,
                dataFetchIdentifiers = dataFetchIdentifiers,
            )
            val unfilteredSuggestedBrandToken = searchResponse.suggestedBrandToken
            if (unfilteredSuggestedBrandToken == null) {
                slowLogger.info(
                    key = NO_SUGGESTED_BRAND_LOG_KEY,
                    messageSupplier = { "No suggested brand found for discover page related-brand carousel" },
                )
                return null
            }
            unfilteredSuggestedBrandToken to searchResponse.brandRelatedProducts.take(BRAND_CAROUSEL_MAX_PRODUCTS.toInt())
        }
        if (brandRelatedProducts.isEmpty()) {
            slowLogger.info(
                key = EMPTY_BRAND_PRODUCTS_LOG_KEY,
                messageSupplier = { "Suggested brand found but no related brand products returned" },
                metadataSupplier = {
                    mapOf(
                        "suggestedBrandToken" to suggestedBrandToken,
                    )
                },
            )
            return null
        }

        val layoutLeanProductTilesWithBrands = layoutRpcLeanProductTileAdapter.toLeanProductTiles(
            products = brandRelatedProducts.map { ProductForEnrichment.fromProto(it) },
            productsByRenderingConfig = mapOf(
                LegacyRenderingConfig.DISCOVER to brandRelatedProducts.map {
                    it.token!!.toToken()
                },
            ),
            displayPage = ComponentDisplayPage.DISCOVER_PAGE,
        )

        val suggestedBrandInfo = layoutLeanProductTilesWithBrands.brands[suggestedBrandToken]
        if (suggestedBrandInfo == null) {
            slowLogger.warn(
                key = MISSING_BRAND_INFO_LOG_KEY,
                messageSupplier = { "Suggested brand info missing from brand metadata map" },
                metadataSupplier = {
                    mapOf(
                        "suggestedBrandToken" to suggestedBrandToken,
                        "brandRelatedProductsCount" to brandRelatedProducts.size,
                        "availableBrandTokenCount" to layoutLeanProductTilesWithBrands.brands.size,
                    )
                },
            )
            return null
        }

        // TODO(tianju.huang): Drop the knownBrandToken check once FE_BRAND_PAGE_DISCOVER_EXPERIENCE_XP_260916 is
        //  cleaned up on the frontend; that brand-page experiment is the only caller that sends brandToken.
        if (
            knownBrandToken == null &&
            isFeaturedProductFromAnotherBrand(request.featuredProductToken, suggestedBrandToken) &&
            settings.getAndRecordAssignment(
                sessionData,
                LayoutServiceSetting.HIDE_MISMATCHED_DISCOVER_BRAND_CAROUSEL_XP_261207,
            )
        ) {
            slowLogger.info(
                key = MISMATCHED_FEATURED_PRODUCT_LOG_KEY,
                messageSupplier = { "Hiding discover page brand carousel for featured product from another brand" },
                metadataSupplier = {
                    mapOf(
                        "suggestedBrandToken" to suggestedBrandToken,
                        "featuredProductToken" to request.featuredProductToken.orEmpty(),
                    )
                },
            )
            return null
        }

        val ctaText = suggestedBrandCTATextFormatter.getFormattedCtaText(suggestedBrandInfo.activeProductsCount)

        slowLogger.info(
            key = CAROUSEL_RENDERED_LOG_KEY,
            messageSupplier = { "Rendering discover page related-brand carousel" },
            metadataSupplier = {
                mapOf(
                    "suggestedBrandToken" to suggestedBrandToken,
                    "brandRelatedProductsCount" to brandRelatedProducts.size,
                    "activeProductsCount" to (suggestedBrandInfo.activeProductsCount?.toString() ?: "null"),
                )
            },
        )

        return layoutElement.copy(
            layoutElementData = layoutLeanProductTilesWithBrands.products[LegacyRenderingConfig.DISCOVER].orEmpty()
                .map { productTile ->
                    LayoutElementData(leanProductTile = productTile)
                },
            brandsByToken = mapOf(suggestedBrandToken to suggestedBrandInfo),
            ctaText = ctaText,
        )
    }

    private fun getProductsForBrand(
        brandToken: String,
        sessionData: SessionData,
        requestId: String,
    ): List<RpcProductProto> {
        return searchBrandProductsClient.searchBrandProducts(
            caller = Caller.DISCOVER_PAGE_RELATED_BRAND,
            brandToken = brandToken.toToken<BRAND>(),
            retailerToken = sessionData.retailerToken,
            paginationData = RequestPaginationData(
                pageNumber = 1L,
                pageSize = BRAND_CAROUSEL_MAX_PRODUCTS,
            ),
            requestId = requestId,
        ).productTokens.map { RpcProductProto(token = it.id) }
    }

    private fun getSearchResultsForQuery(
        query: String,
        sessionData: SessionData,
        context: LayoutCompilerContext,
        dataFetchIdentifiers: DataFetchIdentifiers,
    ): SearchProductsRpcSduiResponse {
        return searchPageProductTilesProducerGraph.produce(
            query = query,
            pageNumber = 1L,
            pageSize = UNFILTERED_SEARCH_PAGE_SIZE,
            filterKeys = listOf(),
            returnRetrievalAndRankingDebugInfo = false,
            doQuerySpellCheck = false,
            requestId = dataFetchIdentifiers.rootDataFetchId,
            dataFetchIdentifiers = dataFetchIdentifiers,
            referrerType = null,
            inputType = null,
            sessionData = sessionData,
            imageId = null,
            requestInformation = context.requestInformation,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
        ).searchProductsRpcSduiResponse
    }

    private fun isFeaturedProductFromAnotherBrand(featuredProductToken: String?, brandToken: String): Boolean {
        val productToken = featuredProductToken?.toTokenOrNull<PRODUCT>() ?: return false
        val owningBrandToken = owningBrandCache.getOwningBrandOrNull(productToken) ?: return false
        return owningBrandToken.id != brandToken
    }

    private fun shouldShowRelatedBrandCarousel(sessionData: SessionData): Boolean {
        return sessionData.isFaireWorker || (sessionData.isLoggedOut && !sessionData.isRobot)
    }
}
