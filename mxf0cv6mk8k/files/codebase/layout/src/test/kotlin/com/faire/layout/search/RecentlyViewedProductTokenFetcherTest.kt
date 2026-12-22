package com.faire.layout.search

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.getTimestamp
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.inference.features.NonFeatureTypes
import com.faire.inference.features.StreamingFeatureStore
import com.faire.proto.inference.streaming.ProductForStreamingCartedProduct
import com.faire.proto.inference.streaming.ProductForStreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingCartedProduct
import com.faire.proto.inference.streaming.StreamingCartedProductData
import com.faire.proto.inference.streaming.StreamingClickedProduct
import com.faire.proto.inference.streaming.StreamingClickedProductData
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.SEARCH)
internal class RecentlyViewedProductTokenFetcherTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val clock = mockk<Clock>(relaxed = true)
    private val streamingFeatureStore = mockk<StreamingFeatureStore>()

    private val retailerToken: Token<RETAILER> = "r_test".toToken()
    private val now = DateTime(2026, 4, 15, 12, 0, 0)

    private lateinit var fetcher: RecentlyViewedProductTokenFetcher

    @Before
    fun setUp() {
        fetcher = RecentlyViewedProductTokenFetcher(
            clock = clock,
            streamingFeatureStore = streamingFeatureStore,
        )
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, retailerToken.id)
        } returns null
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id)
        } returns null
    }

    private fun clicked(vararg tokens: Pair<String, DateTime?>): StreamingClickedProductData {
        return StreamingClickedProductData(
            clickedProducts = tokens.map { (token, ts) ->
                StreamingClickedProduct(
                    product = ProductForStreamingClickedProduct(productToken = token),
                    timestamp = ts?.getTimestamp(),
                )
            },
        )
    }

    private fun carted(vararg entries: Triple<String, Boolean, DateTime?>): StreamingCartedProductData {
        return StreamingCartedProductData(
            cartedProducts = entries.map { (token, checkedOut, ts) ->
                StreamingCartedProduct(
                    product = ProductForStreamingCartedProduct(
                        productToken = token,
                        isCheckedOut = checkedOut,
                    ),
                    timestamp = ts?.getTimestamp(),
                )
            },
        )
    }

    @Test
    fun `no carted products - returns only clicked tokens`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id)
        } returns clicked("p1" to now.minusHours(1), "p2" to now.minusHours(2))

        val result = fetcher.getRecentlyViewedProducts(retailerToken, maxTokens = 10)

        assertThat(result).containsExactly("p1", "p2")
    }

    @Test
    fun `non-checked-out carted product is merged in with clicked products`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id)
        } returns clicked("p1" to now.minusHours(3))
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, retailerToken.id)
        } returns carted(Triple("p2", false, now.minusHours(1)))

        val result = fetcher.getRecentlyViewedProducts(retailerToken, maxTokens = 10)

        assertThat(result).containsExactly("p2", "p1")
    }

    @Test
    fun `checked-out carted product is excluded`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id)
        } returns clicked("p1" to now.minusHours(2), "p2" to now.minusHours(3))
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, retailerToken.id)
        } returns carted(Triple("p2", true, now.minusHours(1)))

        val result = fetcher.getRecentlyViewedProducts(retailerToken, maxTokens = 10)

        assertThat(result).containsExactly("p1")
    }

    @Test
    fun `tokens are sorted by timestamp desc - carted beats older clicked`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id)
        } returns clicked("p1" to now.minusHours(3), "p2" to now.minusHours(5))
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, retailerToken.id)
        } returns carted(
            Triple("p3", false, now.minusHours(1)),
            Triple("p4", false, now.minusHours(4)),
        )

        val result = fetcher.getRecentlyViewedProducts(retailerToken, maxTokens = 10)

        // Expected order: p3 (1h) > p1 (3h) > p4 (4h) > p2 (5h)
        assertThat(result).containsExactly("p3", "p1", "p4", "p2")
    }

    @Test
    fun `storedTokens are appended after real-time tokens when not already present`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id)
        } returns clicked("p1" to now.minusHours(1))
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, retailerToken.id)
        } returns carted(Triple("p2", false, now.minusHours(2)))

        val result = fetcher.getRecentlyViewedProducts(
            retailerToken,
            offlineRetrievedProductTokens = listOf("p3", "p1"), // p1 already in merged, p3 is new
            maxTokens = 10,
        )

        // p1 (1h) > p2 (2h cart) then stored appendix: p3 (p1 already present)
        assertThat(result).containsExactly("p1", "p2", "p3")
    }

    @Test
    fun `maxTokens is respected`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id)
        } returns clicked("p1" to now.minusHours(1), "p2" to now.minusHours(2), "p3" to now.minusHours(3))
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, retailerToken.id)
        } returns carted(Triple("p4", false, now.minusHours(4)))

        val result = fetcher.getRecentlyViewedProducts(retailerToken, maxTokens = 2)

        assertThat(result).hasSize(2).containsExactly("p1", "p2")
    }

    @Test
    fun `checked-out product is always excluded regardless of timestamp`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id)
        } returns clicked("p1" to now.minusHours(1))
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, retailerToken.id)
        } returns carted(Triple("p1", true, now.minusDays(15)))

        val result = fetcher.getRecentlyViewedProducts(retailerToken, maxTokens = 10)

        assertThat(result).isEmpty()
    }

    @Test
    fun `tokens are sorted by timestamp desc for same product with different carted and clicked times`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id)
        } returns clicked("p1" to now.minusHours(3), "p2" to now.minusHours(5))
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, retailerToken.id)
        } returns carted(
            Triple("p1", false, now.minusHours(1)),
            Triple("p3", false, now.minusHours(4)),
        )

        val result = fetcher.getRecentlyViewedProducts(retailerToken, maxTokens = 10)

        // Expected order: p1 (1h) > p3 (4h) > p2 (5h)
        assertThat(result).containsExactly("p1", "p3", "p2")
    }

    @Test
    fun `visit override skips click non-features and still merges carted and checkout`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, retailerToken.id)
        } returns carted(
            Triple("p2", false, now.minusHours(1)),
            Triple("p3", true, now.minusHours(2)),
        )

        val result = fetcher.getRecentlyViewedProductsFromVisits(
            retailerToken = retailerToken,
            visitedProductsWithTime = listOf(
                "p1" to now.minusHours(3),
                "p3" to now.minusHours(4),
            ),
            maxTokens = 10,
        )

        // p2 carted 1h, p1 visit 3h; p3 is checked out in the last 14d so dropped
        assertThat(result).containsExactly("p2", "p1")
        verify(exactly = 0) {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.ClickedProducts, retailerToken.id)
        }
    }

    @Test
    fun `visit override still appends stored tokens after real-time tokens`() {
        every {
            streamingFeatureStore.getNonFeature(NonFeatureTypes.CartedProducts, retailerToken.id)
        } returns carted(Triple("p2", false, now.minusHours(2)))

        val result = fetcher.getRecentlyViewedProductsFromVisits(
            retailerToken = retailerToken,
            visitedProductsWithTime = listOf("p1" to now.minusHours(1)),
            offlineRetrievedProductTokens = listOf("p3", "p1"),
            maxTokens = 10,
        )

        assertThat(result).containsExactly("p1", "p2", "p3")
    }
}
