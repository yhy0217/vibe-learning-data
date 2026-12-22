package com.faire.categories

import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbCategoryNavigationCriteriaTable
import com.faire.localization.LocaleKey
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.AlgotorialTrigger.AlgotorialTriggerKey
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.proto.data.NavigationTreeNode
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
@MiskTest(startService = true)
internal class LayoutCategoryNavigationCriteriaEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Test
    fun `syncing categories work`() {
        val testEvent = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "test",
            englishDisplayName = "test",
            parentNodePathIdentifier = null,
            treeLevel = 1,
            withLocaleKeysForLocalizedData = setOf(LocaleKey.ENGLISH),
        )
        val testCriteriaEvent = testSetupHelper.createCategoryNavigationCriteria(
            name = "test",
            description = "test",
            criteriaKey = NavigationCriteriaKey.JUST_FOR_YOU_VISIBILITY,
            expectedValue = "true",
            isDefault = true,
            linkedCategoryTreeNodeTokens = listOf(testEvent).map { it.token },
        )
        transactor.callPrimaryReadOnly { session ->
            val criteria = session.createYawnCriteria(DbCategoryNavigationCriteriaTable) { row ->
                addEq(row.token, testCriteriaEvent.token)
            }.uniqueResult()!!
            with(criteria) {
                assertThat(name).isEqualTo(testCriteriaEvent.name)
                assertThat(description).isEqualTo(testCriteriaEvent.description)
                assertThat(criteriaKey.name).isEqualTo(testCriteriaEvent.setting)
                assertThat(expectedValue).isEqualTo(testCriteriaEvent.expectedValue)
                assertThat(isDefault).isTrue()
                val categoryTreeNode = linkedCategoryTreeNodes.single()
                assertThat(categoryTreeNode.token).isEqualTo(testEvent.token)
                assertThat(categoryTreeNode.treeLevel).isEqualTo(1)
                assertThat(categoryTreeNode.englishDisplayName).isEqualTo("test")
                assertThat(linkedNavigationTreeNodes).isEmpty()
            }
        }
    }

    @Test
    fun `syncing navigation nodes works`() {
        val testEvent = testSetupHelper.createNavigationTreeNode(
            nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
            pathIdentifier = "top_products",
            displayName = "Top Products",
            filters = setOf(),
            keywords = setOf("key", "words"),
            algotorialTriggers = setOf(AlgotorialTriggerKey.SUMMER_SHOP),
        )

        val testCriteriaEvent = testSetupHelper.createCategoryNavigationCriteria(
            name = "test",
            description = "test",
            criteriaKey = NavigationCriteriaKey.JUST_FOR_YOU_VISIBILITY,
            expectedValue = "true",
            isDefault = true,
            linkedNavigationTreeNodeTokens = listOf(testEvent).map { it.token },
        )
        transactor.callPrimaryReadOnly { session ->
            val criteria = session.createYawnCriteria(DbCategoryNavigationCriteriaTable) { row ->
                addEq(row.token, testCriteriaEvent.token)
            }.uniqueResult()!!
            with(criteria) {
                assertThat(name).isEqualTo(testCriteriaEvent.name)
                assertThat(description).isEqualTo(testCriteriaEvent.description)
                assertThat(criteriaKey.name).isEqualTo(testCriteriaEvent.setting)
                assertThat(expectedValue).isEqualTo(testCriteriaEvent.expectedValue)
                assertThat(isDefault).isTrue()
                assertThat(linkedCategoryTreeNodes).isEmpty()
                assertThat(linkedNavigationTreeNodes.map { it.token }).containsExactly(testEvent.token)
                val navigationTreeNode = linkedNavigationTreeNodes.single()
                assertThat(navigationTreeNode.token).isEqualTo(testEvent.token)
                assertThat(navigationTreeNode.displayName).isEqualTo("Top Products")
                assertThat(navigationTreeNode.keywords).containsExactlyInAnyOrder("key", "words")
                assertThat(navigationTreeNode.algotorialTriggers.map { it.algotorialTrigger })
                    .containsExactlyInAnyOrder(AlgotorialTriggerKey.SUMMER_SHOP)
            }
        }

        eventBus.simulatePublish(
            testEvent.copy(
                version = testEvent.version + 1,
                algotorialTriggers = setOf(AlgotorialTriggerKey.SUMMER_SHOP, AlgotorialTriggerKey.BROWSE_TEST_HUB),
            ),
        )
        transactor.callPrimaryReadOnly { session ->
            val criteria = session.createYawnCriteria(DbCategoryNavigationCriteriaTable) { row ->
                addEq(row.token, testCriteriaEvent.token)
            }.uniqueResult()!!
            with(criteria) {
                assertThat(name).isEqualTo(testCriteriaEvent.name)
                assertThat(description).isEqualTo(testCriteriaEvent.description)
                assertThat(criteriaKey.name).isEqualTo(testCriteriaEvent.setting)
                assertThat(expectedValue).isEqualTo(testCriteriaEvent.expectedValue)
                assertThat(isDefault).isTrue()
                assertThat(linkedCategoryTreeNodes).isEmpty()
                assertThat(linkedNavigationTreeNodes.map { it.token }).containsExactly(testEvent.token)
                val navigationTreeNode = linkedNavigationTreeNodes.single()
                assertThat(navigationTreeNode.token).isEqualTo(testEvent.token)
                assertThat(navigationTreeNode.displayName).isEqualTo("Top Products")
                assertThat(navigationTreeNode.keywords).containsExactlyInAnyOrder("key", "words")
                assertThat(navigationTreeNode.algotorialTriggers.map { it.algotorialTrigger })
                    .containsExactlyInAnyOrder(AlgotorialTriggerKey.SUMMER_SHOP, AlgotorialTriggerKey.BROWSE_TEST_HUB)
            }
        }
    }
}
