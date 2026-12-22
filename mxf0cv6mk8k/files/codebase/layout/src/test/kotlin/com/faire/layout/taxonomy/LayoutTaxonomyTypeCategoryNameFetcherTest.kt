package com.faire.layout.taxonomy

import com.faire.category.TaxonomyTypeCategoryFetcher
import com.faire.category.TaxonomyTypeCategoryFetcher.DataLoader.CategoryTreeNodeData
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.cache.FakeRedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val CANDLES_PATH = "Home Decor|Candles & Holders|Candles"
private const val HOME_DECOR_PATH = "Home Decor"
private const val MUGS_PATH = "Kitchen & Tabletop|Drinkware|Mugs"
private const val CANDLES_DISPLAY_NAME = "Candles"
private const val HOME_DECOR_DISPLAY_NAME = "Home Decor"
private const val MUGS_DISPLAY_NAME = "Mugs"

@TagProductArea(ProductArea.NAVIGATION_TREE_UX)
internal class LayoutTaxonomyTypeCategoryNameFetcherTest {
    private val taxonomyTypeCategoryFetcher = mockk<TaxonomyTypeCategoryFetcher>(relaxed = true)
    private val loadedBatches = mutableListOf<Set<Token<TAXONOMY_TYPE>>>()
    private val nodesByToken = mutableMapOf<Token<TAXONOMY_TYPE>, List<CategoryTreeNodeData>>()
    private val dataLoader = mockk<TaxonomyTypeCategoryFetcher.DataLoader> {
        every { getCategoryTreeNodesByTaxonomyTypeTokens(any()) } answers {
            val requestedTokens = firstArg<Set<Token<TAXONOMY_TYPE>>>()
            loadedBatches.add(requestedTokens)
            requestedTokens.mapNotNull { token -> nodesByToken[token]?.let { token to it } }.toMap()
        }
    }
    private val fetcher = LayoutTaxonomyTypeCategoryNameFetcher(
        taxonomyTypeCategoryFetcher = taxonomyTypeCategoryFetcher,
        dataLoader = dataLoader,
        redisOnlyCacheProvider = FakeRedisOnlyCacheProvider(),
    )

    @Test
    fun `returns empty map without calling data loader when given no tokens`() {
        val result = fetcher.getCategoryPathIdentifiers(listOf())

        assertThat(result).isEmpty()
        assertThat(loadedBatches).isEmpty()
    }

    @Test
    fun `loads category paths on cache miss and serves subsequent calls from cache`() {
        val candleToken = Token.generate<TAXONOMY_TYPE>()
        nodesByToken[candleToken] = listOf(
            CategoryTreeNodeData(
                englishDisplayName = HOME_DECOR_DISPLAY_NAME,
                pathIdentifier = HOME_DECOR_PATH,
                treeLevel = 1,
            ),
            CategoryTreeNodeData(
                englishDisplayName = CANDLES_DISPLAY_NAME,
                pathIdentifier = CANDLES_PATH,
                treeLevel = 3,
            ),
        )

        val firstResult = fetcher.getCategoryPathIdentifiers(listOf(candleToken.id, candleToken.id))
        val secondResult = fetcher.getCategoryPathIdentifiers(listOf(candleToken.id))

        assertThat(firstResult).isEqualTo(mapOf(candleToken.id to listOf(HOME_DECOR_PATH, CANDLES_PATH)))
        assertThat(secondResult).isEqualTo(firstResult)
        assertThat(loadedBatches).containsExactly(setOf(candleToken))
    }

    @Test
    fun `loads only uncached tokens on partial cache hit`() {
        val candleToken = Token.generate<TAXONOMY_TYPE>()
        val mugToken = Token.generate<TAXONOMY_TYPE>()
        nodesByToken[candleToken] = listOf(
            CategoryTreeNodeData(
                englishDisplayName = CANDLES_DISPLAY_NAME,
                pathIdentifier = CANDLES_PATH,
                treeLevel = 3,
            ),
        )
        nodesByToken[mugToken] = listOf(
            CategoryTreeNodeData(
                englishDisplayName = MUGS_DISPLAY_NAME,
                pathIdentifier = MUGS_PATH,
                treeLevel = 3,
            ),
        )

        fetcher.getCategoryPathIdentifiers(listOf(candleToken.id))
        val combinedResult = fetcher.getCategoryPathIdentifiers(listOf(candleToken.id, mugToken.id))

        assertThat(combinedResult).isEqualTo(
            mapOf(
                candleToken.id to listOf(CANDLES_PATH),
                mugToken.id to listOf(MUGS_PATH),
            ),
        )
        assertThat(loadedBatches).containsExactly(setOf(candleToken), setOf(mugToken))
    }

    @Test
    fun `caches empty results for uncategorized taxonomy types and omits them from returned map`() {
        val candleToken = Token.generate<TAXONOMY_TYPE>()
        val uncategorizedToken = Token.generate<TAXONOMY_TYPE>()
        nodesByToken[candleToken] = listOf(
            CategoryTreeNodeData(
                englishDisplayName = CANDLES_DISPLAY_NAME,
                pathIdentifier = CANDLES_PATH,
                treeLevel = 3,
            ),
        )

        val firstResult = fetcher.getCategoryPathIdentifiers(listOf(candleToken.id, uncategorizedToken.id))
        val secondResult = fetcher.getCategoryPathIdentifiers(listOf(uncategorizedToken.id))

        assertThat(firstResult).isEqualTo(mapOf(candleToken.id to listOf(CANDLES_PATH)))
        assertThat(secondResult).isEmpty()
        assertThat(loadedBatches).containsExactly(setOf(candleToken, uncategorizedToken))
    }

    @Test
    fun `invalidating a negative-cached taxonomy type reloads newly mapped category paths`() {
        val candleToken = Token.generate<TAXONOMY_TYPE>()

        val initialResult = fetcher.getCategoryPathIdentifiers(listOf(candleToken.id))
        assertThat(initialResult).isEmpty()

        nodesByToken[candleToken] = listOf(
            CategoryTreeNodeData(
                englishDisplayName = CANDLES_DISPLAY_NAME,
                pathIdentifier = CANDLES_PATH,
                treeLevel = 3,
            ),
        )
        fetcher.invalidateCategoryPathIdentifiers(listOf(candleToken))

        val reloadedResult = fetcher.getCategoryPathIdentifiers(listOf(candleToken.id))
        assertThat(reloadedResult).isEqualTo(mapOf(candleToken.id to listOf(CANDLES_PATH)))
        assertThat(loadedBatches).containsExactly(setOf(candleToken), setOf(candleToken))
    }

    @Test
    fun `delegates category display names lookup to taxonomy type category fetcher`() {
        val candleToken = Token.generate<TAXONOMY_TYPE>()
        val expected = mapOf(candleToken to listOf(CANDLES_DISPLAY_NAME))
        every {
            taxonomyTypeCategoryFetcher.getCategoryDisplayNamesForTaxonomyTypeIds(listOf(candleToken))
        } returns expected

        val result = fetcher.getCategoryDisplayNamesForTaxonomyTypeIds(listOf(candleToken))

        assertThat(result).isEqualTo(expected)
    }
}
