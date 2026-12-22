package com.faire.layout.brand_page.shared.brand_page_navigation.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.services.BrandPageNavigationNode
import com.faire.layout.services.NavigationSection
import com.faire.layout.services.NavigationSection.SectionType
import com.faire.proto.data.SearchMakerProductsRequest.ClientSize
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.junit.jupiter.params.provider.ValueSource

private const val ALL_PRODUCTS_KEY = "category:All Products"
private const val PREORDER_KEY = "category:Preorder"
private const val BESTSELLERS_KEY = "category:bestsellers"
private const val CATEGORY_KEY = "category:women|apparel_2"

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageCategoryRailResolverTest {
    private val featuredSection = section(SectionType.FEATURED, ALL_PRODUCTS_KEY, BESTSELLERS_KEY, PREORDER_KEY)
    private val categoriesSection = section(SectionType.AVAILABLE_TO_SHIP, ALL_PRODUCTS_KEY, CATEGORY_KEY)
    private val sections = listOf(featuredSection, categoriesSection)

    @Test
    fun `available on All Products when no category key is sent`() {
        assertThat(isAvailable(categoryKey = null)).isTrue()
        assertThat(isAvailable(categoryKey = " ")).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = [ALL_PRODUCTS_KEY, PREORDER_KEY, "$PREORDER_KEY|home_living|bedding"])
    fun `available on the All Products and Preorder tabs`(categoryKey: String) {
        assertThat(isAvailable(categoryKey = categoryKey)).isTrue()
    }

    @Test
    fun `available on a category picked from the rail`() {
        assertThat(isAvailable(categoryKey = CATEGORY_KEY)).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = [BESTSELLERS_KEY, "$BESTSELLERS_KEY|home_living"])
    fun `unavailable on another Featured tab or a key scoped to it`(categoryKey: String) {
        assertThat(isAvailable(categoryKey = categoryKey)).isFalse()
    }

    @ParameterizedTest
    @ValueSource(strings = [BESTSELLERS_KEY, "$BESTSELLERS_KEY|home_living"])
    fun `available on a Featured tab or a key scoped to it when search scoped that tab`(categoryKey: String) {
        assertThat(isAvailable(categoryKey = categoryKey, scopedTabKey = BESTSELLERS_KEY)).isTrue()
    }

    @Test
    fun `unavailable on a Featured tab search scoped while a query is active`() {
        assertThat(isAvailable(categoryKey = BESTSELLERS_KEY, query = "mug", scopedTabKey = BESTSELLERS_KEY)).isFalse()
    }

    @Test
    fun `unavailable on a Featured tab when search scoped a different tab`() {
        assertThat(isAvailable(categoryKey = BESTSELLERS_KEY, scopedTabKey = PREORDER_KEY)).isFalse()
    }

    @Test
    fun `a key that only shares a Featured tab's prefix without the separator stays available`() {
        assertThat(isAvailable(categoryKey = "${BESTSELLERS_KEY}_2026")).isTrue()
    }

    @ParameterizedTest
    @ValueSource(strings = ["collections", "about", "previously_ordered"])
    fun `unavailable on non-grid keys even when their Featured node is absent`(categoryKey: String) {
        assertThat(featuredSection.nodes.map { it.key }).doesNotContain(categoryKey)
        assertThat(isAvailable(categoryKey = categoryKey)).isFalse()
    }

    @ParameterizedTest
    @EnumSource(value = ClientSize::class, names = ["DESKTOP"], mode = EnumSource.Mode.EXCLUDE)
    fun `unavailable off desktop`(clientSize: ClientSize) {
        assertThat(isAvailable(categoryKey = null, clientSize = clientSize)).isFalse()
    }

    @Test
    fun `unavailable when only the Featured section has nodes`() {
        assertThat(isAvailable(categoryKey = null, sections = listOf(featuredSection))).isFalse()
        assertThat(
            isAvailable(categoryKey = null, sections = listOf(featuredSection, section(SectionType.AVAILABLE_TO_SHIP))),
        ).isFalse()
    }

    @Test
    fun `available when only a Preorder section has category nodes`() {
        assertThat(
            isAvailable(categoryKey = null, sections = listOf(featuredSection, section(SectionType.PREORDER, PREORDER_KEY))),
        ).isTrue()
    }

    private fun isAvailable(
        categoryKey: String?,
        clientSize: ClientSize = ClientSize.DESKTOP,
        query: String? = null,
        scopedTabKey: String? = null,
        sections: List<NavigationSection> = this.sections,
    ): Boolean {
        return BrandPageCategoryRailResolver.isAvailable(
            clientSize = clientSize,
            categoryKey = categoryKey,
            query = query,
            scopedTabKey = scopedTabKey,
            sections = sections,
        )
    }

    private fun section(sectionType: SectionType, vararg keys: String): NavigationSection {
        return NavigationSection(
            sectionType = sectionType,
            nodes = keys.map { BrandPageNavigationNode(key = it) },
        )
    }
}
