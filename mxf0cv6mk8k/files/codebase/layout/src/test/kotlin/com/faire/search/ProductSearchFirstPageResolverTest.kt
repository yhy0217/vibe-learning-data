package com.faire.search

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class ProductSearchFirstPageResolverTest {
    @Test
    fun `leading section passes the inputs through unchanged`() {
        val treatment = ProductSearchFirstPageResolver.resolve(
            isFirstPage = true,
            numTilesRequiredForInteractivity = 12,
            settingsToAssignOnFirstProductView = setOf(SETTING),
            precedingTileCount = 0,
        )

        assertThat(treatment).isEqualTo(
            ProductSearchFirstPageResolver.SectionTreatment(
                isFirstPage = true,
                numTilesRequiredForInteractivity = 12,
                settingsToAssignOnFirstProductView = setOf(SETTING),
            ),
        )
    }

    @Test
    fun `leading section keeps isFirstPage false when the page is not the first page`() {
        val treatment = ProductSearchFirstPageResolver.resolve(
            isFirstPage = false,
            numTilesRequiredForInteractivity = 12,
            settingsToAssignOnFirstProductView = setOf(SETTING),
            precedingTileCount = 0,
        )

        assertThat(treatment.isFirstPage).isFalse()
        assertThat(treatment.settingsToAssignOnFirstProductView).containsExactly(SETTING)
    }

    @Test
    fun `later section loses first-page treatment and settings when 12 tiles precede it`() {
        val treatment = ProductSearchFirstPageResolver.resolve(
            isFirstPage = true,
            numTilesRequiredForInteractivity = 12,
            settingsToAssignOnFirstProductView = setOf(SETTING),
            precedingTileCount = 12,
        )

        assertThat(treatment).isEqualTo(
            ProductSearchFirstPageResolver.SectionTreatment(
                isFirstPage = false,
                numTilesRequiredForInteractivity = 0,
                settingsToAssignOnFirstProductView = setOf(),
            ),
        )
    }

    @Test
    fun `later section gets the remaining interactivity budget after 6 preceding tiles`() {
        val treatment = ProductSearchFirstPageResolver.resolve(
            isFirstPage = true,
            numTilesRequiredForInteractivity = 12,
            settingsToAssignOnFirstProductView = setOf(SETTING),
            precedingTileCount = 6,
        )

        assertThat(treatment.numTilesRequiredForInteractivity).isEqualTo(6)
        assertThat(treatment.isFirstPage).isFalse()
        assertThat(treatment.settingsToAssignOnFirstProductView).isEmpty()
    }

    @Test
    fun `later section budget floors at zero when preceding tiles exceed the budget`() {
        val treatment = ProductSearchFirstPageResolver.resolve(
            isFirstPage = true,
            numTilesRequiredForInteractivity = 4,
            settingsToAssignOnFirstProductView = setOf(SETTING),
            precedingTileCount = 6,
        )

        assertThat(treatment.numTilesRequiredForInteractivity).isEqualTo(0)
    }

    @Test
    fun `later section keeps a zero budget when brand search is present`() {
        val treatment = ProductSearchFirstPageResolver.resolve(
            isFirstPage = true,
            numTilesRequiredForInteractivity = 0,
            settingsToAssignOnFirstProductView = setOf(SETTING),
            precedingTileCount = 6,
        )

        assertThat(treatment.numTilesRequiredForInteractivity).isEqualTo(0)
    }
}

private const val SETTING = "TEST_FIRST_PRODUCT_SETTING"
