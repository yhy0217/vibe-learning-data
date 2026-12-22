package com.faire.layout.brand_page.shared.brand_page_navigation.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.services.BrandPageNavigationNode
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

private const val ALL_PRODUCTS_KEY = "category:All Products"
private const val BESTSELLERS_KEY = "category:Bestsellers"
private const val SALE_KEY = "category:Sale"
private const val PREVIOUSLY_ORDERED_KEY = "previously_ordered"
private const val COLLECTIONS_KEY = "collections"
private const val ABOUT_KEY = "about"

@TagProductArea(ProductArea.BRAND_PAGE)
internal class BrandPageFeaturedNodesOrdererTest {
    private val specialNodes = listOf(node(ALL_PRODUCTS_KEY), node(BESTSELLERS_KEY), node(SALE_KEY))

    @Test
    fun `web places Collections right after Previously Ordered, before the other special categories`() {
        assertThat(orderedKeys(isMobileApp = false)).containsExactly(
            ALL_PRODUCTS_KEY,
            PREVIOUSLY_ORDERED_KEY,
            COLLECTIONS_KEY,
            BESTSELLERS_KEY,
            SALE_KEY,
            ABOUT_KEY,
        )
    }

    @Test
    fun `mobile apps place Collections after the other special categories, before About`() {
        assertThat(orderedKeys(isMobileApp = true)).containsExactly(
            ALL_PRODUCTS_KEY,
            PREVIOUSLY_ORDERED_KEY,
            BESTSELLERS_KEY,
            SALE_KEY,
            COLLECTIONS_KEY,
            ABOUT_KEY,
        )
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `omits absent optional nodes`(isMobileApp: Boolean) {
        val nodes = BrandPageFeaturedNodesOrderer.order(
            specialNodes = specialNodes,
            previouslyOrderedNode = null,
            collectionsNode = null,
            aboutNode = null,
            isMobileApp = isMobileApp,
        )

        assertThat(nodes.map { it.key }).containsExactly(ALL_PRODUCTS_KEY, BESTSELLERS_KEY, SALE_KEY)
    }

    @Test
    fun `mobile apps follow All Products directly with Collections when it is the only other node`() {
        val nodes = BrandPageFeaturedNodesOrderer.order(
            specialNodes = listOf(node(ALL_PRODUCTS_KEY)),
            previouslyOrderedNode = null,
            collectionsNode = node(COLLECTIONS_KEY),
            aboutNode = null,
            isMobileApp = true,
        )

        assertThat(nodes.map { it.key }).containsExactly(ALL_PRODUCTS_KEY, COLLECTIONS_KEY)
    }

    @ParameterizedTest
    @ValueSource(booleans = [false, true])
    fun `returns only the meta nodes when there are no special categories`(isMobileApp: Boolean) {
        val nodes = BrandPageFeaturedNodesOrderer.order(
            specialNodes = listOf(),
            previouslyOrderedNode = node(PREVIOUSLY_ORDERED_KEY),
            collectionsNode = node(COLLECTIONS_KEY),
            aboutNode = node(ABOUT_KEY),
            isMobileApp = isMobileApp,
        )

        assertThat(nodes.map { it.key }).containsExactly(PREVIOUSLY_ORDERED_KEY, COLLECTIONS_KEY, ABOUT_KEY)
    }

    private fun orderedKeys(isMobileApp: Boolean): List<String?> {
        return BrandPageFeaturedNodesOrderer.order(
            specialNodes = specialNodes,
            previouslyOrderedNode = node(PREVIOUSLY_ORDERED_KEY),
            collectionsNode = node(COLLECTIONS_KEY),
            aboutNode = node(ABOUT_KEY),
            isMobileApp = isMobileApp,
        ).map { it.key }
    }

    private fun node(key: String): BrandPageNavigationNode = BrandPageNavigationNode(key = key)
}
