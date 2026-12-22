package com.faire.pdp.margin_flag

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val C2 = "home_decor|candles_and_home_fragrance"
private const val CANDLES = "home_decor|candles_and_home_fragrance|candles"
private const val DIFFUSERS = "home_decor|candles_and_home_fragrance|diffusers"
private const val PILLAR_CANDLES = "home_decor|candles_and_home_fragrance|candles|pillar_candles"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class BreadcrumbC3CategoryPathSelectorTest {
    private val c3PathIdentifiers = setOf(CANDLES, DIFFUSERS)

    @Test
    fun `picks the breadcrumb C3`() {
        assertThat(BreadcrumbC3CategoryPathSelector.select(listOf(CANDLES), c3PathIdentifiers)).isEqualTo(CANDLES)
    }

    @Test
    fun `derives the C3 from a deeper breadcrumb category`() {
        assertThat(BreadcrumbC3CategoryPathSelector.select(listOf(PILLAR_CANDLES), c3PathIdentifiers))
            .isEqualTo(CANDLES)
    }

    @Test
    fun `picks the alphabetically first C3 whatever order the breadcrumbs come in`() {
        assertThat(BreadcrumbC3CategoryPathSelector.select(listOf(DIFFUSERS, CANDLES), c3PathIdentifiers))
            .isEqualTo(CANDLES)
        assertThat(BreadcrumbC3CategoryPathSelector.select(listOf(CANDLES, DIFFUSERS), c3PathIdentifiers))
            .isEqualTo(CANDLES)
    }

    @Test
    fun `skips breadcrumb categories that are not in the C3 tree`() {
        assertThat(BreadcrumbC3CategoryPathSelector.select(listOf("eco_friendly|gifts|misc", CANDLES), c3PathIdentifiers))
            .isEqualTo(CANDLES)
    }

    @Test
    fun `matches path identifiers case-insensitively`() {
        assertThat(BreadcrumbC3CategoryPathSelector.select(listOf(CANDLES), setOf(CANDLES.uppercase())))
            .isEqualTo(CANDLES)
    }

    @Test
    fun `has no C3 for a breadcrumb only above C3`() {
        assertThat(BreadcrumbC3CategoryPathSelector.select(listOf(C2), c3PathIdentifiers)).isNull()
    }
}
