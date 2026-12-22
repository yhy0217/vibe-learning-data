package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.localization.LocaleKey
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.ProcessedQueryTexts
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.languages.Language
import io.mockk.every
import io.mockk.mockk
import misk.scope.ActionScoped
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class SearchRefinementEligibilityProducerTest {

    private val localeKeyProvider = mockk<ActionScoped<LocaleKey>>()
    private val producer = SearchRefinementEligibilityProducer(
        localeKeyProvider = localeKeyProvider,
    )

    private fun minimalProcessQueryTextResponse(query: String = "test"): ProcessQueryTextResponse =
        ProcessQueryTextResponse(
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

    @Test
    fun `returns false when page is not 1`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        val sessionData = mockk<RetailerSessionData>(relaxed = true)

        val result = producer.produces(
            sessionData = sessionData,
            pageNumber = 2L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = null,
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `returns false when result type is BRAND_RESULTS`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        val sessionData = mockk<RetailerSessionData>(relaxed = true)

        val result = producer.produces(
            sessionData = sessionData,
            pageNumber = 1L,
            resultType = SearchPageResultType.BRAND_RESULTS,
            referrerType = null,
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `returns false when referrerType is SUGGESTIONS_SEARCH_REFINEMENT_TILES`() {
        val sessionData = mockk<RetailerSessionData>(relaxed = true)

        val result = producer.produces(
            sessionData = sessionData,
            pageNumber = 1L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = SearchRequestReferrerType.SUGGESTIONS_SEARCH_REFINEMENT_TILES,
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `returns true when referrerType is SEARCH_GRID_END_REFINEMENT_CARDS`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        val sessionData = mockk<RetailerSessionData>(relaxed = true)

        val result = producer.produces(
            sessionData = sessionData,
            pageNumber = 1L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = SearchRequestReferrerType.SEARCH_GRID_END_REFINEMENT_CARDS,
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
        )

        assertThat(result).isTrue()
    }

    @Test
    fun `returns false when session data is not retailer session`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH

        val result = producer.produces(
            sessionData = null,
            pageNumber = 1L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = null,
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `returns false when raw query text is null or blank`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        val sessionData = mockk<RetailerSessionData>(relaxed = true)

        val result = producer.produces(
            sessionData = sessionData,
            pageNumber = 1L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = null,
            processQueryTextResponse = ProcessQueryTextResponse(
                rawQueryLanguage = Language.ENG.name,
                processedQueryTexts = ProcessedQueryTexts(
                    trimSpaceQuery = "",
                    englishQuery = "",
                    normalizedQuery = "",
                    normalizedRequestQuery = "",
                    normalizedUnaccentedRequestQuery = "",
                ),
            ),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `returns false when locale is not English`() {
        every { localeKeyProvider.get() } returns LocaleKey.FRENCH
        val sessionData = mockk<RetailerSessionData>(relaxed = true)

        val result = producer.produces(
            sessionData = sessionData,
            pageNumber = 1L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = null,
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
        )

        assertThat(result).isFalse()
    }

    @Test
    fun `returns true when all eligibility conditions are met`() {
        every { localeKeyProvider.get() } returns LocaleKey.ENGLISH
        val sessionData = mockk<RetailerSessionData>(relaxed = true)

        val result = producer.produces(
            sessionData = sessionData,
            pageNumber = 1L,
            resultType = SearchPageResultType.PRODUCT_RESULTS,
            referrerType = null,
            processQueryTextResponse = minimalProcessQueryTextResponse("candles"),
        )

        assertThat(result).isTrue()
    }
}
