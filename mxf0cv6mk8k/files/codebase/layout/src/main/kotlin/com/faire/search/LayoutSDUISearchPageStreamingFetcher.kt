package com.faire.search

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.requireRequestNotNull
import com.faire.api.requireRequestNotNullOrBlank
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.executors.FaireExecutors
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.events.DataFetchIdentifiers
import com.faire.layout.actions.SduiRefinementResponseBuilder
import com.faire.proto.data.GetSearchPageSDUIFilteredComponentsRequest
import com.faire.proto.data.GetSearchPageSDUIFiltersRequest
import com.faire.proto.data.GetSearchPageSDUIRefinementsResponse
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchPageStreamEvent
import com.faire.search.producers.ProcessQueryTextResponseCache
import com.faire.webserver.sse.SseResponseStreamer
import com.squareup.wire.MessageSink
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.sse.ServerSentEvent
import java.util.concurrent.Callable
import java.util.concurrent.LinkedBlockingQueue

@Singleton
internal class LayoutSDUISearchPageStreamingFetcher @Inject internal constructor(
    faireExecutors: FaireExecutors,
    private val sseResponseStreamer: SseResponseStreamer,
    private val layoutSDUISearchPageFetcher: LayoutSDUISearchPageFetcher,
    private val processQueryTextResponseCache: ProcessQueryTextResponseCache,
    private val sessionDataProvider: SessionDataProvider,
) {
    private val streamExecutor = faireExecutors.newVirtualThreadPerTaskExecutor("layout-search-stream")

    fun validateRequest(
        request: GetSearchPageSDUIFilteredComponentsRequest,
    ): ValidatedSearchPageStreamRequest? {
        val sessionData = sessionDataProvider.getOrThrow()
        val retailerToken = sessionData.retailerToken ?: return null

        requireRequestNotNull(request.paginationData?.pageNumber) { "Missing pageNumber" }

        val pageIdentifier = request.pageIdentifier
        val query = pageIdentifier?.searchQuery?.query
        val missionToken = pageIdentifier?.searchMission?.missionToken
        return when {
            query != null -> ValidatedSearchPageStreamRequest(
                sessionData = sessionData,
                retailerToken = retailerToken,
                query = requireRequestNotNullOrBlank(query) { "Search query must not be blank" },
                missionToken = null,
            )
            missionToken != null -> ValidatedSearchPageStreamRequest(
                sessionData = sessionData,
                retailerToken = retailerToken,
                query = "",
                missionToken = missionToken,
            )
            else -> throw badRequest("Must provide either query or missionToken")
        }
    }

    fun streamSearchPage(
        request: GetSearchPageSDUIFilteredComponentsRequest,
        sessionData: SessionData,
        retailerToken: Token<RETAILER>,
        query: String,
        missionToken: String?,
        sink: MessageSink<ServerSentEvent>,
        requestStartedAtNanos: Long,
    ) {
        val dataFetchIdentifiers = DataFetchIdentifiers.forNewRequest()
        val processQueryTextResponse = if (missionToken == null) {
            processQueryTextResponseCache.processQueryText(
                query = query,
                requestId = dataFetchIdentifiers.rootDataFetchId,
                doQuerySpellCheck = request.doQuerySpellCheck,
                referrerType = request.referrerType,
                inputType = request.inputType,
                disableQueryRewrite = request.doQuerySpellCheck == false,
            )
        } else {
            null
        }

        val pageIdentifier = request.pageIdentifier
        val filtersRequest = GetSearchPageSDUIFiltersRequest(
            query = pageIdentifier?.searchQuery?.query,
            missionToken = pageIdentifier?.searchMission?.missionToken,
            filterKeys = request.filterKeys,
            doQuerySpellCheck = request.doQuerySpellCheck,
            enableBrandOffFaireQueryRewrite = request.enableBrandOffFaireQueryRewrite,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
        )

        val queue = LinkedBlockingQueue<SearchStreamQueueItem>()

        streamExecutor.submit(
            Callable {
                try {
                    layoutSDUISearchPageFetcher.streamSearchFilteredComponents(
                        sessionData = sessionData,
                        retailerToken = retailerToken,
                        query = query,
                        filterKeys = request.filterKeys,
                        pageNumber = request.paginationData!!.pageNumber!!,
                        returnRetrievalAndRankingDebugInfo = request.returnRetrievalAndRankingDebugInfo ?: false,
                        containerName = request.containerName,
                        doQuerySpellCheck = request.doQuerySpellCheck,
                        referrerType = request.referrerType,
                        inputType = request.inputType,
                        enableBrandOffFaireQueryRewrite = request.enableBrandOffFaireQueryRewrite,
                        imageId = request.imageId,
                        resultType = SearchPageResultType.PRODUCT_RESULTS,
                        missionToken = missionToken,
                        dataFetchIdentifiers = dataFetchIdentifiers,
                        processQueryTextResponse = processQueryTextResponse,
                        requestStartedAtNanos = requestStartedAtNanos,
                    ).forEach { filteredComponents ->
                        queue.put(
                            SearchStreamQueueItem.Event(
                                Result.success(SearchPageStreamEvent(filteredComponents = filteredComponents)),
                            ),
                        )
                    }
                } catch (throwable: Throwable) {
                    queue.put(SearchStreamQueueItem.Event(Result.failure(throwable)))
                } finally {
                    queue.put(SearchStreamQueueItem.FilteredComponentsComplete)
                }
            },
        )

        val skipRefinements = request.skipRefinements ?: false
        if (!skipRefinements) {
            streamExecutor.submit(
                Callable {
                    try {
                        val filtersResponse = layoutSDUISearchPageFetcher.getSearchFilters(
                            query = query,
                            missionToken = missionToken,
                            filterKeys = request.filterKeys,
                            retailerToken = sessionData.retailerToken,
                            doQuerySpellCheck = request.doQuerySpellCheck,
                            enableBrandOffFaireQueryRewrite = request.enableBrandOffFaireQueryRewrite,
                            resultType = SearchPageResultType.PRODUCT_RESULTS,
                            request = filtersRequest,
                            dataFetchIdentifiers = dataFetchIdentifiers,
                            processQueryTextResponse = processQueryTextResponse,
                        )
                        val menuAndBar = SduiRefinementResponseBuilder.build(filtersResponse.refinementContainer)
                        queue.put(
                            SearchStreamQueueItem.Event(
                                Result.success(
                                    SearchPageStreamEvent(
                                        refinements = GetSearchPageSDUIRefinementsResponse(
                                            menu = menuAndBar.menu,
                                            bar = menuAndBar.bar,
                                            formattedTotalProductsCount = filtersResponse.formattedTotalProductsCount,
                                            totalProductsCount = filtersResponse.totalProductsCount,
                                            selectedKeyCount = filtersResponse.selectedKeyCount,
                                        ),
                                    ),
                                ),
                            ),
                        )
                    } catch (throwable: Throwable) {
                        queue.put(SearchStreamQueueItem.Event(Result.failure(throwable)))
                    } finally {
                        queue.put(SearchStreamQueueItem.RefinementsComplete)
                    }
                },
            )
        }

        sseResponseStreamer.stream(sink) {
            var filteredComponentsComplete = false
            var refinementsComplete = skipRefinements
            while (!filteredComponentsComplete || !refinementsComplete) {
                when (val item = queue.take()) {
                    is SearchStreamQueueItem.Event -> send(item.result.getOrThrow())
                    SearchStreamQueueItem.FilteredComponentsComplete -> filteredComponentsComplete = true
                    SearchStreamQueueItem.RefinementsComplete -> refinementsComplete = true
                }
            }
        }
    }
}

internal data class ValidatedSearchPageStreamRequest(
    val sessionData: SessionData,
    val retailerToken: Token<RETAILER>,
    val query: String,
    val missionToken: String?,
)

private sealed class SearchStreamQueueItem {
    data class Event(val result: Result<SearchPageStreamEvent>) : SearchStreamQueueItem()
    data object FilteredComponentsComplete : SearchStreamQueueItem()
    data object RefinementsComplete : SearchStreamQueueItem()
}
