package com.faire.layout.brand_page.shared.brand_page_navigation.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.brand_page.shared.brand_page_navigation.service.BrandPageNavigationSelector.DEFAULT_SELECTED_KEY
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageNavigationSelectorTest {
    private val tabKeys = setOf(DEFAULT_SELECTED_KEY, "category:bestsellers", "category:Preorder")
    private val availableKeys = tabKeys + "category:women|apparel_2"

    @Test
    fun `absent categoryKey selects the default All Products node`() {
        assertThat(resolve(categoryKey = null, query = null)).isEqualTo(DEFAULT_SELECTED_KEY)
        assertThat(resolve(categoryKey = "  ", query = null)).isEqualTo(DEFAULT_SELECTED_KEY)
    }

    @Test
    fun `a category with no query selects that category`() {
        assertThat(resolve(categoryKey = "category:women|apparel_2", query = null))
            .isEqualTo("category:women|apparel_2")
    }

    @Test
    fun `a query with a non-default category overrides selection to All Products`() {
        assertThat(resolve(categoryKey = "category:women|apparel_2", query = "chairs"))
            .isEqualTo(DEFAULT_SELECTED_KEY)
    }

    @Test
    fun `a query with All Products already selected stays on All Products`() {
        assertThat(resolve(categoryKey = DEFAULT_SELECTED_KEY, query = "chairs"))
            .isEqualTo(DEFAULT_SELECTED_KEY)
    }

    @Test
    fun `a blank query does not trigger the override`() {
        // Filters travel as filterKeys, not categoryKey, so applying/removing a filter keeps categoryKey unchanged
        // (and an empty `?query=` is not a real search) -> the selected category is unchanged.
        assertThat(resolve(categoryKey = "category:women|apparel_2", query = "   "))
            .isEqualTo("category:women|apparel_2")
    }

    @Test
    fun `a stale categoryKey not in the tree falls back to All Products`() {
        assertThat(resolve(categoryKey = "category:not|in|tree", query = null))
            .isEqualTo(DEFAULT_SELECTED_KEY)
    }

    @Test
    fun `a tab's category key not in the tree selects that tab`() {
        assertThat(resolve(categoryKey = "category:Preorder|home_living|bedding|pillows", query = null))
            .isEqualTo("category:Preorder")
        assertThat(resolve(categoryKey = "category:bestsellers|not|in|tree", query = null))
            .isEqualTo("category:bestsellers")
    }

    @Test
    fun `a brand-wide category key not in the tree falls back to All Products, not its first segment`() {
        assertThat(resolve(categoryKey = "category:women|not|in|tree", query = null))
            .isEqualTo(DEFAULT_SELECTED_KEY)
    }

    @Test
    fun `selects nothing when the default node is not present`() {
        assertThat(
            BrandPageNavigationSelector.resolveSelectedKey(
                categoryKey = null,
                query = null,
                availableKeys = setOf("category:bestsellers"),
                tabKeys = setOf("category:bestsellers"),
            ),
        ).isNull()
        assertThat(
            BrandPageNavigationSelector.resolveSelectedKey(
                categoryKey = null,
                query = null,
                availableKeys = setOf(),
                tabKeys = setOf(),
            ),
        ).isNull()
    }

    private fun resolve(categoryKey: String?, query: String?): String? {
        return BrandPageNavigationSelector.resolveSelectedKey(categoryKey, query, availableKeys, tabKeys)
    }
}
