package com.faire.layout.product_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_page.SharedPreorderSeasonResolver.resolve
import com.faire.proto.data.SeasonYear
import com.faire.proto.data.SeasonYear.Season.FALL
import com.faire.proto.data.SeasonYear.Season.SPRING
import com.faire.proto.data.SeasonYear.Season.SUMMER
import com.faire.proto.data.SeasonYear.Season.WINTER
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class SharedPreorderSeasonResolverTest {

    @Test
    fun `returns null when product list is empty`() {
        assertThat(resolve(listOf())).isNull()
    }

    @Test
    fun `returns null when any product is non-preorderable or has no shipping window`() {
        val seasons = listOf(
            setOf(seasonYear(SPRING, 2021)),
            null,
            setOf(seasonYear(SPRING, 2021)),
        )

        assertThat(resolve(seasons)).isNull()
    }

    @Test
    fun `returns null when no season is shared by every product`() {
        val seasons = listOf(
            setOf(seasonYear(SPRING, 2021)),
            setOf(seasonYear(SUMMER, 2021)),
            setOf(seasonYear(FALL, 2021)),
        )

        assertThat(resolve(seasons)).isNull()
    }

    @Test
    fun `returns the only shared season when products span overlapping seasons`() {
        // p1 spans spring + summer; p2 spans summer + fall + winter
        val seasons = listOf(
            setOf(seasonYear(SPRING, 2021), seasonYear(SUMMER, 2021)),
            setOf(seasonYear(SUMMER, 2021), seasonYear(FALL, 2021), seasonYear(WINTER, 2021)),
        )

        assertThat(resolve(seasons)).isEqualTo(seasonYear(SUMMER, 2021))
    }

    @Test
    fun `returns the first shared season in iteration order when multiple are shared`() {
        // both products span SUMMER + FALL; the first product's iteration order
        // returns SUMMER first
        val seasons = listOf(
            setOf(seasonYear(SUMMER, 2021), seasonYear(FALL, 2021)),
            setOf(seasonYear(SUMMER, 2021), seasonYear(FALL, 2021)),
        )

        assertThat(resolve(seasons)).isEqualTo(seasonYear(SUMMER, 2021))
    }

    @Test
    fun `returns the single common season when one product is single-season`() {
        // p1 is single-season summer 2021; p2 spans summer + fall + winter 2021.
        val seasons = listOf(
            setOf(seasonYear(SUMMER, 2021)),
            setOf(seasonYear(SUMMER, 2021), seasonYear(FALL, 2021), seasonYear(WINTER, 2021)),
        )

        assertThat(resolve(seasons)).isEqualTo(seasonYear(SUMMER, 2021))
    }

    @Test
    fun `returns null when products are in the same season but different years`() {
        val seasons = listOf(
            setOf(seasonYear(SUMMER, 2021)),
            setOf(seasonYear(SUMMER, 2022)),
        )

        assertThat(resolve(seasons)).isNull()
    }

    @Test
    fun `returns the shared season from a single product`() {
        val seasons = listOf(setOf(seasonYear(SPRING, 2024)))

        assertThat(resolve(seasons)).isEqualTo(seasonYear(SPRING, 2024))
    }

    private fun seasonYear(season: SeasonYear.Season, year: Int): SeasonYear {
        return SeasonYear(season = season, year = year)
    }
}
