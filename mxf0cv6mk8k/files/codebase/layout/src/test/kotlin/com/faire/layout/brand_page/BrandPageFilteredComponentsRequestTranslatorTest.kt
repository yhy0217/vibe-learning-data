package com.faire.layout.brand_page

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.BrandPageFilteredComponentsRequestTranslator.toSearchProductsFromBrandRequest
import com.faire.proto.data.GetBrandPageSDUIFilteredComponentsRequest
import com.faire.proto.data.RankingBoost
import com.faire.proto.data.RequestPaginationData
import com.faire.proto.data.SearchMakerProductsRequest
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.filters.SearchFilterKeys.CATEGORY_KEY_PREFIX
import com.faire.search.filters.SearchFilterKeys.SORTING_KEY_PREFIX
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val BRAND_TOKEN = "b_token"
private val PAGINATION = RequestPaginationData(pageNumber = 2L, pageSize = 60L)

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFilteredComponentsRequestTranslatorTest {
    @Test
    fun `passes filterKeys through unchanged`() {
        val filterKeys = listOf(
            "${CATEGORY_KEY_PREFIX}women|apparel_2",
            "${SORTING_KEY_PREFIX}newest",
            "color:blue",
        )

        val translated = toSearchProductsFromBrandRequest(
            GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = BRAND_TOKEN,
                filterKeys = filterKeys,
                rankingBoost = RankingBoost(selectedCategory = "women|apparel_2"),
                paginationData = PAGINATION,
            ),
        )

        assertThat(translated.filterKeys).isEqualTo(filterKeys)
        assertThat(translated.rankingBoost?.selectedCategory).isEqualTo("women|apparel_2")
        assertThat(translated.rankingBoost?.sortBy).isNull()
    }

    @ParameterizedTest
    @EnumSource(
        value = RankingBoost.SortBy::class,
        names = [
            "FEATURED",
            "BRAND_ARRANGEMENT",
            "NEWEST",
            "RETAIL_PRICE_ASC",
            "RETAIL_PRICE_DESC",
        ],
    )
    fun `rejects user-facing rankingBoost sortBy`(sortBy: RankingBoost.SortBy) {
        assertThatThrownBy {
            toSearchProductsFromBrandRequest(
                GetBrandPageSDUIFilteredComponentsRequest(
                    brandToken = BRAND_TOKEN,
                    rankingBoost = RankingBoost(sortBy = sortBy),
                    paginationData = PAGINATION,
                ),
            )
        }.isBadRequest(
            "rankingBoost.sortBy ${sortBy.name} is a user-facing sort; " +
                "pass it via filterKeys as sorting:${sortBy.name.lowercase()}",
        )
    }

    @ParameterizedTest
    @EnumSource(
        value = RankingBoost.SortBy::class,
        mode = EnumSource.Mode.EXCLUDE,
        names = [
            "SORT_BY_UNKNOWN",
            "FEATURED",
            "BRAND_ARRANGEMENT",
            "NEWEST",
            "RETAIL_PRICE_ASC",
            "RETAIL_PRICE_DESC",
        ],
    )
    fun `maps ranking-only SortBy onto search rankingBoost`(sortBy: RankingBoost.SortBy) {
        val translated = toSearchProductsFromBrandRequest(
            GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = BRAND_TOKEN,
                filterKeys = listOf("${SORTING_KEY_PREFIX}featured"),
                rankingBoost = RankingBoost(sortBy = sortBy),
                paginationData = PAGINATION,
            ),
        )

        assertThat(translated.filterKeys).containsExactly("${SORTING_KEY_PREFIX}featured")
        assertThat(translated.rankingBoost?.sortBy?.name).isEqualTo(sortBy.name)
    }

    @Test
    fun `null and SORT_BY_UNKNOWN rankingBoost sortBy map to null`() {
        val withoutSortBy = toSearchProductsFromBrandRequest(
            GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = BRAND_TOKEN,
                rankingBoost = RankingBoost(selectedCategory = "All Products"),
                paginationData = PAGINATION,
            ),
        )
        assertThat(withoutSortBy.rankingBoost?.sortBy).isNull()
        assertThat(withoutSortBy.rankingBoost?.selectedCategory).isEqualTo("All Products")

        val unknownSortBy = toSearchProductsFromBrandRequest(
            GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = BRAND_TOKEN,
                rankingBoost = RankingBoost(sortBy = RankingBoost.SortBy.SORT_BY_UNKNOWN),
                paginationData = PAGINATION,
            ),
        )
        assertThat(unknownSortBy.rankingBoost?.sortBy).isNull()

        val withoutRankingBoost = toSearchProductsFromBrandRequest(
            GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = BRAND_TOKEN,
                paginationData = PAGINATION,
            ),
        )
        assertThat(withoutRankingBoost.rankingBoost).isNull()
    }

    @Test
    fun `preserves from-brand knobs`() {
        val expectedReferrer = SearchRequestReferrer(
            referrerType = SearchRequestReferrer.SearchRequestReferrerType.NONE,
        )
        val expectedProductContainerDefinition = ProductContainerDefinition(
            productSurfaceContainer = ProductSurfaceContainer.BRAND_PRODUCT_SEARCH_RESULTS_PRODUCTS,
        )

        val translated = toSearchProductsFromBrandRequest(
            request = GetBrandPageSDUIFilteredComponentsRequest(
                brandToken = BRAND_TOKEN,
                query = "candles",
                filterKeys = listOf("${CATEGORY_KEY_PREFIX}All Products", "color:blue"),
                paginationData = PAGINATION,
                rankingBoost = RankingBoost(
                    shouldUseSortingHint = true,
                    sortBy = RankingBoost.SortBy.BOOST_PRODUCTS_QUERY,
                    selectedCategory = "All Products",
                    referrerCategory = "home",
                    referrerSearch = "candles",
                    referrerFilters = listOf("color:blue"),
                    referrerProducts = listOf("p_token"),
                ),
                referrer = expectedReferrer,
                returnRetrievalAndRankingDebugInfo = true,
            ),
            productContainerDefinition = expectedProductContainerDefinition,
        )

        with(translated) {
            assertThat(brandToken).isEqualTo(BRAND_TOKEN)
            assertThat(query).isEqualTo("candles")
            assertThat(pageNumber).isEqualTo(2L)
            assertThat(pageSize).isEqualTo(60L)
            assertThat(referrer).isEqualTo(expectedReferrer)
            assertThat(returnRetrievalAndRankingDebugInfo).isTrue()
            assertThat(productContainerDefinition).isEqualTo(expectedProductContainerDefinition)
            assertThat(filterKeys).containsExactly("${CATEGORY_KEY_PREFIX}All Products", "color:blue")
        }

        with(translated.rankingBoost!!) {
            assertThat(shouldUseSortingHint).isTrue()
            assertThat(sortBy).isEqualTo(SearchMakerProductsRequest.SortBy.BOOST_PRODUCTS_QUERY)
            assertThat(selectedCategory).isEqualTo("All Products")
            assertThat(referrerCategory).isEqualTo("home")
            assertThat(referrerSearch).isEqualTo("candles")
            assertThat(referrerFilters).containsExactly("color:blue")
            assertThat(referrerProducts).containsExactly("p_token")
        }
    }
}
