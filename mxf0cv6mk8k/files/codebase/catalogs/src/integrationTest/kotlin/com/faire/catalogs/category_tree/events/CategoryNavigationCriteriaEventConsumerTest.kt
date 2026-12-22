package com.faire.catalogs.category_tree.events

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.category_tree.persistence.queries.CategoryNavigationCriteriaQueries
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeQueries
import com.faire.categories.createCategoryNavigationCriteria
import com.faire.categories.updateCategoryNavigationCriteria
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.taxonomy.createCategoryTreeNode
import com.faire.proto.data.NavigationCriteriaKey.NAVIGATION_TREE_TEST_SETTING_230313
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CategoryNavigationCriteriaEventConsumerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Test
    fun `upserting category tree node products replicate correctly`() {
        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode("Tree Node")

        val categoryNavigationCriteria = serviceEventFixture.createCategoryNavigationCriteria(
            categoryTreeNodeTokens = listOf(categoryTreeNode.token),
            name = "Test Criteria",
            description = "Description",
            criteriaKey = NAVIGATION_TREE_TEST_SETTING_230313,
            expectedValue = "TEST_VALUE",
            isDefault = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCriteria = CategoryNavigationCriteriaQueries.findByToken(session, categoryNavigationCriteria.token)
            with(dbCriteria) {
                assertThat(token).isEqualTo(categoryNavigationCriteria.token)
                assertThat(name).isEqualTo(categoryNavigationCriteria.name)
                assertThat(description).isEqualTo(categoryNavigationCriteria.description)
                assertThat(criteriaKey.name).isEqualTo(categoryNavigationCriteria.setting)
                assertThat(expectedValue).isEqualTo(categoryNavigationCriteria.expectedValue)
                assertThat(isDefault).isEqualTo(categoryNavigationCriteria.isDefault)
                assertThat(deleted).isFalse()

                assertThat(getLinkedCategoryTreeNodes().map { it.token }).containsExactly(categoryTreeNode.token)
            }

            val dbNode = CategoryTreeNodeQueries.findByToken(session, categoryTreeNode.token)
            assertThat(dbNode.getNavigationCriteria().map { it.token })
                .containsExactly(categoryNavigationCriteria.token)
        }

        val categoryTreeNode2 = serviceEventFixture.createCategoryTreeNode("Tree Node 2")
        val updatedCategoryNavigationCriteria = serviceEventFixture.updateCategoryNavigationCriteria(
            categoryNavigationCriteria.token,
        ) { event ->
            event.copy(
                linkedCategoryTreeNodeTokens = listOf(categoryTreeNode2.token),
                deleted = true,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val dbCriteria = CategoryNavigationCriteriaQueries.findByToken(session, updatedCategoryNavigationCriteria.token)
            with(dbCriteria) {
                assertThat(token).isEqualTo(updatedCategoryNavigationCriteria.token)
                assertThat(name).isEqualTo(updatedCategoryNavigationCriteria.name)
                assertThat(description).isEqualTo(updatedCategoryNavigationCriteria.description)
                assertThat(criteriaKey.name).isEqualTo(updatedCategoryNavigationCriteria.setting)
                assertThat(expectedValue).isEqualTo(updatedCategoryNavigationCriteria.expectedValue)
                assertThat(isDefault).isEqualTo(updatedCategoryNavigationCriteria.isDefault)
                assertThat(deleted).isTrue()

                assertThat(getLinkedCategoryTreeNodes().map { it.token }).containsExactly(categoryTreeNode2.token)
            }

            val dbNode = CategoryTreeNodeQueries.findByToken(session, categoryTreeNode.token)
            assertThat(dbNode.getNavigationCriteria().map { it.token }).isEmpty()

            val dbNode2 = CategoryTreeNodeQueries.findByToken(session, categoryTreeNode2.token)
            assertThat(dbNode2.getNavigationCriteria().map { it.token })
                .containsExactly(updatedCategoryNavigationCriteria.token)
        }
    }

    @Test
    fun `criteria can be created before the linked nodes are created`() {
        val categoryNavigationCriteria = serviceEventFixture.createCategoryNavigationCriteria(
            categoryTreeNodeTokens = listOf(tokenGenerator.generateToken(TokenType.CATEGORY_TREE_NODE)),
            name = "Test Criteria",
            description = "Description",
            criteriaKey = NAVIGATION_TREE_TEST_SETTING_230313,
            expectedValue = "TEST_VALUE",
            isDefault = true,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCriteria = CategoryNavigationCriteriaQueries.findByToken(session, categoryNavigationCriteria.token)
            with(dbCriteria) {
                assertThat(token).isEqualTo(categoryNavigationCriteria.token)
                assertThat(name).isEqualTo(categoryNavigationCriteria.name)
                assertThat(description).isEqualTo(categoryNavigationCriteria.description)
                assertThat(criteriaKey.name).isEqualTo(categoryNavigationCriteria.setting)
                assertThat(expectedValue).isEqualTo(categoryNavigationCriteria.expectedValue)
                assertThat(isDefault).isEqualTo(categoryNavigationCriteria.isDefault)
                assertThat(deleted).isFalse()

                assertThat(getLinkedCategoryTreeNodes()).isEmpty()
            }
        }

        val categoryTreeNode = serviceEventFixture.createCategoryTreeNode(
            pathIdentifier = "tree_node",
            englishDisplayName = "Tree Node",
            token = categoryNavigationCriteria.linkedCategoryTreeNodeTokens.single(),
        )

        transactor.callPrimaryReadOnly { session ->
            val dbCriteria = CategoryNavigationCriteriaQueries.findByToken(session, categoryNavigationCriteria.token)
            with(dbCriteria) {
                assertThat(token).isEqualTo(categoryNavigationCriteria.token)
                assertThat(name).isEqualTo(categoryNavigationCriteria.name)
                assertThat(description).isEqualTo(categoryNavigationCriteria.description)
                assertThat(criteriaKey.name).isEqualTo(categoryNavigationCriteria.setting)
                assertThat(expectedValue).isEqualTo(categoryNavigationCriteria.expectedValue)
                assertThat(isDefault).isEqualTo(categoryNavigationCriteria.isDefault)
                assertThat(deleted).isFalse()

                assertThat(getLinkedCategoryTreeNodes().map { it.token }).containsExactly(categoryTreeNode.token)
            }

            val dbNode = CategoryTreeNodeQueries.findByToken(session, categoryTreeNode.token)
            assertThat(dbNode.getNavigationCriteria().map { it.token })
                .containsExactly(categoryNavigationCriteria.token)
        }
    }
}
