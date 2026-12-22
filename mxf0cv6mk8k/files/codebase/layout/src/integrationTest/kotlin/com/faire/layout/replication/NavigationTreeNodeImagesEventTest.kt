package com.faire.layout.replication

import com.faire.categories.navigations.NavigationTreeNodeEvent
import com.faire.common.Token
import com.faire.common.TokenType.NAVIGATION_TREE_NODE
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbNavigationTreeNodeTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Image
import com.faire.proto.data.NavigationTreeNode
import com.faire.proto.data.NavigationTreeNode.NodeContentType.PRODUCT
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class NavigationTreeNodeImagesEventTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `images on NavigationTreeNodeEvent are persisted on the layout side`() {
        val navigationTreeNodeToken = Token.generate<NAVIGATION_TREE_NODE>()
        val initialImages = setOf(
            Image(
                token = "i_navnode_1",
                url = "https://example.com/nav-image-1.jpg",
                optimizedUrl = "https://example.com/nav-image-1.jpg?format=jpg",
                width = 100,
                height = 200,
                tags = listOf("category_page_visual_nav_back_image"),
            ),
        )

        eventBus.simulatePublish(buildNavigationTreeNodeEvent(navigationTreeNodeToken, initialImages))

        transactor.callReplicaReadOnly { session ->
            val dbNode = session.createYawnCriteria(DbNavigationTreeNodeTable) { navigationTreeNode ->
                addEq(navigationTreeNode.token, navigationTreeNodeToken)
            }.uniqueResult()!!
            assertThat(dbNode.images.map { it.toWire() }).containsExactlyElementsOf(initialImages)
        }

        // Update the images via a follow-up event and verify the join table is reconciled.
        val updatedImages = setOf(
            Image(
                token = "i_navnode_2",
                url = "https://example.com/nav-image-2.jpg",
                width = 100,
                height = 200,
                tags = listOf("square_category_tiles"),
            ),
        )
        eventBus.simulatePublish(
            buildNavigationTreeNodeEvent(navigationTreeNodeToken, updatedImages, version = 2L),
        )

        transactor.callReplicaReadOnly { session ->
            val dbNode = session.createYawnCriteria(DbNavigationTreeNodeTable) { navigationTreeNode ->
                addEq(navigationTreeNode.token, navigationTreeNodeToken)
            }.uniqueResult()!!
            val expected = updatedImages.map {
                it.copy(optimizedUrl = "https://example.com/nav-image-2.jpg?format=jpg")
            }
            assertThat(dbNode.images.map { it.toWire() }).containsExactlyElementsOf(expected)
        }
    }

    @Test
    fun `null images on NavigationTreeNodeEvent leaves persisted images untouched (backward compatibility)`() {
        val navigationTreeNodeToken = Token.generate<NAVIGATION_TREE_NODE>()
        val initialImages = setOf(
            Image(
                token = "i_navnode_3",
                url = "https://example.com/nav-image-3.jpg",
                optimizedUrl = "https://example.com/nav-image-3.jpg?format=jpg",
                width = 100,
                height = 200,
                tags = listOf("square_category_tiles"),
            ),
        )

        eventBus.simulatePublish(buildNavigationTreeNodeEvent(navigationTreeNodeToken, initialImages))

        // Re-publish without images (simulates an older publisher that does not populate the new field).
        eventBus.simulatePublish(
            buildNavigationTreeNodeEvent(navigationTreeNodeToken, images = null, version = 2L),
        )

        transactor.callReplicaReadOnly { session ->
            val dbNode = session.createYawnCriteria(DbNavigationTreeNodeTable) { navigationTreeNode ->
                addEq(navigationTreeNode.token, navigationTreeNodeToken)
            }.uniqueResult()!!
            assertThat(dbNode.images.map { it.toWire() }).containsExactlyElementsOf(initialImages)
        }
    }

    @Test
    fun `null featuredStatus on NavigationTreeNodeEvent leaves persisted featuredStatus untouched`() {
        val navigationTreeNodeToken = Token.generate<NAVIGATION_TREE_NODE>()

        eventBus.simulatePublish(
            buildNavigationTreeNodeEvent(
                token = navigationTreeNodeToken,
                images = setOf(),
                featuredStatus = NavigationTreeNode.FeaturedStatus.FEATURED,
            ),
        )

        eventBus.simulatePublish(
            buildNavigationTreeNodeEvent(
                token = navigationTreeNodeToken,
                images = null,
                featuredStatus = null,
                version = 2L,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbNode = session.createYawnCriteria(DbNavigationTreeNodeTable) { navigationTreeNode ->
                addEq(navigationTreeNode.token, navigationTreeNodeToken)
            }.uniqueResult()!!
            assertThat(dbNode.featuredStatus).isEqualTo(NavigationTreeNode.FeaturedStatus.FEATURED)
        }
    }

    private fun buildNavigationTreeNodeEvent(
        token: Token<NAVIGATION_TREE_NODE>,
        images: Set<Image>?,
        featuredStatus: NavigationTreeNode.FeaturedStatus? = null,
        version: Long = 1L,
    ): NavigationTreeNodeEvent {
        return NavigationTreeNodeEvent(
            token = token,
            version = version,
            parentCategoryNodeToken = null,
            parentNavigationNodeToken = null,
            active = true,
            deleted = false,
            nodeContentType = PRODUCT,
            pathIdentifier = "test|nav|node",
            layoutOrder = 1,
            urlId = "test_nav_node",
            displayName = "Test Nav Node",
            uniqueDisplayName = null,
            filters = setOf(),
            images = images,
            featuredStatus = featuredStatus,
        )
    }
}
