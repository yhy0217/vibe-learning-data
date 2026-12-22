package com.faire.category

import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.products.taxonomy.unlinkCategoryTreeNodeFromTaxonomyType
import com.faire.products.taxonomy.updateCategoryTreeNode
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class LayoutBrandProductCategoryFetcherDataLoaderTest {
    @MiskTestModule
    private val module = TestLayoutAppModule()

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var taxonomyTypeCategoryFetcher: TaxonomyTypeCategoryFetcher.DataLoader

    @Test
    fun `taxonomy type category fetcher returns correct category tree nodes`() {
        val categoryTreeNodeToken1 = tokenGenerator.generateToken<CATEGORY_TREE_NODE>(CATEGORY_TREE_NODE)
        val categoryTreeNodeToken2 = tokenGenerator.generateToken<CATEGORY_TREE_NODE>(CATEGORY_TREE_NODE)
        val categoryTreeNodeToken3 = tokenGenerator.generateToken<CATEGORY_TREE_NODE>(CATEGORY_TREE_NODE)
        val taxonomyTypeName1 = "Test Type 1"
        val taxonomyTypeName2 = "Test Type 2"
        val taxonomyTypeName3 = "Test Type 3"

        val categoryTreeNode1 = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Test Node 1",
            token = categoryTreeNodeToken1,
            parentNodeToken = tokenGenerator.generateToken(CATEGORY_TREE_NODE),
            position = 15,
            active = true,
            pathIdentifier = "path_to_node_1",
            treeLevel = 2,
        )

        val categoryTreeNode2 = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Test Node 2",
            token = categoryTreeNodeToken2,
            parentNodeToken = tokenGenerator.generateToken(CATEGORY_TREE_NODE),
            position = 16,
            active = true,
            pathIdentifier = "path_to_node_2",
            treeLevel = 2,
        )

        val categoryTreeNode3 = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Test Node 3",
            token = categoryTreeNodeToken3,
            parentNodeToken = tokenGenerator.generateToken(CATEGORY_TREE_NODE),
            position = 17,
            active = true,
            pathIdentifier = "path_to_node_3",
            treeLevel = 2,
        )

        val taxonomyType1 = serviceEventFixture.createTaxonomyType(name = taxonomyTypeName1)
        val taxonomyType2 = serviceEventFixture.createTaxonomyType(name = taxonomyTypeName2)
        val taxonomyType3 = serviceEventFixture.createTaxonomyType(name = taxonomyTypeName3)

        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType1.token,
            treeNodeTokens = listOf(categoryTreeNodeToken1),
        )
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType2.token,
            treeNodeTokens = listOf(categoryTreeNodeToken2),
        )
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType3.token,
            treeNodeTokens = listOf(categoryTreeNodeToken3),
        )

        // Verify initial state
        val categoryTreeNodes = taxonomyTypeCategoryFetcher.getCategoryTreeNodesByTaxonomyTypeTokens(
            setOf(taxonomyType1.token, taxonomyType2.token, taxonomyType3.token),
        )

        assertThat(categoryTreeNodes).hasSize(3)
        assertThat(categoryTreeNodes.getValue(taxonomyType1.token)[0]).isEqualTo(
            TaxonomyTypeCategoryFetcher.DataLoader.CategoryTreeNodeData(
                englishDisplayName = categoryTreeNode1.englishDisplayName,
                pathIdentifier = categoryTreeNode1.pathIdentifier,
                treeLevel = categoryTreeNode1.treeLevel,
            ),
        )
        assertThat(categoryTreeNodes.getValue(taxonomyType2.token)[0]).isEqualTo(
            TaxonomyTypeCategoryFetcher.DataLoader.CategoryTreeNodeData(
                englishDisplayName = categoryTreeNode2.englishDisplayName,
                pathIdentifier = categoryTreeNode2.pathIdentifier,
                treeLevel = categoryTreeNode2.treeLevel,
            ),
        )
        assertThat(categoryTreeNodes.getValue(taxonomyType3.token)[0]).isEqualTo(
            TaxonomyTypeCategoryFetcher.DataLoader.CategoryTreeNodeData(
                englishDisplayName = categoryTreeNode3.englishDisplayName,
                pathIdentifier = categoryTreeNode3.pathIdentifier,
                treeLevel = categoryTreeNode3.treeLevel,
            ),
        )

        // Delete tree node 1 and verify it is no longer returned
        serviceEventFixture.updateCategoryTreeNode(categoryTreeNode1.token) { event ->
            event.copy(deleted = true)
        }

        // Unlink tree node 2 from taxonomy type 2 and verify it is no longer returned
        serviceEventFixture.unlinkCategoryTreeNodeFromTaxonomyType(
            taxonomyType = taxonomyTypeName2,
            treeNodeToken = categoryTreeNodeToken2,
        )

        val updatedCategoryTreeNodes = taxonomyTypeCategoryFetcher.getCategoryTreeNodesByTaxonomyTypeTokens(
            setOf(taxonomyType1.token, taxonomyType2.token, taxonomyType3.token),
        )
        assertThat(updatedCategoryTreeNodes).hasSize(1)
        assertThat(updatedCategoryTreeNodes).doesNotContainKey(taxonomyType1.token)
        assertThat(updatedCategoryTreeNodes).doesNotContainKey(taxonomyType2.token)

        assertThat(updatedCategoryTreeNodes.getValue(taxonomyType3.token)[0]).isEqualTo(
            TaxonomyTypeCategoryFetcher.DataLoader.CategoryTreeNodeData(
                englishDisplayName = categoryTreeNode3.englishDisplayName,
                pathIdentifier = categoryTreeNode3.pathIdentifier,
                treeLevel = categoryTreeNode3.treeLevel,
            ),
        )
    }
}
