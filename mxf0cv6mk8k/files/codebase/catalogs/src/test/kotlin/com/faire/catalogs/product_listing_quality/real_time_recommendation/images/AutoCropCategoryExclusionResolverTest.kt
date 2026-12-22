package com.faire.catalogs.product_listing_quality.real_time_recommendation.images

import com.faire.catalogs.product_listing_quality.service.real_time_recommendation.images.AutoCropCategoryExclusionResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class AutoCropCategoryExclusionResolverTest {

    @Test
    fun `returns false when there are no excluded ancestors`() {
        val isExcluded = AutoCropCategoryExclusionResolver.isExcluded(
            productPathIdentifiers = listOf("paper_novelty|greeting_cards|birthday"),
            excludedAncestorPathIdentifiers = listOf(),
        )

        assertThat(isExcluded).isFalse()
    }

    @Test
    fun `returns true when a product path identifier exactly matches an excluded ancestor`() {
        val isExcluded = AutoCropCategoryExclusionResolver.isExcluded(
            productPathIdentifiers = listOf("paper_novelty|greeting_cards"),
            excludedAncestorPathIdentifiers = listOf("paper_novelty|greeting_cards"),
        )

        assertThat(isExcluded).isTrue()
    }

    @Test
    fun `returns true when a product path identifier is a descendant of an excluded ancestor`() {
        val isExcluded = AutoCropCategoryExclusionResolver.isExcluded(
            productPathIdentifiers = listOf("paper_novelty|greeting_cards|birthday"),
            excludedAncestorPathIdentifiers = listOf("paper_novelty|greeting_cards"),
        )

        assertThat(isExcluded).isTrue()
    }

    @Test
    fun `returns true when a product path identifier is a deep descendant of an excluded ancestor`() {
        val isExcluded = AutoCropCategoryExclusionResolver.isExcluded(
            productPathIdentifiers = listOf("books|fiction_literature|romantic_fiction"),
            excludedAncestorPathIdentifiers = listOf("books"),
        )

        assertThat(isExcluded).isTrue()
    }

    @Test
    fun `returns false for a sibling category that only shares a text prefix, not a path segment boundary`() {
        // "paper_novelty|greeting_cards_outlet" is not a descendant of "paper_novelty|greeting_cards" — the
        // match must respect the "|" segment boundary rather than treating this as a plain string prefix.
        val isExcluded = AutoCropCategoryExclusionResolver.isExcluded(
            productPathIdentifiers = listOf("paper_novelty|greeting_cards_outlet"),
            excludedAncestorPathIdentifiers = listOf("paper_novelty|greeting_cards"),
        )

        assertThat(isExcluded).isFalse()
    }

    @Test
    fun `returns false when no product path identifier matches or descends from an excluded ancestor`() {
        val isExcluded = AutoCropCategoryExclusionResolver.isExcluded(
            productPathIdentifiers = listOf("home_living|kitchen_tabletop"),
            excludedAncestorPathIdentifiers = listOf("paper_novelty|greeting_cards"),
        )

        assertThat(isExcluded).isFalse()
    }

    @Test
    fun `matches case-insensitively`() {
        val isExcluded = AutoCropCategoryExclusionResolver.isExcluded(
            productPathIdentifiers = listOf("Paper_Novelty|Greeting_Cards|Birthday"),
            excludedAncestorPathIdentifiers = listOf("paper_novelty|greeting_cards"),
        )

        assertThat(isExcluded).isTrue()
    }

    @Test
    fun `returns true when any of several product path identifiers matches any of several excluded ancestors`() {
        val isExcluded = AutoCropCategoryExclusionResolver.isExcluded(
            productPathIdentifiers = listOf(
                "home_living|kitchen_tabletop",
                "paper_novelty|greeting_cards|birthday",
            ),
            excludedAncestorPathIdentifiers = listOf(
                "books",
                "paper_novelty|greeting_cards",
            ),
        )

        assertThat(isExcluded).isTrue()
    }
}
