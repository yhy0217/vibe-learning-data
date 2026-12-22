package com.faire.layout.category_page.grid

import com.faire.badges.CatNavBadgeRenderingConfigProvider
import com.faire.category.navigation.NavigationTreeService
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toProductPromotedTypes
import com.faire.core.session.RetailerSessionData
import com.faire.events.ImpressionsRecorder
import com.faire.layout.OnClickEventNames
import com.faire.layout.ProductForEnrichment
import com.faire.layout.category_page.grid.qualifiers.CategoryPageGridPageSize
import com.faire.layout.page_template.CatNavPageResolver
import com.faire.layout.server_driven_ui_page_composers.ProductTileImageCarouselExperimentFactory
import com.faire.layout_compiler.ComponentProducerRecommender
import com.faire.layout_compiler.ComponentType
import com.faire.layout_compiler.EnrichedProductTile
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.RecommenderConfig
import com.faire.layout_compiler.RecommenderData
import com.faire.layout_compiler.RecommenderDataWithRetrievalAndRankingDebugInfo
import com.faire.layout_compiler.TileBatch
import com.faire.layout_compiler.typedRequest
import com.faire.producers.api.Produces
import com.faire.proto.data.Component
import com.faire.proto.data.ProductFirstCatNavRequest
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.ProductsCatNavClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.RETAILER_LAYOUT_ELEMENTS)
internal class CategoryPageProductGridProducerRecommender @Inject constructor(
    private val productTileComponentsBuilder: CategoryPageProductTileComponentsBuilder,
    private val catNavInteractionRecorder: CategoryPageCatNavInteractionRecorder,
    private val carouselExperimentFactory: ProductTileImageCarouselExperimentFactory,
    private val navigationTreeService: NavigationTreeService,
    private val catNavBadgeRenderingConfigProvider: CatNavBadgeRenderingConfigProvider,
) : ComponentProducerRecommender<CategoryPageProductGridData>() {
    override val config = RecommenderConfig(
        minTileOverride = 1,
        filterContent = false,
    )

    @Produces
    fun produces(
        context: LayoutCompilerContext,
        searchInput: CategoryPageCatNavSearchInput?,
        productsCatNavResponse: ProductsCatNavClient.ProductsCatNavResponse?,
        @CategoryPageGridPageSize pageSize: Long,
    ): RecommenderData? {
        return produced(context) {
            if (searchInput == null) return@produced null
            val searchResponse = productsCatNavResponse?.takeIf { it.productTokens.isNotEmpty() }
                ?: return@produced null

            val recoveryKeys = searchResponse.productTokens.mapIndexed { index, productToken ->
                val promotedTypes = searchResponse.promotedTypesByIndex[index]?.promotedTypes
                ProductForEnrichment(
                    token = productToken,
                    promotedBy = promotedTypes?.toProductPromotedTypes() ?: listOf(),
                    isPromoted = promotedTypes?.isNotEmpty(),
                    impressionId = searchResponse.impressionIdByIndex[index],
                    cachedRequestId = searchResponse.cachedRequestId,
                    postSlottingCandidateSetId = searchResponse.postSlottingCandidateSetId,
                )
            }
            CategoryPageProductGridData(
                recoveryKeys = recoveryKeys,
                retrievalAndRankingDebugInfoByImpressionId = RecommenderDataWithRetrievalAndRankingDebugInfo
                    .indexByImpressionId(
                        recoveryKeys = recoveryKeys,
                        retrievalAndRankingDebugInfo = searchResponse.retrievalAndRankingDebugInfo,
                    ),
                searchInput = searchInput,
                requestId = searchResponse.requestId ?: ImpressionsRecorder.generateRequestId(),
                pageSize = pageSize,
                isInfiniteScrollEligible = CatNavPageResolver.isEligibleForInfiniteScroll(
                    categoryPathIdentifier = searchInput.categoryPathIdentifier,
                    navigationTree = context.navigationTree,
                    requestInformation = context.requestInformation,
                ),
                isCatNavRedesignEligible = CatNavPageResolver.isEligibleForCatNavRedesign(
                    categoryPathIdentifier = searchInput.categoryPathIdentifier,
                    navigationTree = context.navigationTree,
                    requestInformation = context.requestInformation,
                ),
                settingsToAssignOnGridView = searchResponse.settingsToAssignOnGridView,
                promotedProductIndices = searchResponse.promotedTypesByIndex
                    .filterValues { it.promotedTypes.isNotEmpty() }
                    .keys
                    .toList(),
                imageCarouselHintSeenCount = carouselExperimentFactory.getHintSeenCount(
                    retailerToken = searchInput.retailerToken,
                    isMobileApp = context.requestInformation.isMobileApp,
                ),
            )
        }
    }

    override fun badgeRenderingConfig(context: LayoutCompilerContext): LegacyRenderingConfig {
        val navigationPath = context.typedRequest<ProductFirstCatNavRequest>()?.category
            ?: return context.badgeRenderingConfig
        return catNavBadgeRenderingConfigProvider.get(
            navigationTreeService.getCatNavFiltersForPathIdentifier(navigationPath).toSet(),
        )
    }

    override fun convert(
        context: LayoutCompilerContext,
        data: CategoryPageProductGridData,
        batch: TileBatch,
    ): List<Component> {
        val enrichedTiles = data.recoverOrderedProductTiles(context, batch)
        recordInteractions(data, enrichedTiles)

        val retailerSessionData = RetailerSessionData.fromSessionData(context.sessionData) ?: return listOf()
        val isMobileApp = context.requestInformation.isMobileApp
        return productTileComponentsBuilder.build(
            enrichedTiles = enrichedTiles,
            data = data,
            retailerSessionData = retailerSessionData,
            isMobileApp = isMobileApp,
        )
    }

    private fun recordInteractions(data: CategoryPageProductGridData, enrichedTiles: List<EnrichedProductTile>) {
        catNavInteractionRecorder.record(
            categoryPathIdentifier = data.searchInput.categoryPathIdentifier,
            pageNumber = data.searchInput.pageNumber,
            filterKeys = data.searchInput.filterKeys,
            productTokenToBrandToken = enrichedTiles.mapNotNull { enrichedTile ->
                val product = enrichedTile.productTile.product ?: return@mapNotNull null
                val productToken = product.token ?: return@mapNotNull null
                val brandToken = product.brandToken ?: return@mapNotNull null
                productToken to brandToken
            }.toMap(),
            promotedProductIndices = data.promotedProductIndices,
        )
    }
}

internal data class CategoryPageProductGridData(
    override val recommenderClassName: String? = null,
    override val recoveryKeys: List<ProductForEnrichment>,
    override val retrievalAndRankingDebugInfoByImpressionId: Map<String, RetrievalAndRankingDebugInfoPerProduct> =
        mapOf(),
    val searchInput: CategoryPageCatNavSearchInput,
    val requestId: String,
    val pageSize: Long,
    val isInfiniteScrollEligible: Boolean,
    val isCatNavRedesignEligible: Boolean,
    val settingsToAssignOnGridView: Set<String>,
    val promotedProductIndices: List<Int>,
    val imageCarouselHintSeenCount: Long,
) : RecommenderDataWithRetrievalAndRankingDebugInfo {
    override val identifier: String? = null
    override val onClickEventName: String? = OnClickEventNames.CATEGORY_PAGE_FILTERABLE_PRODUCT_GRID_LIST
    override val type: ComponentType? = ComponentType.PRODUCT_TILE_GRID
    override val showVerticalImagery: Boolean? = null
}
