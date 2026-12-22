package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.ListingQualitySuggestionFetcher
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.proto.data.Product
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class PdpProductContentSuggestionsProducerTest {
    private val listingQualitySuggestionFetcher = mockk<ListingQualitySuggestionFetcher>()
    private val sessionData = mockk<SessionData>(relaxed = true)

    private val producer = PdpProductContentSuggestionsProducer(
        listingQualitySuggestionFetcher = listingQualitySuggestionFetcher,
    )

    private val productToken = Token.generate<PRODUCT>()
    private val product = Product(token = productToken.id)
    private val suggestion = ProductContentSuggestion(productToken = productToken)

    @BeforeEach
    fun setUp() {
        every { sessionData.retailerToken } returns Token.generate<RETAILER>()
    }

    /**
     * Stubbed on [ContentSuggestionType.All] exactly. The mock is strict, so narrowing the requested type set
     * — which would silently drop suggestion types — fails the test.
     */
    @Test
    fun `produces the suggestion for the product`() {
        stubFetcher(mapOf(productToken to suggestion))

        assertThat(producer.produces(product, sessionData)).isEqualTo(suggestion)
    }

    /**
     * Suggestions are retailer-specific, so a logged-out or brand-preview session must not consult the fetcher
     * at all.
     */
    @Test
    fun `produces null without consulting the fetcher for a session with no retailer`() {
        val strictFetcher = mockk<ListingQualitySuggestionFetcher>()
        val strictProducer = PdpProductContentSuggestionsProducer(strictFetcher)
        every { sessionData.retailerToken } returns null

        assertThat(strictProducer.produces(product, sessionData)).isNull()
    }

    @Test
    fun `produces null when the fetcher has no suggestion for the product`() {
        stubFetcher(mapOf())

        assertThat(producer.produces(product, sessionData)).isNull()
    }

    /**
     * The fetcher is bulk-oriented and may return entries for other products; only this product's entry counts.
     */
    @Test
    fun `produces null when the fetcher returns only other products`() {
        val otherToken = Token.generate<PRODUCT>()
        stubFetcher(mapOf(otherToken to ProductContentSuggestion(productToken = otherToken)))

        assertThat(producer.produces(product, sessionData)).isNull()
    }

    private fun stubFetcher(result: Map<Token<PRODUCT>, ProductContentSuggestion>) {
        every {
            listingQualitySuggestionFetcher.getSuggestions(listOf(productToken), ContentSuggestionType.All)
        } returns result
    }
}
