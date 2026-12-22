package com.faire.search.producers

import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.search.queryprocessing.QueryProcessResults
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
internal class QueryProductsRequestProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        processQueryTextResponse: ProcessQueryTextResponse,
        filterKeys: List<String>,
        pageNumber: Long,
        @PageSize pageSize: Long,
        @ReturnRetrievalAndRankingDebugInfo returnRetrievalAndRankingDebugInfo: Boolean,
        @EnableBrandOffFaireQueryRewrite enableBrandOffFaireQueryRewrite: Boolean,
        imageId: String?,
        sessionData: SessionData?,
        requestInformation: RequestInformation?,
        referrerType: SearchRequestReferrerType?,
    ): QueryProductsRequest {
        val isMobileApp by lazy { requestInformation?.isMobileApp == true }

        // logged-in users on web sends 1-based page number, we send 0-based page number to search
        // mobile app sends 1-based page number, we send 1-based page number to search
        // logged-out users sends 1-based page number, we send 1-based page number to search
        val (pageNumber, isOneBasedPageNumber) = if (sessionData?.isLoggedIn == true && !isMobileApp) {
            pageNumber - 1 to false
        } else {
            pageNumber to true
        }

        val queryProcessResults = QueryProcessResults.fromProto(processQueryTextResponse)
        return QueryProductsRequest(
            query = queryProcessResults.rawQueryText,
            rawUserQueryText = queryProcessResults.rawUserQueryText,
            pageNumber = pageNumber,
            pageSize = pageSize,
            // In the case where query processing infers filter keys based on query text, we should retain both the inferred
            // filter keys and those provided by clients.
            filterKeys = (queryProcessResults.inferredFilterKeys + filterKeys).distinct(),
            isOneBasedPageNumber = isOneBasedPageNumber,
            doQuerySpellCheck = queryProcessResults.hasAutoCorrectedQuery(),
            // Only return ranking and debug info if we can verify the current session is an employee
            returnRetrievalAndRankingDebugInfo = returnRetrievalAndRankingDebugInfo,
            inputType = queryProcessResults.detectedInputType,
            enableBrandOffFaireQueryRewrite = enableBrandOffFaireQueryRewrite,
            imageId = imageId,
            referrer = referrerType?.let {
                SearchRequestReferrer(referrerType = it)
            },
        )
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class PageSize

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class ReturnRetrievalAndRankingDebugInfo

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class EnableBrandOffFaireQueryRewrite
