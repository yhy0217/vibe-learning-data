package com.faire.search

import com.faire.address.Country
import com.faire.category.CategoryTreeService
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.events.ComponentContainerData
import com.faire.events.DataFetchIdentifiers
import com.faire.events.ImpressionsRecorder
import com.faire.events.ResultSetIdHasher
import com.faire.layout.ProductForEnrichment
import com.faire.layout.products.ProductSearchImpressionUtils
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.layout_compiler.product_tiles.LayoutRpcLeanProductTileAdapter
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.proto.data.Category
import com.faire.proto.data.GetLoggedOutRelatedSearchContentResponse
import com.faire.proto.data.GetSearchPageProductTilesResponse
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchRecommendation
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductContainerVariant
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.client.utils.RequestContainerNames.DISCOVER_PAGE_CONTAINER_NAME
import com.faire.search.producers.SearchPageProductTilesProducerGraph
import com.faire.seo.SeoKeywordService
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private val VERTICAL_APPAREL_CATEGORY_NAVIGATION_PATHS = setOf(
    "Apparel",
    "Women|Apparel",
    "Men|Apparel",
)

@Singleton
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class LayoutSearchPageProductTileFetcher @Inject constructor(
    private val searchPageFilteredComponentsProducerGraph: SearchPageProductTilesProducerGraph,
    private val layoutRpcLeanProductTileAdapter: LayoutRpcLeanProductTileAdapter,
    private val categoryTreeService: CategoryTreeService,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
    private val stringTranslator: StringTranslator,
    private val seoKeywordService: SeoKeywordService,
    private val impressionsRecorder: ImpressionsRecorder,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val resultSetIdHasher: ResultSetIdHasher,
) {
    fun getSearchProductTiles(
        query: String,
        filterKeys: List<String>,
        pageNumber: Long,
        pageSize: Long,
        doQuerySpellCheck: Boolean,
        returnRetrievalAndRankingDebugInfo: Boolean,
        containerName: String?,
        sessionData: SessionData,
        productSurfaceContainer: ProductSurfaceContainer?,
        productContainerVariant: ProductContainerVariant?,
        referrerType: SearchRequestReferrerType?,
        displayPage: ComponentDisplayPage,
        dataFetchIdentifiers: DataFetchIdentifiers,
        skipQueryTranslation: Boolean = false,
    ): GetSearchPageProductTilesResponse {
        val requestId = dataFetchIdentifiers.rootDataFetchId
        val searchPageProductTilesData = searchPageFilteredComponentsProducerGraph.produce(
            query = query,
            pageNumber = pageNumber,
            pageSize = pageSize,
            filterKeys = filterKeys,
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            doQuerySpellCheck = doQuerySpellCheck,
            requestId = requestId,
            dataFetchIdentifiers = dataFetchIdentifiers,
            referrerType = referrerType,
            inputType = null,
            sessionData = sessionData,
            imageId = null,
            requestInformation = actionScopedRequestInformation.getIfInScope(),
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            productContainerDefinition = productSurfaceContainer?.let { surfaceContainer ->
                ProductContainerDefinition(
                    productSurfaceContainer = surfaceContainer,
                    productContainerVariant = productContainerVariant,
                )
            },
            skipQueryTranslation = skipQueryTranslation,
        )

        val searchProductsRpcSduiResponse = searchPageProductTilesData.searchProductsRpcSduiResponse
        val products = searchProductsRpcSduiResponse.gridProducts

        val layoutLeanProductTilesWithBrands = layoutRpcLeanProductTileAdapter.toLeanProductTiles(
            products = products.map { ProductForEnrichment.fromProto(it) },
            productsByRenderingConfig = mapOf(
                LegacyRenderingConfig.DISCOVER to (products).map { it.token!!.toToken<PRODUCT>() }.distinct().toList(),
            ),
            displayPage = displayPage,
        )

        // TODO(shawn.hesch): Move this into producer above
        val cleanedQuery = getQuery(query, containerName)
        val shouldShowVerticalImagery = cleanedQuery?.let {
            getShouldShowVerticalImagery(cleanedQuery)
        } ?: false

        val productTiles = layoutLeanProductTilesWithBrands.products[LegacyRenderingConfig.DISCOVER].orEmpty()

        val impressionRequest = impressionsRecorder.storeImpressionRequest(
            request = QueryProductsRequestData.fromProto(
                proto = searchPageProductTilesData.queryProductsRequest,
                sessionData = sessionData,
            ),
            path = ProductSearchImpressionUtils.getEventPath(query),
            requestId = requestId,
            cachedRequestId = searchProductsRpcSduiResponse.cachedRequestId,
            resultSetId = resultSetIdHasher.hashForRequest(
                requestId = requestId,
                originatingDataFetchId = searchProductsRpcSduiResponse.originatingDataFetchId,
                cachedRequestId = searchProductsRpcSduiResponse.cachedRequestId,
            ),
            componentContainerData = listOf(
                ComponentContainerData.forProduct(
                    productSurfaceContainer = productSurfaceContainer,
                    productContainerVariant = productContainerVariant,
                ),
            ),
            rootDataFetchId = dataFetchIdentifiers.rootDataFetchId,
            serviceDataFetchId = dataFetchIdentifiers.serviceDataFetchId,
        )

        // Map each tile's impression ID to the per-RPC-call IDs of its source Search call so the
        // per-tile join keys are recorded on each ProductImpression.
        val tileImpressionIds = productTiles.mapNotNull { it.product?.impressionId }
        val originatingDataFetchIdByImpressionId = searchProductsRpcSduiResponse.originatingDataFetchId
            ?.let { fetchId -> tileImpressionIds.associateWith { fetchId } }
            .orEmpty()
        val postSlottingCandidateSetIdByImpressionId = searchProductsRpcSduiResponse.postSlottingCandidateSetId
            ?.let { candidateSetId -> tileImpressionIds.associateWith { candidateSetId } }
            .orEmpty()
        val originatingDataFetchV2IdByImpressionId = products.originatingDataFetchV2IdByImpressionId()

        impressionsRecorder.recordProductTiles(
            recordedImpressionRequest = impressionRequest,
            containerName = containerName,
            tiles = productTiles,
            brandsByToken = layoutLeanProductTilesWithBrands.brands,
            productSurfaceContainer = productSurfaceContainer,
            productContainerVariant = productContainerVariant,
            originatingDataFetchIdByImpressionId = originatingDataFetchIdByImpressionId,
            originatingDataFetchV2IdByImpressionId = originatingDataFetchV2IdByImpressionId,
            postSlottingCandidateSetIdByImpressionId = postSlottingCandidateSetIdByImpressionId,
        )

        val escapeHatchPrefix = stringTranslator.queryCorrectionEscapeHatchPrefix()
        return GetSearchPageProductTilesResponse(
            productTiles = productTiles,
            paginationData = searchProductsRpcSduiResponse.paginationData,
            brandsByToken = layoutLeanProductTilesWithBrands.brands,
            requestId = requestId,
            shouldShowVerticalImagery = shouldShowVerticalImagery,
            querySpellCheckResponse = searchPageProductTilesData.queryCorrection?.toQuerySpellCheckResponse(
                escapeHatchPrefix = escapeHatchPrefix,
            ),
            brandOffFaireQueryRewritingResponse = searchProductsRpcSduiResponse.brandOffFaireQueryRewritingResponse,
        )
    }

    fun getLoggedOutRelatedSearchContent(
        query: String,
        containerName: String?,
    ): GetLoggedOutRelatedSearchContentResponse {
        val query = getQuery(query, containerName) ?: return GetLoggedOutRelatedSearchContentResponse()

        val moreInC3 = seoKeywordService.getMoreInC3WithImagesForKeyword(query)
        val relatedQueries = seoKeywordService.getRelatedQueries(query, moreInC3?.moreInC3Terms ?: listOf())
        val termsToImageMap = seoKeywordService.getImagesForQueries(relatedQueries)
        val relatedSearchTermsPills = relatedQueries.map { query ->
            SearchRecommendation(
                name = query,
                image = termsToImageMap[query],
            )
        }

        val requestId = ImpressionsRecorder.generateRequestId()

        return GetLoggedOutRelatedSearchContentResponse(
            relatedSearchTermsPills = relatedSearchTermsPills,
            moreInC3 = moreInC3,
            requestId = requestId,
        )
    }

    private fun getQuery(query: String, containerName: String?): String? {
        if (containerName != DISCOVER_PAGE_CONTAINER_NAME) return null
        return query.lowercase().trim()
    }

    private fun getShouldShowVerticalImagery(query: String): Boolean {
        val country = localeKeyProvider.get().country ?: Country.USA
        val category = seoKeywordService.maybeGetRelatedCategory(query, country) ?: return false

        return isVerticalApparelCategory(category)
    }

    private fun isVerticalApparelCategory(category: Category): Boolean {
        val pathIdentifier = category.pathIdentifier ?: return false
        val categoryTree = categoryTreeService.getTree()
        val navigationPath = categoryTree.findNavigationPath(pathIdentifier)
        return VERTICAL_APPAREL_CATEGORY_NAVIGATION_PATHS.any { navigationPath.startsWith(it) }
    }
}
