package com.faire.layout.categories

import com.faire.category.CategoryTreeTestFixtures
import com.faire.category.NavigationTreeTestFixtures
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbCategoryTreeNodeTable
import com.faire.layout.persistence.DbNavigationTreeNodeTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Category
import com.faire.proto.data.CategoryNavigationCriteria
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.settings.LocalizationSetting.SUPPORTED_LOCALES
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Opt-in [TestScenario] that seeds the database with category-tree, navigation-tree, taxonomy-type,
 * and category-navigation-criteria data shared by tests that exercise the category tree. Inject
 * [Factory] and [com.faire.scenario.TestScenarioRunner] (available by default via
 * [com.faire.layout.TestLayoutAppModule]) and call `setup(factory)` in `@BeforeEach`:
 *
 * ```
 * @BeforeEach
 * fun setup() {
 *     testScenarioRunner.setup(categoriesTestScenarioFactory)
 *     // ... other setup
 * }
 * ```
 */
class CategoriesTestScenario : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val testSetupHelper: TestSetupHelper,
        private val categoryTreeTestFixtures: CategoryTreeTestFixtures,
        private val settings: Settings,
        private val transactor: Transactor,
    ) : TestScenarioFactory<CategoriesTestScenario>() {
        override fun create(): CategoriesTestScenario {
            createGeneralCategories(
                categories = categoryTreeTestFixtures.unifiedFaireCategoryTreeResponse.generalCategories,
                parentNodeToken = null,
            )

            createAndLinkTaxonomyTypes()

            testSetupHelper.createNavigationTreeNodes(NavigationTreeTestFixtures.navigationTreeNodes)

            for ((criteria, pathIdentifiers) in categoryTreeTestFixtures.unifiedFaireCategoryTreeNavigationCriteria) {
                createCategoryNavigationCriteria(criteria, pathIdentifiers)
            }

            return CategoriesTestScenario()
        }

        private fun createCategoryNavigationCriteria(criteria: CategoryNavigationCriteria, pathIdentifiers: Set<String>) {
            val categoryTreeNodeTokens = transactor.callReplicaReadOnly { session ->
                session.createYawnCriteria(DbCategoryTreeNodeTable) { row ->
                    addEq(row.deleted, false)
                    addIn(row.pathIdentifier, pathIdentifiers)
                }.applyProjection { row ->
                    project(row.token)
                }.list()
            }
            val navigationTreeNodeTokens = transactor.callReplicaReadOnly { session ->
                session.createYawnCriteria(DbNavigationTreeNodeTable) { row ->
                    addEq(row.deleted, false)
                    addIn(row.pathIdentifier, pathIdentifiers)
                }.applyProjection { row ->
                    project(row.token)
                }.list()
            }
            testSetupHelper.createCategoryNavigationCriteria(
                name = criteria.name!!,
                description = criteria.description!!,
                criteriaKey = criteria.navigationCriteriaKey!!,
                expectedValue = criteria.expectedValue!!,
                isDefault = criteria.isDefault!!,
                linkedCategoryTreeNodeTokens = categoryTreeNodeTokens,
                linkedNavigationTreeNodeTokens = navigationTreeNodeTokens,
            )
        }

        private fun createGeneralCategories(
            categories: List<Category>,
            parentNodeToken: Token<CATEGORY_TREE_NODE>?,
        ) {
            for ((position, category) in categories.withIndex()) {
                val categoryTreeNode = testSetupHelper.createCategoryTreeNode(
                    pathIdentifier = category.pathIdentifier!!,
                    englishDisplayName = category.name!!,
                    parentNodeToken = parentNodeToken,
                    position = position,
                    treeLevel = category.treeLevel!!,
                    active = !category.name!!.startsWith("Inactive -"),
                    withLocaleKeysForLocalizedData = settings.get(SUPPORTED_LOCALES),
                )
                val metadata = category.treeNodeMetadata
                if (metadata != null) {
                    testSetupHelper.createCategoryTreeNodeMetadata(
                        categoryTreeNodeToken = categoryTreeNode.token,
                        categoryGroup = metadata.categoryGroup ?: CategoryGroup.OTHER_CATEGORY,
                        isAlcoholCategory = metadata.isAlcoholCategory ?: false,
                    )
                }
                createGeneralCategories(category.subCategories, categoryTreeNode.token)
            }
        }

        // Create and link some commonly used taxonomy types that can be used for the majority of tests
        private fun createAndLinkTaxonomyTypes() {
            testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
                listOf("apparel", "apparel|womens_apparel", "apparel|womens_apparel|activewear"),
                "Yoga Leggings - Women's",
            )

            testSetupHelper.linkCategoryTreeNodeToTaxonomyType(
                listOf("home_living", "home_living|bedding", "home_living|bedding|pillows"),
                "Quilt",
            )
        }
    }
}
