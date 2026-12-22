package com.faire.catalogs.products.search.indexer.calculators

import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.CORE_DATA
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.INVENTORY_UNITS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.LISTING_QUALITY_ISSUES
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.LISTING_QUALITY_RECOMMENDATIONS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.PRODUCT_COLLECTIONS
import com.faire.catalogs.products.search.indexer.calculators.CalculatorScope.PRODUCT_TAGS
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class CalculatorScopeTest {
    @Test
    fun `toUpdateScopes returns all relevant scopes`() {
        // Test individual scopes should return themselves
        assertThat(setOf(CORE_DATA).toUpdateScopes()).containsExactly(UpdateScope.CORE_DATA)
        assertThat(setOf(PRODUCT_TAGS).toUpdateScopes()).containsExactly(UpdateScope.PRODUCT_TAGS)
        assertThat(setOf(INVENTORY_UNITS).toUpdateScopes()).containsExactly(UpdateScope.INVENTORY_UNITS)
        assertThat(setOf(PRODUCT_COLLECTIONS).toUpdateScopes()).containsExactly(UpdateScope.PRODUCT_COLLECTIONS)

        // Test full scope should return FULL (all entries is a superset of FULL's 7 scopes)
        assertThat(CalculatorScope.entries.toSet().toUpdateScopes()).containsExactly(UpdateScope.FULL)

        // Test combination of individual scopes should return multiple update scopes
        assertThat(setOf(CORE_DATA, PRODUCT_TAGS).toUpdateScopes())
            .containsExactlyInAnyOrder(UpdateScope.CORE_DATA, UpdateScope.PRODUCT_TAGS)

        assertThat(setOf(INVENTORY_UNITS, LISTING_QUALITY_ISSUES, LISTING_QUALITY_RECOMMENDATIONS).toUpdateScopes())
            .containsExactlyInAnyOrder(
                UpdateScope.INVENTORY_UNITS,
                UpdateScope.LISTING_QUALITY_ISSUES,
                UpdateScope.LISTING_QUALITY_RECOMMENDATIONS,
            )

        // Test empty set
        assertThat(setOf<CalculatorScope>().toUpdateScopes()).containsExactly(UpdateScope.IS_SEARCHABLE)
    }

    @Test
    fun `toUpdateScopes vs toUpdateScope demonstrates the improvement`() {
        val mixedScopes = setOf(CORE_DATA, PRODUCT_TAGS, INVENTORY_UNITS)

        // New function returns all matches
        val allScopes = mixedScopes.toUpdateScopes()
        assertThat(allScopes).containsExactlyInAnyOrder(
            UpdateScope.CORE_DATA,
            UpdateScope.PRODUCT_TAGS,
            UpdateScope.INVENTORY_UNITS,
        )
        assertThat(allScopes).hasSize(3)
    }
}
