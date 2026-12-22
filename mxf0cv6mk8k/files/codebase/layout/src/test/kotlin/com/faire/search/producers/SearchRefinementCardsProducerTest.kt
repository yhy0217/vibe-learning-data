package com.faire.search.producers

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.layout.persistence.DbProduct
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.RefinementKind.NARROWING
import com.faire.search.SearchRefinementShownCounter
import com.faire.search.SearchRefinementShownCounter.Labels.PLACEMENT
import com.faire.search.SearchRefinementShownCounter.Labels.STAGE
import com.faire.search.SearchRefinementShownCounter.Stage.DEDUPLICATED
import com.faire.search.SearchRefinementShownCounter.Stage.NO_PRODUCTS
import com.faire.search.SearchRefinementShownCounter.Stage.SUCCESS
import com.faire.search.producers.RefinementCardPlacement.GRID_END
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
@ExtendWith(TestMetricsExtension::class)
internal class SearchRefinementCardsProducerTest {

    private val wireCache = mockk<WireCache>(relaxed = true)
    private val producer = SearchRefinementCardsProducer(wireCache = wireCache)

    private fun layoutProductWithImage(imageUrl: String = "https://test.com/img.png"): LayoutProduct {
        return LayoutProduct(images = listOf(Image(url = imageUrl)))
    }

    private fun assertNoSearchRefinementMetricsRecorded() {
        assertThatMetric(SearchRefinementShownCounter).withLabels(STAGE.withAnyValue, PLACEMENT.withAnyValue).recordedNoMetrics()
    }

    private fun cardWithProducts(
        displayText: String,
        refinementQuery: String,
        productTokens: List<Token<TokenType.PRODUCT>>,
        placement: RefinementCardPlacement = GRID_END,
    ): SearchRefinementCardProductsProducer.RefinementCardWithProducts {
        return SearchRefinementCardProductsProducer.RefinementCardWithProducts(
            displayText = displayText,
            refinementQuery = refinementQuery,
            products = productTokens,
            kind = NARROWING,
            placement = placement,
        )
    }

    @Test
    fun `returns empty list when refinementCardsWithProducts is empty`() {
        val result = producer.produces(refinementCardsWithProducts = listOf())

        assertThat(result).isEqualTo(RefinementCardsByPlacement(mapOf()))
        assertNoSearchRefinementMetricsRecorded()
    }

    @Test
    fun `returns empty list and increments NO_PRODUCTS when fewer than 3 cards with products`() {
        val token1 = Token.generate<TokenType.PRODUCT>()
        val token2 = Token.generate<TokenType.PRODUCT>()
        every {
            wireCache.getEntitiesBatchedString<TokenType.PRODUCT, LayoutProduct, DbProduct>(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns mapOf(
            token1.id to layoutProductWithImage("https://a.com/1.png"),
            token2.id to layoutProductWithImage("https://a.com/2.png"),
        )

        val result = producer.produces(
            refinementCardsWithProducts = listOf(
                cardWithProducts("A", "q-a", listOf(token1)),
                cardWithProducts("B", "q-b", listOf(token2)),
            ),
        )[GRID_END]

        assertThat(result).isEmpty()
        assertThatMetric(SearchRefinementShownCounter)
            .withLabels(PLACEMENT withValue GRID_END, STAGE withValue NO_PRODUCTS)
            .hasCountOf(1)
    }

    @Test
    fun `returns 3 refinement cards and increments SUCCESS when 3 cards have distinct product images`() {
        val token1 = Token.generate<TokenType.PRODUCT>()
        val token2 = Token.generate<TokenType.PRODUCT>()
        val token3 = Token.generate<TokenType.PRODUCT>()
        every {
            wireCache.getEntitiesBatchedString<TokenType.PRODUCT, LayoutProduct, DbProduct>(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns mapOf(
            token1.id to layoutProductWithImage("https://a.com/1.png"),
            token2.id to layoutProductWithImage("https://a.com/2.png"),
            token3.id to layoutProductWithImage("https://a.com/3.png"),
        )

        val result = producer.produces(
            refinementCardsWithProducts = listOf(
                cardWithProducts("A", "Q-A", listOf(token1)),
                cardWithProducts("B", "Q-B", listOf(token2)),
                cardWithProducts("C", "Q-C", listOf(token3)),
            ),
        )[GRID_END]

        assertThat(result).hasSize(3)
        assertThat(result.map { it.displayText }).containsExactly("A", "B", "C")
        assertThat(result.map { it.refinementQuery }).containsExactly("q-a", "q-b", "q-c")
        assertThat(result.map { it.image.url }).containsExactly(
            "https://a.com/1.png",
            "https://a.com/2.png",
            "https://a.com/3.png",
        )
        assertThat(result.map { it.image.optimizedUrl }).containsOnlyNulls()
        assertThatMetric(SearchRefinementShownCounter)
            .withLabels(PLACEMENT withValue GRID_END, STAGE withValue SUCCESS)
            .hasCountOf(1)
    }

    @Test
    fun `returns empty list and increments DEDUPLICATED when after dedupe fewer than 3 cards`() {
        val token1 = Token.generate<TokenType.PRODUCT>()
        val token2 = Token.generate<TokenType.PRODUCT>()
        every {
            wireCache.getEntitiesBatchedString<TokenType.PRODUCT, LayoutProduct, DbProduct>(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns mapOf(
            token1.id to layoutProductWithImage("https://a.com/1.png"),
            token2.id to layoutProductWithImage("https://a.com/2.png"),
        )

        val result = producer.produces(
            refinementCardsWithProducts = listOf(
                cardWithProducts("A", "q-a", listOf(token1)),
                cardWithProducts("B", "q-b", listOf(token1)),
                cardWithProducts("C", "q-c", listOf(token1)),
            ),
        )[GRID_END]

        assertThat(result).isEmpty()
        assertThatMetric(SearchRefinementShownCounter)
            .withLabels(PLACEMENT withValue GRID_END, STAGE withValue DEDUPLICATED)
            .hasCountOf(1)
    }

    @Test
    fun `deduplicates by product token and returns 3 when 3 distinct images available`() {
        val token1 = Token.generate<TokenType.PRODUCT>()
        val token2 = Token.generate<TokenType.PRODUCT>()
        val token3 = Token.generate<TokenType.PRODUCT>()
        every {
            wireCache.getEntitiesBatchedString<TokenType.PRODUCT, LayoutProduct, DbProduct>(
                any(),
                any(),
                any(),
                any(),
                any(),
            )
        } returns mapOf(
            token1.id to layoutProductWithImage("https://a.com/1.png"),
            token2.id to layoutProductWithImage("https://a.com/2.png"),
            token3.id to layoutProductWithImage("https://a.com/3.png"),
        )

        val result = producer.produces(
            refinementCardsWithProducts = listOf(
                cardWithProducts("A", "Query-A", listOf(token1, token2)),
                cardWithProducts("B", "Query-B", listOf(token2, token3)),
                cardWithProducts("C", "Query-C", listOf(token3, token1)),
            ),
        )[GRID_END]

        assertThat(result).hasSize(3)
        assertThat(result.map { it.displayText }).containsExactly("A", "B", "C")
        assertThat(result.map { it.refinementQuery }).containsExactly("query-a", "query-b", "query-c")
        assertThatMetric(SearchRefinementShownCounter)
            .withLabels(PLACEMENT withValue GRID_END, STAGE withValue SUCCESS)
            .hasCountOf(1)
    }
}
