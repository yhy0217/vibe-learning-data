package com.faire.layout.replication

import com.faire.category.TaxonomyTypeCategoryNameFetcher
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbCategoryTreeNodeTaxonomyTypeTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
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
    private val module = TestLayoutAppModule()

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var taxonomyTypeCategoryNameFetcher: TaxonomyTypeCategoryNameFetcher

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
            val taxonomyTypesForPath = getTaxonomyTypesForCategoryPathIdentifiers(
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
            val taxonomyTypesForPath = getTaxonomyTypesForCategoryPathIdentifiers(
                session = session,
                pathIdentifiers = listOf(categoryTreeNode.pathIdentifier),
            )

            assertThat(taxonomyTypesForPath).isEmpty()
        }
    }

    @Test
    fun `invalidates cached category path identifiers when taxonomy type mappings change`() {
        val categoryTreeNodeToken = tokenGenerator.generateToken<CATEGORY_TREE_NODE>(TokenType.CATEGORY_TREE_NODE)
        val taxonomyTypeName = "Cached Path Test Type"
        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode(
            englishDisplayName = "Cached Path Node",
            token = categoryTreeNodeToken,
            parentNodeToken = tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE),
            position = 16,
            active = true,
            pathIdentifier = "home_decor|candles",
            treeLevel = 2,
        )
        val taxonomyType = serviceEventFixture.createTaxonomyType(name = taxonomyTypeName)

        assertThat(taxonomyTypeCategoryNameFetcher.getCategoryPathIdentifiers(listOf(taxonomyType.token.id)))
            .isEmpty()

        serviceEventFixture.linkCategoryTreeNodeToTaxonomyType(
            taxonomyTypeToken = taxonomyType.token,
            treeNodeTokens = listOf(categoryTreeNodeToken),
        )

        assertThat(taxonomyTypeCategoryNameFetcher.getCategoryPathIdentifiers(listOf(taxonomyType.token.id)))
            .isEqualTo(mapOf(taxonomyType.token.id to listOf(categoryTreeNode.pathIdentifier)))

        serviceEventFixture.unlinkCategoryTreeNodeFromTaxonomyType(
            taxonomyType = taxonomyTypeName,
            treeNodeToken = categoryTreeNodeToken,
        )

        assertThat(taxonomyTypeCategoryNameFetcher.getCategoryPathIdentifiers(listOf(taxonomyType.token.id)))
            .isEmpty()
    }

    private fun getTaxonomyTypesForCategoryPathIdentifiers(
        session: ReadSession,
        pathIdentifiers: List<String>,
    ): List<String> {
        return session.createYawnProjectedCriteria(DbCategoryTreeNodeTaxonomyTypeTable) { row ->
            val categoryTreeNodes = join(row.categoryTreeNode)
            val types = join(row.taxonomyType)
            addEq(row.deleted, false)
            addEq(categoryTreeNodes.deleted, false)
            addEq(categoryTreeNodes.active, true)
            addEq(types.deleted, false)
            addIn(categoryTreeNodes.pathIdentifier, pathIdentifiers)
            project(types.name)
        }.list()
    }
}
