package com.faire.layout.product_listing_quality.suggestion

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.ListingQualitySuggestionFetcher
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ProductContentSuggestionsProducerTest {
    private val listingQualitySuggestionFetcher = mockk<ListingQualitySuggestionFetcher>()
    private lateinit var productContentSuggestionsProducer: LayoutProductContentSuggestionsProducer

    @BeforeEach
    fun setup() {
        productContentSuggestionsProducer = LayoutProductContentSuggestionsProducer(listingQualitySuggestionFetcher)
    }

    @Test
    fun `produces returns empty map when no rpc products`() {
        val retailerToken = Token.generate<RETAILER>()
        val sessionData = mockk<SessionData>(relaxed = true)
        every { sessionData.retailerToken } returns retailerToken
        val productTokens = setOf<Token<PRODUCT>>()

        every {
            listingQualitySuggestionFetcher.getSuggestions(
                listOf(),
                ContentSuggestionType.Tile,
            )
        } returns mapOf()

        val result = productContentSuggestionsProducer.produces(productTokens)

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces returns suggestions from fetcher`() {
        val retailerToken = Token.generate<RETAILER>()
        val sessionData = mockk<SessionData>(relaxed = true)
        every { sessionData.retailerToken } returns retailerToken
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val productTokens = setOf(productToken1, productToken2)

        val suggestion1 = ProductContentSuggestion(productToken = productToken1)
        val suggestion2 = ProductContentSuggestion(productToken = productToken2)
        val expectedSuggestions = mapOf(productToken1 to suggestion1, productToken2 to suggestion2)

        every {
            listingQualitySuggestionFetcher.getSuggestions(
                listOf(productToken1, productToken2),
                ContentSuggestionType.Tile,
            )
        } returns expectedSuggestions

        val result = productContentSuggestionsProducer.produces(productTokens)

        assertThat(result).isEqualTo(expectedSuggestions)
        assertThat(result).hasSize(2)
    }

    @Test
    fun `produces filters out products without suggestions`() {
        val retailerToken = Token.generate<RETAILER>()
        val sessionData = mockk<SessionData>(relaxed = true)
        every { sessionData.retailerToken } returns retailerToken
        val productToken1 = Token.generate<PRODUCT>()
        val productToken2 = Token.generate<PRODUCT>()
        val productTokens = setOf(productToken1, productToken2)

        val suggestion1 = ProductContentSuggestion(productToken = productToken1)
        val expectedSuggestions = mapOf(productToken1 to suggestion1)

        every {
            listingQualitySuggestionFetcher.getSuggestions(
                listOf(productToken1, productToken2),
                ContentSuggestionType.Tile,
            )
        } returns expectedSuggestions

        val result = productContentSuggestionsProducer.produces(productTokens)

        assertThat(result).isEqualTo(expectedSuggestions)
        assertThat(result).hasSize(1)
        assertThat(result).containsKey(productToken1)
        assertThat(result).doesNotContainKey(productToken2)
    }
}
