package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.languages.Language
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class QueryProductsRequestProducerTest {
    private val producer = QueryProductsRequestProducer()

    private fun minimalProcessQueryTextResponse(query: String = "q"): ProcessQueryTextResponse {
        return ProcessQueryTextResponse(
            rawQueryText = query,
            rawQueryLanguage = Language.ENG.name,
            processedQueryTexts = ProcessedQueryTexts(
                trimSpaceQuery = query,
                englishQuery = query,
                normalizedQuery = query,
                normalizedRequestQuery = query,
                normalizedUnaccentedRequestQuery = query,
            ),
        )
    }

    @Test
    fun `sets referrer when referrerType is provided`() {
        val response = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("beans"),
            filterKeys = listOf("a"),
            pageNumber = 1,
            pageSize = 24,
            returnRetrievalAndRankingDebugInfo = false,
            enableBrandOffFaireQueryRewrite = false,
            imageId = null,
            sessionData = null,
            requestInformation = null,
            referrerType = SearchRequestReferrerType.PRODUCT_SEARCH_RELATED_SUGGESTIONS,
        )

        assertThat(response.referrer).isNotNull()
        assertThat(response.referrer).isEqualTo(
            SearchRequestReferrer(referrerType = SearchRequestReferrerType.PRODUCT_SEARCH_RELATED_SUGGESTIONS),
        )
    }

    @Test
    fun `sets ANDROID_APP_FUNCTION referrer for App Functions search analytics`() {
        val response = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
            filterKeys = listOf(),
            pageNumber = 1,
            pageSize = 24,
            returnRetrievalAndRankingDebugInfo = false,
            enableBrandOffFaireQueryRewrite = false,
            imageId = null,
            sessionData = null,
            requestInformation = null,
            referrerType = SearchRequestReferrerType.ANDROID_APP_FUNCTION,
        )

        assertThat(response.referrer).isEqualTo(
            SearchRequestReferrer(referrerType = SearchRequestReferrerType.ANDROID_APP_FUNCTION),
        )
    }

    @Test
    fun `does not set referrer when referrerType is null`() {
        val response = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("beans"),
            filterKeys = listOf(),
            pageNumber = 1,
            pageSize = 24,
            returnRetrievalAndRankingDebugInfo = false,
            enableBrandOffFaireQueryRewrite = false,
            imageId = null,
            sessionData = null,
            requestInformation = null,
            referrerType = null,
        )

        assertThat(response.referrer).isNull()
    }

    @Test
    fun `uses 0-based page number for logged-in web users`() {
        val loggedInWebSession = mockk<SessionData>(relaxed = true) {
            every { isLoggedIn } returns true
        }

        val response = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("beans"),
            filterKeys = listOf(),
            pageNumber = 1,
            pageSize = 58,
            returnRetrievalAndRankingDebugInfo = false,
            enableBrandOffFaireQueryRewrite = false,
            imageId = null,
            sessionData = loggedInWebSession,
            requestInformation = null,
            referrerType = null,
        )

        assertThat(response.isOneBasedPageNumber).isFalse()
    }

    @Test
    fun `uses 1-based page number for logged-out and mobile app users`() {
        val loggedOutSession = mockk<SessionData>(relaxed = true) {
            every { isLoggedIn } returns false
        }
        val mobileAppRequestInformation = mockk<RequestInformation>(relaxed = true) {
            every { isMobileApp } returns true
        }

        val response = producer.produces(
            processQueryTextResponse = minimalProcessQueryTextResponse("beans"),
            filterKeys = listOf(),
            pageNumber = 1,
            pageSize = 58,
            returnRetrievalAndRankingDebugInfo = false,
            enableBrandOffFaireQueryRewrite = false,
            imageId = null,
            sessionData = loggedOutSession,
            requestInformation = mobileAppRequestInformation,
            referrerType = null,
        )

        assertThat(response.isOneBasedPageNumber).isTrue()
    }
}
