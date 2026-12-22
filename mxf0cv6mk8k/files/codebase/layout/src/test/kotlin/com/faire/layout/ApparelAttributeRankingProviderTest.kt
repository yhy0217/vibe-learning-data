package com.faire.layout

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATEGORY_PAGE_RECOMMENDATIONS)
internal class ApparelAttributeRankingProviderTest {
    @Test
    fun `apparel attribute rankings are correct`() {
        val attributeTesterMap = mapOf(
            Pair("Aesthetic", "Bohemian") to 15,
            Pair("Occasion", "Cocktail") to 7,
            Pair("Aesthetic", "Western") to 2,
        )

        for (attribute in attributeTesterMap.keys) {
            assertThat(ApparelAttributeRankingProvider.getRanking(attribute.first, attribute.second))
                .isEqualTo(attributeTesterMap[attribute])
        }
    }

    @Test
    fun `getTopEightAttribute returns correct attributes`() {
        val topThreeAestheticAttributes = listOf(
            Pair("Aesthetic", "Classic"),
            Pair("Aesthetic", "Streetwear"),
            Pair("Aesthetic", "Bohemian"),
        ).map { "${it.first}:${it.second}" }

        val topThreeOccasionAttributes = listOf(
            Pair("Occasion", "Everyday"),
            Pair("Occasion", "Formal"),
            Pair("Occasion", "Cocktail"),
        ).map { "${it.first}:${it.second}" }

        val otherAestheticAndOccasionAttributes = setOf(
            Pair("Aesthetic", "Casual"),
            Pair("Aesthetic", "Outdoor"),
            Pair("Aesthetic", "Active"),
            Pair("Aesthetic", "Romantic / whimsical"),
            Pair("Aesthetic", "Retro / vintage"),
            Pair("Aesthetic", "Western"),
            Pair("Occasion", "Work"),
            Pair("Occasion", "Loungewear"),
        ).map { "${it.first}:${it.second}" }

        with(ApparelAttributeRankingProvider.getTopEightAttributes()) {
            assertThat(this).hasSize(8)
            val fixedAttributes = topThreeAestheticAttributes + topThreeOccasionAttributes
            assertThat(this).containsAll(fixedAttributes)
            val listOfOthers = this.filterNot { fixedAttributes.contains(it) }
            assertThat(listOfOthers).hasSize(2)
            assertThat(listOfOthers).allMatch { otherAestheticAndOccasionAttributes.contains(it) }

            // If making modifications to the function, please uncomment the assert statement below.
            // It ensures that the attributes are being randomized, but has a 0.005% chance of failure,
            // thus is commented out to prevent false failures in CI runs.

            // assertThat(this.subList(0, 6)).isNotEqualTo(topThreeAestheticAttributes + topThreeOccasionAttributes)
        }
    }
}
