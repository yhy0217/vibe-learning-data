package com.faire.catalogs.category_tree.service

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.categories.CategoryTreeNodeEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class ProductFaireCategoryPathResolverIntegrationTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Test
    fun `resolveForTaxonomyType returns formatted faire category path`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(name = "Candle")
        val leaf = createCategoryTreeNodeChain(
            CategoryLevel(pathSegment = "home_decor", displayName = "Home & Decor"),
            CategoryLevel(pathSegment = "candles_and_home_fragrance", displayName = "Candles & Home Fragrance"),
            CategoryLevel(pathSegment = "candles", displayName = "Candles"),
        )
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType.token,
            treeNodeTokens = listOf(leaf.token),
        )

        val resolution = transactor.callReplicaReadOnly { session ->
            ProductFaireCategoryPathResolver.resolveForTaxonomyType(
                session,
                taxonomyType.token,
            )
        }

        assertThat(resolution).isNotNull()
        assertThat(resolution!!.formatFaireCategoryPath())
            .isEqualTo("Home & Decor > Candles & Home Fragrance > Candles")
        assertThat(resolution.taxonomyPathIdentifier).isEqualTo("home_decor|candles_and_home_fragrance|candles")
    }

    @Test
    fun `resolveForTaxonomyType resolves paths with more than three levels`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(name = "Scented Candle")
        val leaf = createCategoryTreeNodeChain(
            CategoryLevel(pathSegment = "home_decor2", displayName = "Home & Decor"),
            CategoryLevel(pathSegment = "candles_and_home_fragrance", displayName = "Candles & Home Fragrance"),
            CategoryLevel(pathSegment = "candles", displayName = "Candles"),
            CategoryLevel(pathSegment = "scented_candles", displayName = "Scented Candles"),
        )
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType.token,
            treeNodeTokens = listOf(leaf.token),
        )

        val resolution = transactor.callReplicaReadOnly { session ->
            ProductFaireCategoryPathResolver.resolveForTaxonomyType(
                session,
                taxonomyType.token,
            )
        }

        assertThat(resolution).isNotNull()
        assertThat(resolution!!.formatFaireCategoryPath())
            .isEqualTo("Home & Decor > Candles & Home Fragrance > Candles > Scented Candles")
        assertThat(resolution.taxonomyPathIdentifier)
            .isEqualTo("home_decor2|candles_and_home_fragrance|candles|scented_candles")
    }

    @Test
    fun `resolveForTaxonomyType ignores categories below maxTreeLevel`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(name = "Capped Candle")
        // Linking a taxonomy type propagates it to the leaf's ancestors, so every level is linked.
        val chain = createCategoryTreeNodeChainNodes(
            CategoryLevel(pathSegment = "home_decor3", displayName = "Home & Decor"),
            CategoryLevel(pathSegment = "candles_and_home_fragrance", displayName = "Candles & Home Fragrance"),
            CategoryLevel(pathSegment = "candles", displayName = "Candles"),
            CategoryLevel(pathSegment = "scented_candles", displayName = "Scented Candles"),
        )
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType.token,
            treeNodeTokens = chain.map { it.token },
        )

        val resolution = transactor.callReplicaReadOnly { session ->
            ProductFaireCategoryPathResolver.resolveForTaxonomyType(
                session = session,
                taxonomyTypeToken = taxonomyType.token,
                maxTreeLevel = 3,
            )
        }

        assertThat(resolution).isNotNull()
        assertThat(resolution!!.formatFaireCategoryPath())
            .isEqualTo("Home & Decor > Candles & Home Fragrance > Candles")
        assertThat(resolution.taxonomyPathIdentifier)
            .isEqualTo("home_decor3|candles_and_home_fragrance|candles")
    }

    private data class CategoryLevel(val pathSegment: String, val displayName: String)

    /** Creates a chain of linked category tree nodes, one per [CategoryLevel], and returns the deepest. */
    private fun createCategoryTreeNodeChain(vararg levels: CategoryLevel): CategoryTreeNodeEvent {
        return createCategoryTreeNodeChainNodes(*levels).last()
    }

    /** Creates a chain of linked category tree nodes, one per [CategoryLevel], root first. */
    private fun createCategoryTreeNodeChainNodes(vararg levels: CategoryLevel): List<CategoryTreeNodeEvent> {
        var parentToken: Token<CATEGORY_TREE_NODE>? = null
        val nodes = mutableListOf<CategoryTreeNodeEvent>()
        for (level in levels) {
            val pathIdentifier = nodes.lastOrNull()
                ?.let { "${it.pathIdentifier}|${level.pathSegment}" }
                ?: level.pathSegment
            val node = serviceEventFixture.createCategoryTreeNode(
                pathIdentifier = pathIdentifier,
                englishDisplayName = level.displayName,
                parentNodeToken = parentToken,
            )
            nodes += node
            parentToken = node.token
        }
        require(nodes.isNotEmpty()) { "Must specify at least one level." }
        return nodes
    }

    @Test
    fun `resolveForTaxonomyType returns null when taxonomy type has no leaf categories`() {
        val taxonomyType = serviceEventFixture.createTaxonomyType(name = "Orphan Type")

        val resolution = transactor.callReplicaReadOnly { session ->
            ProductFaireCategoryPathResolver.resolveForTaxonomyType(
                session,
                taxonomyType.token,
            )
        }

        assertThat(resolution).isNull()
    }
}
