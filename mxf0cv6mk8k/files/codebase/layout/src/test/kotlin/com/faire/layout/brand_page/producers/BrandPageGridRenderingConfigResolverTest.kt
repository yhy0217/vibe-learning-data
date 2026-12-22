package com.faire.layout.brand_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.producers.BrandPageGridRenderingConfigResolver.resolveRenderingConfig
import com.faire.scope.LegacyRenderingConfig
import com.faire.search.filters.SearchFilterKeys
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val THIS_WEEK_KEY = "category:New Arrivals|this_week"
private const val ONE_TO_TWO_WEEKS_KEY = "category:New Arrivals|one_to_two_weeks_ago"
private const val TWO_TO_FOUR_WEEKS_KEY = "category:New Arrivals|two_to_four_weeks_ago"

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageGridRenderingConfigResolverTest {
    @Test
    fun `new arrivals filter key resolves to new arrivals focus`() {
        assertThat(resolveRenderingConfig(listOf(SearchFilterKeys.NEW_ARRIVALS_KEY)))
            .isEqualTo(LegacyRenderingConfig.EVALUATE_NEW_ARRIVALS_FOCUS)
    }

    @Test
    fun `bestsellers filter key resolves to bestsellers focus`() {
        assertThat(resolveRenderingConfig(listOf(SearchFilterKeys.BESTSELLERS_KEY)))
            .isEqualTo(LegacyRenderingConfig.EVALUATE_BESTSELLERS_FOCUS)
    }

    @Test
    fun `unrelated or empty filter keys resolve to evaluate`() {
        assertThat(resolveRenderingConfig(listOf("top_shop"))).isEqualTo(LegacyRenderingConfig.EVALUATE)
        assertThat(resolveRenderingConfig(listOf())).isEqualTo(LegacyRenderingConfig.EVALUATE)
    }

    @Test
    fun `new arrivals takes precedence over bestsellers when both present`() {
        assertThat(
            resolveRenderingConfig(
                listOf(SearchFilterKeys.BESTSELLERS_KEY, SearchFilterKeys.NEW_ARRIVALS_KEY),
            ),
        ).isEqualTo(LegacyRenderingConfig.EVALUATE_NEW_ARRIVALS_FOCUS)
    }

    @Test
    fun `feed grid resolves to the brand page grid configs`() {
        assertThat(feedGridConfig(SearchFilterKeys.NEW_ARRIVALS_KEY))
            .isEqualTo(LegacyRenderingConfig.BRAND_PAGE_GRID_NEW_ARRIVALS_FOCUS)
        assertThat(feedGridConfig(SearchFilterKeys.BESTSELLERS_KEY))
            .isEqualTo(LegacyRenderingConfig.BRAND_PAGE_GRID_BESTSELLERS_FOCUS)
        assertThat(feedGridConfig()).isEqualTo(LegacyRenderingConfig.BRAND_PAGE_GRID)
    }

    @ParameterizedTest
    @ValueSource(strings = [THIS_WEEK_KEY, ONE_TO_TWO_WEEKS_KEY, TWO_TO_FOUR_WEEKS_KEY])
    fun `window keys resolve to new arrivals focus`(key: String) {
        assertThat(resolveRenderingConfig(listOf(key))).isEqualTo(LegacyRenderingConfig.EVALUATE_NEW_ARRIVALS_FOCUS)
        assertThat(feedGridConfig(key)).isEqualTo(LegacyRenderingConfig.BRAND_PAGE_GRID_NEW_ARRIVALS_FOCUS)
    }

    @Test
    fun `window key takes precedence over bestsellers`() {
        assertThat(resolveRenderingConfig(listOf(SearchFilterKeys.BESTSELLERS_KEY, THIS_WEEK_KEY)))
            .isEqualTo(LegacyRenderingConfig.EVALUATE_NEW_ARRIVALS_FOCUS)
    }

    @Test
    fun `new arrivals look-alike key resolves to evaluate`() {
        assertThat(resolveRenderingConfig(listOf("category:New Arrivals Foo")))
            .isEqualTo(LegacyRenderingConfig.EVALUATE)
        assertThat(feedGridConfig("category:New Arrivals Foo")).isEqualTo(LegacyRenderingConfig.BRAND_PAGE_GRID)
    }

    private fun feedGridConfig(vararg filterKeys: String): LegacyRenderingConfig =
        BrandPageGridRenderingConfigResolver.resolveFeedGridRenderingConfig(filterKeys.toList())
}
