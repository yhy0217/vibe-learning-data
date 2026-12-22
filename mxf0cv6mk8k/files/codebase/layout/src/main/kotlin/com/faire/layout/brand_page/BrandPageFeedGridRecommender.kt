package com.faire.layout.brand_page

import com.faire.common.TokenType.BRAND
import com.faire.common.UrlFactory
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.layout.ProductForEnrichment
import com.faire.layout.brand_page.BrandPageGridImpressionPath.FILTERED_COMPONENTS
import com.faire.layout.brand_page.producers.BrandPageGridRenderingConfigResolver
import com.faire.layout.brand_page.producers.qualifiers.ImageCarouselEnabled
import com.faire.layout.brand_page.producers.qualifiers.PageSize
import com.faire.layout.product_page.BrandPageSearchContextFactory
import com.faire.layout.product_tiles.presentation.toLeanProductTile
import com.faire.layout.products.ProductTileContainerStyleApplier
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithRetrievalAndRankingDebugInfo
import com.faire.layout_compiler.TileBatch
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.SearchBrandProductsClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val DEFAULT_GRID_PAGE_NUMBER = 1L

@Singleton
@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeedGridRecommender @Inject constructor(
    private val brandPageGridTileComponentsBuilder: BrandPageGridTileComponentsBuilder,
    private val productTileContainerStyleApplier: ProductTileContainerStyleApplier,
    private val urlFactoryBuilderProvider: UrlFactory.Builder.Provider,
    private val impressionsRecorder: ImpressionsRecorder,
) : ComponentProducerRecommender<BrandPageFeedGridData>() {
    override val config = RecommenderConfig(
        minTileOverride = 1,
        filterContent = false,
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        searchResponse: SearchBrandProductsClient.SearchBrandProductResponse,
        @ImageCarouselEnabled isImageCarouselEnabled: Boolean,
        @PageSize pageSize: Long,
        newArrivalsWindows: NewArrivalsWindowsDecision,
    ): RecommenderData? {
        return produced(context) {
            val recoveryKeys = searchResponse.productTokens.map { token ->
                ProductForEnrichment(
                    token = token,
                    impressionId = impressionsRecorder.generateImpressionId(),
                    cachedRequestId = searchResponse.cachedRequestId,
                )
            }
            val debugInfoByImpressionId = RecommenderDataWithRetrievalAndRankingDebugInfo.indexByImpressionId(
                recoveryKeys = recoveryKeys,
                retrievalAndRankingDebugInfo = searchResponse.retrievalAndRankingDebugInfo,
            )
            BrandPageFeedGridData(
                recoveryKeys = recoveryKeys,
                retrievalAndRankingDebugInfoByImpressionId = debugInfoByImpressionId,
                settingsToAssignOnGridView = searchResponse.settingsToAssignOnGridView +
                    newArrivalsWindows.settingsToAssignOnView,
                isImageCarouselEnabled = isImageCarouselEnabled,
                pageSize = pageSize,
            )
        }
    }

    override fun badgeRenderingConfig(context: LayoutCompilerContext): LegacyRenderingConfig =
        BrandPageGridRenderingConfigResolver.resolveFeedGridRenderingConfig(feedRequest(context).filterKeys)

    override fun convert(
        context: LayoutCompilerContext,
        data: BrandPageFeedGridData,
        batch: TileBatch,
    ): List<Component> {
        val enrichedTiles = data.recoverOrderedProductTiles(context, batch)
        val brandsByToken = enrichedTiles.asSequence()
            .mapNotNull { enrichedTile ->
                val brand = enrichedTile.brand ?: return@mapNotNull null
                val brandToken = brand.token?.toToken<BRAND>() ?: return@mapNotNull null
                brandToken to brand
            }
            .toMap()
        return brandPageGridTileComponentsBuilder.buildTiles(
            leanProductTiles = productTileContainerStyleApplier.applyForGridSurface(
                enrichedTiles.map { it.productTile.toLeanProductTile() },
            ),
            brandsByToken = brandsByToken,
            settingsToAssignOnFirstProductView = data.settingsToAssignOnGridView,
            isImageCarouselEnabled = data.isImageCarouselEnabled,
            pageNumber = context.pageNumber?.toLong() ?: DEFAULT_GRID_PAGE_NUMBER,
            pageSize = data.pageSize,
            requestInformation = context.requestInformation,
            sessionData = context.sessionData,
            urlFactory = urlFactoryBuilderProvider.get().build(viewOnTheWeb = true),
            requestId = context.requestId!!,
            surface = feedRequest(context).surface,
            clientSize = feedRequest(context).clientSize,
            impressionPath = FILTERED_COMPONENTS,
            brandPageSearchContext = BrandPageSearchContextFactory.fromBrandSearchParams(
                brandSearchQuery = feedRequest(context).query?.takeIf { it.isNotBlank() },
                brandSearchFilters = feedRequest(context).filterKeys,
            ),
        )
    }

    private fun feedRequest(context: LayoutCompilerContext): GetBrandPageSDUIFilteredComponentsRequest =
        context.request as GetBrandPageSDUIFilteredComponentsRequest
}

internal data class BrandPageFeedGridData(
    override val recommenderClassName: String? = null,
    override val identifier: String? = null,
    override val onClickEventName: String? = null,
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_GRID,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val showVerticalImagery: Boolean? = null,
    override val retrievalAndRankingDebugInfoByImpressionId: Map<String, RetrievalAndRankingDebugInfoPerProduct> =
        mapOf(),
    val settingsToAssignOnGridView: Set<String>,
    val isImageCarouselEnabled: Boolean,
    val pageSize: Long,
) : RecommenderDataWithRetrievalAndRankingDebugInfo

internal data class BrandPageFeedComponentData(
    override val recommenderClassName: String? = null,
    override val identifier: String? = null,
    override val onClickEventName: String? = null,
    override val type: ComponentType? = null,
    val component: Component,
) : RecommenderData
