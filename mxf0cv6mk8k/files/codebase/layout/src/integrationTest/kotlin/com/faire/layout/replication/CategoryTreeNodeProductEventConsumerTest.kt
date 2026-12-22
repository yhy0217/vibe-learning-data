package com.faire.layout.replication

import com.faire.catalogs.categories.linkProductToCategoryTreeNode
import com.faire.catalogs.categories.updateProductCategoryTreeNodeLink
import com.faire.category.FaireCategoryTreeProvider.Companion.FAIRE_CATEGORY_TREE
import com.faire.category.ProductCategoryPathIdentifierFetcher
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.apparel.LayoutApparelCategoryProductCache
import com.faire.layout.persistence.DbApparelProductTable
import com.faire.layout.persistence.DbCategoryTreeNodeProductTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup.APPAREL
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup.OTHER_CATEGORY
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_TILE)
@MiskTest(startService = true)
internal class CategoryTreeNodeProductEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var layoutApparelCategoryProductCache: LayoutApparelCategoryProductCache

    @Inject
    private lateinit var productCategoryPathIdentifierFetcher: ProductCategoryPathIdentifierFetcher

    private val nodeToken = Token.generate<CATEGORY_TREE_NODE>()
    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `linking product to category works correctly`() {
        val event = serviceEventFixture.linkProductToCategoryTreeNode(
            categoryTreeNodeToken = nodeToken,
            brandToken = brandToken,
            productToken = "p_abcdef".toToken(),
            categoryTreeName = "TREE",
            categoryTreeNodePathIdentifier = "apparel",
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRow = session.createYawnCriteria(DbCategoryTreeNodeProductTable) { row ->
                addEq(row.cid.productToken, "p_abcdef".toToken())
            }.uniqueResult()!!

            with(dbRow) {
                assertThat(cid.categoryTreeNodeToken).isEqualTo(nodeToken)
                assertThat(categoryTreeNode).isNull()
                assertThat(categoryTreeName).isEqualTo(FAIRE_CATEGORY_TREE)
                assertThat(cid.categoryTreeNodePathIdentifier).isEqualTo("apparel")
                assertThat(deleted).isFalse()
                assertThat(sourceVersion).isEqualTo(event.version)
            }
        }

        testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "pets|turtle",
            englishDisplayName = "Turtle",
            categoryTreeNodeToken = nodeToken,
        )

        transactor.callPrimaryReadOnly { session ->
            val dbRow = session.createYawnCriteria(DbCategoryTreeNodeProductTable) { row ->
                addEq(row.cid.productToken, "p_abcdef".toToken())
            }.uniqueResult()!!
            with(dbRow) {
                assertThat(cid.categoryTreeNodeToken).isEqualTo(nodeToken)
                assertThat(categoryTreeNode).isNotNull()
            }
        }
    }

    @Test
    fun `apparel product cache will be updated`() {
        val apparelNode = testSetupHelper.createCategoryTreeNode(pathIdentifier = "apparel", englishDisplayName = "apparel")
        testSetupHelper.createCategoryTreeNodeMetadata(apparelNode.token, APPAREL, false)

        val productToken = "p_abcdef".toToken<TokenType.PRODUCT>()
        val event = serviceEventFixture.linkProductToCategoryTreeNode(
            categoryTreeNodeToken = apparelNode.token,
            brandToken = brandToken,
            productToken = productToken,
            categoryTreeName = FAIRE_CATEGORY_TREE,
            categoryTreeNodePathIdentifier = "apparel",
        )

        assertThat(isApparelFromDb(productToken)).isTrue()
        assertThat(layoutApparelCategoryProductCache.isApparelCategoryProduct(productToken)).isTrue()

        serviceEventFixture.updateProductCategoryTreeNodeLink(event.categoryTreeNodeToken, event.productToken) { event ->
            event.copy(deleted = true)
        }

        assertThat(isApparelFromDb(productToken)).isFalse()
        assertThat(layoutApparelCategoryProductCache.isApparelCategoryProduct(productToken)).isFalse()
    }

    @Test
    fun `product linked to a nested apparel node is apparel`() {
        val parentNode = testSetupHelper.createCategoryTreeNode(pathIdentifier = "kids", englishDisplayName = "Kids")
        val nestedApparelNode = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = "kids|clothing",
            englishDisplayName = "Clothing",
            parentNodeToken = parentNode.token,
            treeLevel = 2,
        )
        testSetupHelper.createCategoryTreeNodeMetadata(nestedApparelNode.token, APPAREL, false)

        val productToken = Token.generate<TokenType.PRODUCT>()
        serviceEventFixture.linkProductToCategoryTreeNode(
            categoryTreeNodeToken = nestedApparelNode.token,
            brandToken = brandToken,
            productToken = productToken,
            categoryTreeName = FAIRE_CATEGORY_TREE,
            categoryTreeNodePathIdentifier = "kids|clothing",
        )

        assertThat(isApparelFromDb(productToken)).isTrue()
        assertThat(layoutApparelCategoryProductCache.isApparelCategoryProduct(productToken)).isTrue()
    }

    @Test
    fun `product linked only to a non apparel node is not apparel`() {
        val node = testSetupHelper.createCategoryTreeNode(pathIdentifier = "home", englishDisplayName = "Home")
        testSetupHelper.createCategoryTreeNodeMetadata(node.token, OTHER_CATEGORY, false)

        val productToken = Token.generate<TokenType.PRODUCT>()
        serviceEventFixture.linkProductToCategoryTreeNode(
            categoryTreeNodeToken = node.token,
            brandToken = brandToken,
            productToken = productToken,
            categoryTreeName = FAIRE_CATEGORY_TREE,
            categoryTreeNodePathIdentifier = "home",
        )

        assertThat(isApparelFromDb(productToken)).isFalse()
        assertThat(layoutApparelCategoryProductCache.isApparelCategoryProduct(productToken)).isFalse()
    }

    @Test
    fun `category path cache will be invalidated`() {
        val node = testSetupHelper.createCategoryTreeNode(pathIdentifier = "pets|turtle", englishDisplayName = "Turtle")
        val productToken = Token.generate<TokenType.PRODUCT>()
        val event = serviceEventFixture.linkProductToCategoryTreeNode(
            categoryTreeNodeToken = node.token,
            brandToken = brandToken,
            productToken = productToken,
            categoryTreeNodePathIdentifier = "pets|turtle",
        )

        assertThat(productCategoryPathIdentifierFetcher.getAllProductCategoryPathIdentifiers(setOf(productToken)))
            .isEqualTo(mapOf(productToken to setOf("pets|turtle")))

        serviceEventFixture.updateProductCategoryTreeNodeLink(event.categoryTreeNodeToken, event.productToken) { event ->
            event.copy(deleted = true)
        }

        assertThat(productCategoryPathIdentifierFetcher.getAllProductCategoryPathIdentifiers(setOf(productToken)))
            .isEqualTo(mapOf(productToken to setOf<String>()))
    }

    private fun isApparelFromDb(productToken: Token<TokenType.PRODUCT>): Boolean {
        return transactor.callPrimary { session ->
            session.createYawnProjectedCriteria(DbApparelProductTable) { row ->
                addEq(row.productToken, productToken)
                project(row.isApparel)
            }.uniqueResult()!!
        }
    }
}
