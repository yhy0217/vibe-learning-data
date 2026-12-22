package com.faire.brand_page_search_suggestions.producers

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse
import com.faire.proto.data.GetBrandPageSearchSuggestionsSduiResponse.Suggestion
import com.faire.search.BrandPageSearchSuggestionsClient
import com.squareup.wire.GrpcException
import com.squareup.wire.GrpcStatus
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
internal class BrandPageSearchSuggestionsProducerTest {
    private val brandPageSearchSuggestionsClientStub: BrandPageSearchSuggestionsClient = mockk()
    private val brandPageSearchSuggestionsProducer = BrandPageSearchSuggestionsProducer(brandPageSearchSuggestionsClientStub)

    private val brandToken: Token<BRAND> = Token.generate()

    @Test
    fun `returns response from client`() {
        val expectedResponse = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(query = "candles"),
                Suggestion(query = "candle holders"),
            ),
        )

        every {
            brandPageSearchSuggestionsClientStub.getSuggestions(brandToken = brandToken.id, query = "candles")
        } returns expectedResponse

        val result = brandPageSearchSuggestionsProducer.produce(brandToken, "candles")

        assertThat(result).isEqualTo(expectedResponse)
    }

    @Test
    fun `returns empty response when client returns empty`() {
        val emptyResponse = GetBrandPageSearchSuggestionsSduiResponse()

        every {
            brandPageSearchSuggestionsClientStub.getSuggestions(brandToken = brandToken.id, query = "xyznonexistent")
        } returns emptyResponse

        val result = brandPageSearchSuggestionsProducer.produce(brandToken, "xyznonexistent")

        assertThat(result.suggestions).isEmpty()
    }

    @Test
    fun `passes empty query for empty state`() {
        val emptyStateResponse = GetBrandPageSearchSuggestionsSduiResponse(
            suggestions = listOf(
                Suggestion(query = "earrings"),
                Suggestion(query = "necklaces"),
            ),
        )

        every {
            brandPageSearchSuggestionsClientStub.getSuggestions(brandToken = brandToken.id, query = "")
        } returns emptyStateResponse

        val result = brandPageSearchSuggestionsProducer.produce(brandToken, "")

        assertThat(result.suggestions).hasSize(2)
        assertThat(result.suggestions.map { it.query }).containsExactly("earrings", "necklaces")
    }

    @Test
    fun `rethrows bad request exceptions`() {
        every {
            brandPageSearchSuggestionsClientStub.getSuggestions(brandToken = brandToken.id, query = "candles")
        } throws GrpcException(GrpcStatus.INVALID_ARGUMENT, "Bad Request")

        assertThatThrownBy {
            brandPageSearchSuggestionsProducer.produce(brandToken, "candles")
        }.isBadRequest()
    }

    @Test
    fun `rethrows permission denied exceptions`() {
        every {
            brandPageSearchSuggestionsClientStub.getSuggestions(brandToken = brandToken.id, query = "candles")
        } throws GrpcException(GrpcStatus.PERMISSION_DENIED, "Forbidden")

        assertThatThrownBy {
            brandPageSearchSuggestionsProducer.produce(brandToken, "candles")
        }.isForbidden()
    }

    @Test
    fun `swallows other grpc exceptions and returns empty response`() {
        every {
            brandPageSearchSuggestionsClientStub.getSuggestions(brandToken = brandToken.id, query = "candles")
        } throws GrpcException(GrpcStatus.INTERNAL, "Internal Server Error")

        val result = brandPageSearchSuggestionsProducer.produce(brandToken, "candles")

        assertThat(result).isEqualTo(GetBrandPageSearchSuggestionsSduiResponse())
    }
}
