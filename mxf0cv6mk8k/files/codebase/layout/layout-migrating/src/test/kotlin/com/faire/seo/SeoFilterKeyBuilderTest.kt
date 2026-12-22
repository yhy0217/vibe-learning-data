package com.faire.seo

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.seo.SeoFilterKeyBuilder.buildFilterKeys
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEO)
internal class SeoFilterKeyBuilderTest {
    @Test
    fun `builds with navigation path only`() {
        assertThat(buildFilterKeys("Jewelry|Rings", brandValue = null))
            .containsExactly("navigation_path:Jewelry|Rings")
    }

    @Test
    fun `appends maker value with hyphens converted to underscores`() {
        assertThat(buildFilterKeys("Jewelry|Rings", brandValue = "women-owned"))
            .containsExactly("navigation_path:Jewelry|Rings", "maker_value:women_owned")
    }

    @Test
    fun `appends product type filter key after maker value`() {
        assertThat(
            buildFilterKeys(
                navigationPath = "Jewelry|Rings",
                brandValue = "women-owned",
                productTypeFilterKey = "taxonomy_type:DIAMOND_RING",
            ),
        ).containsExactly(
            "navigation_path:Jewelry|Rings",
            "maker_value:women_owned",
            "taxonomy_type:DIAMOND_RING",
        )
    }

    @Test
    fun `appends product type filter key without maker value`() {
        assertThat(
            buildFilterKeys(
                navigationPath = "Jewelry|Rings",
                brandValue = null,
                productTypeFilterKey = "taxonomy_type:DIAMOND_RING",
            ),
        ).containsExactly("navigation_path:Jewelry|Rings", "taxonomy_type:DIAMOND_RING")
    }

    @Test
    fun `null productType filter key omits the entry`() {
        assertThat(
            buildFilterKeys(
                navigationPath = "Jewelry",
                brandValue = "made-in-canada",
                productTypeFilterKey = null,
            ),
        ).containsExactly("navigation_path:Jewelry", "maker_value:made_in_canada")
    }
}
