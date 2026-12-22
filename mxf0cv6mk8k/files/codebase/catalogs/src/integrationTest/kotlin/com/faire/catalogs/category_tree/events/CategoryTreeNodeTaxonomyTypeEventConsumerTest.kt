package com.faire.catalogs.category_tree.events

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category_tree.persistence.queries.CatalogCategoryQueries
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.products.taxonomy.createTaxonomyType
import com.faire.products.taxonomy.linkCategoryTreeNodeToTaxonomyType
import com.faire.products.taxonomy.unlinkCategoryTreeNodeFromTaxonomyType
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.TAXONOMY)
internal class CategoryTreeNodeTaxonomyTypeEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Test
    fun `replicating category tree taxonomy types links them correctly`() {
        val categoryTreeNodeToken = tokenGenerator.generateToken<CATEGORY_TREE_NODE>(TokenType.CATEGORY_TREE_NODE)
        val taxonomyTypeName = "Test Type"
        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Test Node",
            token = categoryTreeNodeToken,
            parentNodeToken = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            position = 15,
            active = true,
            pathIdentifier = "path_to_node",
            treeLevel = 2,
        )

        val taxonomyType = serviceEventFixture.createTaxonomyType(name = taxonomyTypeName)
        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType.token,
            treeNodeTokens = listOf(categoryTreeNodeToken),
        )

        transactor.callPrimaryReadOnly { session ->
            val taxonomyTypesForPath = CatalogCategoryQueries.getTaxonomyTypesForCategoryPathIdentifiers(
                session = session,
                pathIdentifiers = listOf(categoryTreeNode.pathIdentifier),
            )

            assertThat(taxonomyTypesForPath).containsExactly(taxonomyTypeName)
        }

        serviceEventFixture.unlinkCategoryTreeNodeFromTaxonomyType(
            taxonomyType = taxonomyTypeName,
            treeNodeToken = categoryTreeNodeToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val taxonomyTypesForPath = CatalogCategoryQueries.getTaxonomyTypesForCategoryPathIdentifiers(
                session = session,
                pathIdentifiers = listOf(categoryTreeNode.pathIdentifier),
            )

            assertThat(taxonomyTypesForPath).isEmpty()
        }
    }
}
