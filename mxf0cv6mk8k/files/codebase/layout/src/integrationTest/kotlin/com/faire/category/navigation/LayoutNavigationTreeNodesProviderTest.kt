package com.faire.category.navigation

import com.faire.categories.CategoryTreeNodeEvent
import com.faire.categories.navigations.NavigationTreeNodeEvent
import com.faire.categories.navigations.NavigationTreeNodeLocalizedDataEvent
import com.faire.category.CategoryNames
import com.faire.category.navigation.NavigationTreeNodesProvider.Companion.ROOT_PATH_IDENTIFIER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.session.toSeedData
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.CategoryQueries
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.Translation
import com.faire.persistence.Transactor
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.proto.data.NavigationCriteriaKey.NAVIGATION_TREE_TEST_SETTING_230313
import com.faire.proto.data.NavigationCriteriaKey.NAVIGATION_TREE_USER_GROUPS
import com.faire.proto.data.NavigationTreeNode
import jakarta.inject.Inject
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
@MiskTest(startService = true)
internal class LayoutNavigationTreeNodesProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var navigationTreeNodesProvider: CachedNavigationTreeNodesProvider

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var activeCriteriaWithLinkedNodesProvider: ActiveCriteriaWithLinkedNodesProvider

    @Inject
    private lateinit var transactor: Transactor

    lateinit var retailerUserTester: RetailerUserTester

    private val createdNavigationNodes = mutableMapOf<String, NavigationTreeNodeEvent>()

    @Test
    fun `get localized navigation tree node`() {
        val topLevelNavigationNode = testSetupHelper.createNavigationTreeNode(
            nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
            pathIdentifier = "top_products",
            displayName = "Top Products",
            uniqueDisplayName = "Unique Top Products 1",
            layoutOrder = 9,
            filters = setOf(),
        )

        val englishEvent = NavigationTreeNodeLocalizedDataEvent(
            version = 1L,
            localeKey = ENGLISH,
            parentToken = topLevelNavigationNode.token,
            displayNameTranslation = Translation(text = "Top Products", state = Translation.State.TRANSLATED),
            uniqueDisplayNameTranslation = Translation(text = "Unique Top Products", state = Translation.State.TRANSLATED),
        )
        eventBus.simulatePublish(englishEvent)

        val frenchEvent = NavigationTreeNodeLocalizedDataEvent(
            version = 1L,
            localeKey = FRENCH,
            parentToken = topLevelNavigationNode.token,
            displayNameTranslation = Translation(text = "Produits phares", state = Translation.State.TRANSLATED),
            uniqueDisplayNameTranslation = null,
        )
        eventBus.simulatePublish(frenchEvent)

        val actionScopeSeed = actionScopedRequestInformationProvider.get().toSeedData()
        val englishNodesGroupedByParentPathIdentifier = actionScope.create(actionScopeSeed).inScope {
            navigationTreeNodesProvider.getNodesGroupedByParentPathIdentifier(localeKey = ENGLISH)
        }!!
        val englishNode = englishNodesGroupedByParentPathIdentifier[ROOT_PATH_IDENTIFIER]?.first {
            it.pathIdentifier == "top_products"
        }!!
        assertThat(englishNode.pathIdentifier).isEqualTo("top_products")
        assertThat(englishNode.englishDisplayName).isEqualTo("Top Products")
        // Translation for uniqueDisplayName is stored as Unique Top Products and not Unique Top Products 1
        assertThat(englishNode.uniqueDisplayName).isEqualTo("Unique Top Products")
        assertThat(englishNode.name).isEqualTo("Top Products")

        val nodesGroupedByParentPathIdentifier = actionScope.create(actionScopeSeed).inScope {
            navigationTreeNodesProvider.getNodesGroupedByParentPathIdentifier(localeKey = FRENCH)
        }!!
        val node = nodesGroupedByParentPathIdentifier[ROOT_PATH_IDENTIFIER]?.first { it.pathIdentifier == "top_products" }!!
        assertThat(node.pathIdentifier).isEqualTo("top_products")
        assertThat(node.englishDisplayName).isEqualTo("Top Products")
        // Default uniqueDisplayName is used and not the uniqueDisplayName from the translation event
        assertThat(node.uniqueDisplayName).isEqualTo("Unique Top Products 1")
        assertThat(node.name).isEqualTo("Produits phares")
    }

    @Test
    fun `category metadata for hub pages in navigation tree is expected`() {
        testSetupHelper.createNavigationTreeNode(
            nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
            pathIdentifier = "halloween_shop",
            displayName = CategoryNames.HALLOWEEN_SHOP,
            uniqueDisplayName = CategoryNames.HALLOWEEN_SHOP,
            layoutOrder = 1,
            filters = setOf(),
        )

        val actionScopeSeed = actionScopedRequestInformationProvider.get().toSeedData()
        val nodesGroupedByParentPathIdentifier = actionScope.create(actionScopeSeed).inScope {
            navigationTreeNodesProvider.getNodesGroupedByParentPathIdentifier(localeKey = ENGLISH)
        }!!

        val halloweenNode = nodesGroupedByParentPathIdentifier[ROOT_PATH_IDENTIFIER]
            ?.first { it.pathIdentifier == "halloween_shop" }!!
        assertThat(halloweenNode.pathIdentifier).isEqualTo("halloween_shop")
        assertThat(halloweenNode.englishDisplayName).isEqualTo(CategoryNames.HALLOWEEN_SHOP)
        assertThat(halloweenNode.uniqueDisplayName).isEqualTo(CategoryNames.HALLOWEEN_SHOP)
        // The category tree node metadata of the Halloween node should be set to HUB
        assertThat(halloweenNode.categoryTreeNodeMetadata?.categoryGroup).isEqualTo(CategoryGroup.HUB)
    }

    @Test
    fun `featured status is replicated from navigation tree node events`() {
        testSetupHelper.createNavigationTreeNode(
            nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
            pathIdentifier = "international_best_sellers",
            displayName = "International Best Sellers",
            uniqueDisplayName = "International Best Sellers",
            layoutOrder = 1,
            filters = setOf(),
            featuredStatus = NavigationTreeNode.FeaturedStatus.FEATURED,
        )

        val actionScopeSeed = actionScopedRequestInformationProvider.get().toSeedData()
        val nodesGroupedByParentPathIdentifier = actionScope.create(actionScopeSeed).inScope {
            navigationTreeNodesProvider.getNodesGroupedByParentPathIdentifier(localeKey = ENGLISH)
        }!!

        val featuredNode = nodesGroupedByParentPathIdentifier[ROOT_PATH_IDENTIFIER]
            ?.first { it.pathIdentifier == "international_best_sellers" }!!
        assertThat(featuredNode.featuredStatus).isEqualTo(NavigationTreeNode.FeaturedStatus.FEATURED)
    }

    @Test
    fun `navigation criteria are inherited from parent and backing categories`() {
        retailerUserTester = retailerUserTesterFactory.create()
        /**
         * Create test tree
         * c1         -> c2         -> n3
         * c1_core_apparel -> c2_core
         *                 -> c2_core_apparel
         * c1_apparel -> c2_apparel -> n3_apparel
         * n1_test    -> n2_test    -> n3_test
         *                          -> n3_test_apparel
         */
        val c1 = createCategoryNode("c1")
        val c2 = createCategoryNode("c1|c2", "c1")
        val n3 = createNavigationNode("c1|c2|n3", "c1|c2")
        val c1CoreAndApparel = createCategoryNode("c1_core_apparel")
        val c2Core = createCategoryNode("c1_core_apparel|c2_core", "c1_core_apparel")
        val c2CoreAndApparel = createCategoryNode("c1_core_apparel|c2_core_apparel", "c1_core_apparel")
        val c1Apparel = createCategoryNode("c1_apparel")
        val c2Apparel = createCategoryNode("c1_apparel|c2_apparel", "c1_apparel")
        val n3Apparel = createNavigationNode("c1_apparel|c2_apparel|n3_apparel", "c1_apparel|c2_apparel")
        val n1Test = createNavigationNode("n1_test")
        val n2Test = createNavigationNode("n1_test|n2_test", "n1_test")
        val n3Test = createNavigationNode("n1_test|n2_test|n3_test", "n1_test|n2_test")
        val n3TestApparel = createNavigationNode(
            "n1_test|n2_test|n3_test_apparel",
            "n1_test|n2_test",
            "c1_apparel|c2_apparel",
        )

        testSetupHelper.createCategoryNavigationCriteria(
            name = "apparel",
            description = "apparel",
            criteriaKey = NAVIGATION_TREE_USER_GROUPS,
            expectedValue = "APPAREL",
            isDefault = false,
            linkedCategoryTreeNodeTokens = listOf(c1Apparel.token, c1CoreAndApparel.token),
        )
        testSetupHelper.createCategoryNavigationCriteria(
            name = "core",
            description = "core",
            criteriaKey = NAVIGATION_TREE_USER_GROUPS,
            expectedValue = "CORE",
            isDefault = true,
            linkedCategoryTreeNodeTokens = listOf(c1CoreAndApparel.token, c2Core.token),
        )
        testSetupHelper.createCategoryNavigationCriteria(
            name = "Test Criteria",
            description = "Test",
            criteriaKey = NAVIGATION_TREE_TEST_SETTING_230313,
            expectedValue = "true",
            isDefault = false,
            linkedNavigationTreeNodeTokens = listOf(n1Test.token),
        )
        // Check criteria
        assertNavigationCriteriaKeysForPath(c1.pathIdentifier, listOf())
        assertNavigationCriteriaKeysForPath(c2.pathIdentifier, listOf())
        assertNavigationCriteriaKeysForPath(n3.pathIdentifier, listOf())
        assertExpectedValuesForPath(c1CoreAndApparel.pathIdentifier, listOf("CORE", "APPAREL"))
        assertExpectedValuesForPath(c2CoreAndApparel.pathIdentifier, listOf("CORE", "APPAREL"))
        assertExpectedValuesForPath(c2Core.pathIdentifier, listOf("CORE"))
        assertNavigationCriteriaKeysForPath(c1Apparel.pathIdentifier, listOf(NAVIGATION_TREE_USER_GROUPS))
        assertNavigationCriteriaKeysForPath(c2Apparel.pathIdentifier, listOf(NAVIGATION_TREE_USER_GROUPS))
        assertNavigationCriteriaKeysForPath(n3Apparel.pathIdentifier, listOf(NAVIGATION_TREE_USER_GROUPS))
        assertNavigationCriteriaKeysForPath(n1Test.pathIdentifier, listOf(NAVIGATION_TREE_TEST_SETTING_230313))
        assertNavigationCriteriaKeysForPath(n2Test.pathIdentifier, listOf(NAVIGATION_TREE_TEST_SETTING_230313))
        assertNavigationCriteriaKeysForPath(n3Test.pathIdentifier, listOf(NAVIGATION_TREE_TEST_SETTING_230313))
        assertNavigationCriteriaKeysForPath(
            path = n3TestApparel.pathIdentifier,
            expectedKeys = listOf(
                NAVIGATION_TREE_USER_GROUPS,
                NAVIGATION_TREE_TEST_SETTING_230313,
            ),
        )
    }

    private fun createCategoryNode(
        pathIdentifier: String,
        parentPathIdentifier: String? = null,
    ): CategoryTreeNodeEvent {
        return testSetupHelper.createCategoryTreeNode(
            pathIdentifier = pathIdentifier,
            englishDisplayName = pathIdentifier,
            parentNodePathIdentifier = parentPathIdentifier,
        )
    }

    private fun createNavigationNode(
        pathIdentifier: String,
        parentPathIdentifier: String? = null,
        backingPathIdentifier: String? = null,
    ): NavigationTreeNodeEvent {
        val backingCategoryToken = backingPathIdentifier?.let { backingPath ->
            transactor.callReplicaReadOnly { session ->
                CategoryQueries.getAllActiveNodes(session)
                    .firstOrNull { it.pathIdentifier == backingPath }
                    ?.token
            }
        }
        val parentCategoryNodeToken = parentPathIdentifier?.let { parentPath ->
            transactor.callReplicaReadOnly { session ->
                CategoryQueries.getAllActiveNodes(session)
                    .firstOrNull { it.pathIdentifier == parentPath }
                    ?.token
            }
        }
        val parentNavigationNodeToken = parentPathIdentifier?.let { parentPath ->
            createdNavigationNodes[parentPath]?.token
        }
        val node = testSetupHelper.createNavigationTreeNode(
            nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
            pathIdentifier = pathIdentifier,
            displayName = pathIdentifier,
            filters = setOf(),
            backingCategoryTokens = backingCategoryToken?.let { setOf(it) },
            parentCategoryNodeToken = parentCategoryNodeToken,
            parentNavigationNodeToken = parentNavigationNodeToken,
        )
        createdNavigationNodes[pathIdentifier] = node
        return node
    }

    private fun assertNavigationCriteriaKeysForPath(path: String, expectedKeys: List<NavigationCriteriaKey>) {
        assertThat(
            retailerUserTester.inSession {
                activeCriteriaWithLinkedNodesProvider.getWithAllLinkedNodes()
                    .filter { it.linkedPathIdentifiers.contains(path) }
                    .map { criteria -> criteria.navigationCriteriaKey }
            },
        ).containsExactlyInAnyOrderElementsOf(
            expectedKeys,
        )
    }

    private fun assertExpectedValuesForPath(
        pathIdentifier: String,
        expectedValues: List<String>,
    ) {
        assertThat(
            retailerUserTester.inSession {
                activeCriteriaWithLinkedNodesProvider.getWithAllLinkedNodes()
                    .filter { it.linkedPathIdentifiers.contains(pathIdentifier) }
                    .map { criteria -> criteria.expectedValue }
            },
        ).containsExactlyInAnyOrderElementsOf(expectedValues)
    }
}
