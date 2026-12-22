package com.faire.layout.replication

import com.faire.categories.CategoryTreeNodeEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbCategoryTreeNodeTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Image
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class CategoryTreeNodeEventTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `create DbCategoryTreeNode`() {
        val categoryTreeNodeToken = Token.generate<CATEGORY_TREE_NODE>()
        val images = setOf(
            Image(
                token = "i_123",
                url = "https://example.com/image.jpg",
                optimizedUrl = "https://example.com/image.jpg?format=jpg",
                width = 100,
                height = 200,
                tags = listOf("tag1", "tag2"),
            ),
        )
        val event = CategoryTreeNodeEvent(
            token = categoryTreeNodeToken,
            version = 1L,
            parentNodeToken = null,
            position = 1,
            urlId = "pets|turtle",
            categoryTreeName = "FAIRE_CATEGORY_TREE",
            active = true,
            deleted = false,
            pathIdentifier = "pets|turtle",
            treeLevel = 2,
            images = images,
            englishDisplayName = "Turtle",
        )
        eventBus.simulatePublish(event)

        transactor.callReplicaReadOnly { session ->
            val dbCategoryTreeNode = session.createYawnCriteria(DbCategoryTreeNodeTable) { categoryTreeNode ->
                addEq(categoryTreeNode.token, categoryTreeNodeToken)
            }.uniqueResult()!!
            with(dbCategoryTreeNode) {
                assertThat(active).isTrue()
                assertThat(deleted).isFalse()
                assertThat(this.images.map { it.toWire() }).containsExactlyElementsOf(images)
            }
        }

        val newImages = setOf(
            Image(
                token = "i_456",
                url = "https://example.com/image_2.jpg",
                width = 100,
                height = 200,
                tags = listOf("tag1", "tag2"),
            ),
        )
        eventBus.simulatePublish(event.copy(images = newImages))

        transactor.callReplicaReadOnly { session ->
            val dbCategoryTreeNode = session.createYawnCriteria(DbCategoryTreeNodeTable) { categoryTreeNode ->
                addEq(categoryTreeNode.token, categoryTreeNodeToken)
            }.uniqueResult()!!
            with(dbCategoryTreeNode) {
                assertThat(active).isTrue()
                assertThat(deleted).isFalse()
                val expectedNewImages = newImages.map { it.copy(optimizedUrl = "https://example.com/image_2.jpg?format=jpg") }
                assertThat(this.images.map { it.toWire() }).containsExactlyElementsOf(expectedNewImages)
            }
        }
    }
}
