package com.faire.layout.brand_page

import com.faire.category.CategoryNames
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.search.filters.SearchFilterKeys
import com.faire.search.filters.SearchFilterKeys.CATEGORY_KEY_PREFIX
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val THIS_WEEK_KEY = "category:New Arrivals|this_week"
private const val ONE_TO_TWO_WEEKS_KEY = "category:New Arrivals|one_to_two_weeks_ago"
private const val TWO_TO_FOUR_WEEKS_KEY = "category:New Arrivals|two_to_four_weeks_ago"

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageShowFiltersResolverTest {
    @Test
    fun `control bestsellers with results hides filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = false,
                filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY),
                totalResults = 10L,
            ),
        ).isFalse()
    }

    @Test
    fun `control new arrivals with results hides filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = false,
                filterKeys = listOf(SearchFilterKeys.NEW_ARRIVALS_KEY),
                totalResults = 10L,
            ),
        ).isFalse()
    }

    @Test
    fun `control customizable with results hides filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = false,
                filterKeys = listOf("$CATEGORY_KEY_PREFIX${CategoryNames.MAKER_CUSTOMIZABLE}"),
                totalResults = 10L,
            ),
        ).isFalse()
    }

    @Test
    fun `control sale with results hides filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = false,
                filterKeys = listOf("$CATEGORY_KEY_PREFIX${CategoryNames.SALE}"),
                totalResults = 10L,
            ),
        ).isFalse()
    }

    @Test
    fun `control all products with results shows filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = false,
                filterKeys = listOf(SearchFilterKeys.ALL_PRODUCTS_KEY),
                totalResults = 10L,
            ),
        ).isTrue()
    }

    @Test
    fun `control with no filter keys and results shows filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = false,
                filterKeys = listOf(),
                totalResults = 10L,
            ),
        ).isTrue()
    }

    @Test
    fun `control taxonomy category with results shows filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = false,
                filterKeys = listOf("category:women|apparel_2"),
                totalResults = 10L,
            ),
        ).isTrue()
    }

    @Test
    fun `treatment bestsellers with results shows filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = true,
                filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY),
                totalResults = 10L,
            ),
        ).isTrue()
    }

    @Test
    fun `treatment customizable with results shows filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = true,
                filterKeys = listOf("$CATEGORY_KEY_PREFIX${CategoryNames.MAKER_CUSTOMIZABLE}"),
                totalResults = 10L,
            ),
        ).isTrue()
    }

    @Test
    fun `treatment new arrivals with results shows filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = true,
                filterKeys = listOf(SearchFilterKeys.NEW_ARRIVALS_KEY),
                totalResults = 10L,
            ),
        ).isTrue()
    }

    @Test
    fun `control bestsellers with zero results hides filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = false,
                filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY),
                totalResults = 0L,
            ),
        ).isFalse()
    }

    @Test
    fun `treatment bestsellers with zero results shows filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = true,
                filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY),
                totalResults = 0L,
            ),
        ).isTrue()
    }

    @Test
    fun `control empty unfiltered zero results hides filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = false,
                filterKeys = listOf(),
                totalResults = 0L,
            ),
        ).isFalse()
    }

    @Test
    fun `control non-featured filter with zero results shows filters`() {
        assertThat(
            shouldShowFilters(
                isNavUxTreatment = false,
                filterKeys = listOf("color:red"),
                totalResults = 0L,
            ),
        ).isTrue()
    }

    @Test
    fun `bestsellers is not a user-visible filter`() {
        assertThat(
            BrandPageShowFiltersResolver.hasUserVisibleFilters(
                filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY),
            ),
        ).isFalse()
    }

    @Test
    fun `color filter is a user-visible filter`() {
        assertThat(
            BrandPageShowFiltersResolver.hasUserVisibleFilters(
                filterKeys = listOf("color:red"),
            ),
        ).isTrue()
    }

    @Test
    fun `featured tab plus color filter is user-visible`() {
        assertThat(
            BrandPageShowFiltersResolver.hasUserVisibleFilters(
                filterKeys = listOf(SearchFilterKeys.BESTSELLERS_KEY, "color:red"),
            ),
        ).isTrue()
    }

    @Test
    fun `empty filter keys are not user-visible filters`() {
        assertThat(
            BrandPageShowFiltersResolver.hasUserVisibleFilters(
                filterKeys = listOf(),
            ),
        ).isFalse()
    }

    @ParameterizedTest
    @ValueSource(strings = [THIS_WEEK_KEY, ONE_TO_TWO_WEEKS_KEY, TWO_TO_FOUR_WEEKS_KEY])
    fun `control window key with results hides filters`(key: String) {
        assertThat(shouldShowFilters(isNavUxTreatment = false, filterKeys = listOf(key), totalResults = 10L)).isFalse()
    }

    @ParameterizedTest
    @ValueSource(strings = [THIS_WEEK_KEY, ONE_TO_TWO_WEEKS_KEY, TWO_TO_FOUR_WEEKS_KEY])
    fun `window key is not a user-visible filter`(key: String) {
        assertThat(BrandPageShowFiltersResolver.hasUserVisibleFilters(listOf(key))).isFalse()
    }

    @ParameterizedTest
    @ValueSource(strings = [THIS_WEEK_KEY, ONE_TO_TWO_WEEKS_KEY, TWO_TO_FOUR_WEEKS_KEY])
    fun `window key plus color filter is user-visible`(key: String) {
        assertThat(BrandPageShowFiltersResolver.hasUserVisibleFilters(listOf(key, "color:red"))).isTrue()
    }

    @Test
    fun `new arrivals look-alike key is a user-visible filter and does not hide filters`() {
        val key = "${SearchFilterKeys.NEW_ARRIVALS_KEY} Foo"
        assertThat(BrandPageShowFiltersResolver.hasUserVisibleFilters(listOf(key))).isTrue()
        assertThat(shouldShowFilters(isNavUxTreatment = false, filterKeys = listOf(key), totalResults = 10L)).isTrue()
    }

    private fun shouldShowFilters(
        isNavUxTreatment: Boolean,
        filterKeys: List<String>,
        totalResults: Long,
    ): Boolean {
        return BrandPageShowFiltersResolver.shouldShowFilters(
            filterKeys = filterKeys,
            totalResults = totalResults,
            isNavUxTreatment = isNavUxTreatment,
        )
    }
}
