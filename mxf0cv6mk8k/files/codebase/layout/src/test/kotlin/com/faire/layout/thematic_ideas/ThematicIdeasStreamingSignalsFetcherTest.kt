package com.faire.layout.thematic_ideas

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProductData
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProductData
import com.faire.proto.inference.streaming.StreamingSearchedQuery
import com.faire.proto.inference.streaming.StreamingSearchedQueryData
import com.faire.proto.rfc3339.Timestamp
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.RECOMMENDATIONS_INFRASTRUCTURE)
internal class ThematicIdeasStreamingSignalsFetcherTest {
    private val retailerToken = Token.generate<RETAILER>()
    private val streamingFeatureStore = mockk<StreamingFeatureStore> {
        every { getNonFeature(NonFeatureTypes.ClickedProducts, any<List<String>>()) } returns mapOf()
        every { getNonFeature(NonFeatureTypes.SearchedQueries, any<List<String>>()) } returns mapOf()
        every { getNonFeature(NonFeatureTypes.CartedProducts, any<List<String>>()) } returns mapOf()
    }
    private val fetcher = ThematicIdeasStreamingSignalsFetcher(streamingFeatureStore)

    @Test
    fun `orders clicked products newest first and dedupes`() {
        val clicks = (1..3).map { clicked("p_$it", seconds = it.toLong()) } + clicked("p_1", seconds = 4)
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, listOf(retailerToken.id))
        } returns mapOf(retailerToken.id to StreamingClickedProductData(clickedProducts = clicks))

        val signals = fetcher.fetch(setOf(retailerToken)).getValue(retailerToken)

        assertThat(signals.clickedProductTokens).containsExactly("p_1", "p_3", "p_2")
    }

    @Test
    fun `trims, caps, and dedupes search queries, keeping the two newest`() {
        val prefix = "q".repeat(ThematicIdeasGenerationDataSizer.MAX_SEARCH_QUERY_CHARS)
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.SearchedQueries, listOf(retailerToken.id))
        } returns mapOf(
            retailerToken.id to StreamingSearchedQueryData(
                searchedQueries = listOf(
                    StreamingSearchedQuery(query = " ", timestamp = Timestamp(seconds = 6)),
                    StreamingSearchedQuery(query = "${prefix}one", timestamp = Timestamp(seconds = 5)),
                    StreamingSearchedQuery(query = "${prefix}two", timestamp = Timestamp(seconds = 4)),
                    StreamingSearchedQuery(query = " candles ", timestamp = Timestamp(seconds = 3)),
                    StreamingSearchedQuery(query = "candles", timestamp = Timestamp(seconds = 2)),
                    StreamingSearchedQuery(query = "vases", timestamp = Timestamp(seconds = 1)),
                ),
            ),
        )

        val signals = fetcher.fetch(setOf(retailerToken)).getValue(retailerToken)

        assertThat(signals.searchQueries).containsExactly(prefix, "candles")
    }

    @Test
    fun `keeps the latest state per carted product and drops items removed from the cart`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, listOf(retailerToken.id))
        } returns mapOf(
            retailerToken.id to StreamingCartedProductData(
                cartedProducts = listOf(
                    carted("p_ordered", isCheckedOut = false, seconds = 1),
                    carted("p_ordered", isCheckedOut = true, seconds = 2),
                    carted("p_removed", isCheckedOut = false, seconds = 3, quantity = 0),
                    carted("p_in_cart", isCheckedOut = false, seconds = 4),
                    carted("", isCheckedOut = false, seconds = 5),
                ),
            ),
        )

        val signals = fetcher.fetch(setOf(retailerToken)).getValue(retailerToken)

        assertThat(signals.cartedProductTokens).containsExactly("p_in_cart", "p_ordered")
    }

    @Test
    fun `degrades a failing source to empty without dropping the other sources`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, listOf(retailerToken.id))
        } throws RuntimeException("clicked products unavailable")
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.SearchedQueries, listOf(retailerToken.id))
        } returns mapOf(
            retailerToken.id to StreamingSearchedQueryData(
                searchedQueries = listOf(StreamingSearchedQuery(query = "candles", timestamp = Timestamp(seconds = 1))),
            ),
        )

        val signals = fetcher.fetch(setOf(retailerToken)).getValue(retailerToken)

        assertThat(signals.clickedProductTokens).isEmpty()
        assertThat(signals.searchQueries).containsExactly("candles")
        assertThat(signals.cartedProductTokens).isEmpty()
    }

    @Test
    fun `batches identifiers into chunks of 100 per non-feature type`() {
        val retailerTokens = (1..150).mapToSet { Token.generate<RETAILER>() }

        val clickedChunks = mutableListOf<List<String>>()
        val queryChunks = mutableListOf<List<String>>()
        val cartedChunks = mutableListOf<List<String>>()
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, capture(clickedChunks))
        } returns mapOf()
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.SearchedQueries, capture(queryChunks))
        } returns mapOf()
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, capture(cartedChunks))
        } returns mapOf()

        fetcher.fetch(retailerTokens)

        for (chunks in listOf(clickedChunks, queryChunks, cartedChunks)) {
            assertThat(chunks.map { it.size }).containsExactly(100, 50)
            assertThat(chunks.flatten()).containsExactlyInAnyOrderElementsOf(retailerTokens.map { it.id })
        }
    }

    private fun clicked(productToken: String, seconds: Long): StreamingClickedProduct {
        return StreamingClickedProduct(
            product = ProductForStreamingClickedProduct(productToken = productToken),
            timestamp = Timestamp(seconds = seconds),
        )
    }

    private fun carted(
        productToken: String,
        isCheckedOut: Boolean,
        seconds: Long,
        quantity: Long? = null,
    ): StreamingCartedProduct {
        return StreamingCartedProduct(
            product = ProductForStreamingCartedProduct(
                productToken = productToken,
                isCheckedOut = isCheckedOut,
                quantity = quantity,
            ),
            timestamp = Timestamp(seconds = seconds),
        )
    }
}
