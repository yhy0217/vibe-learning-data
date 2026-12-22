package com.faire.layout.category

import com.faire.catalogs.categories.linkProductToCategoryTreeNode
import com.faire.catalogs.categories.updateProductCategoryTreeNodeLink
import com.faire.category.ProductCategoryPathIdentifierFetcher.Companion.getCategoryCacheKey
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.products.taxonomy.updateCategoryTreeNode
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val KITCHEN = "home|kitchen"
private const val DECOR = "home|decor"

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class LayoutProductCategoryPathIdentifierDataLoaderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var dataLoader: LayoutProductCategoryPathIdentifierDataLoader

    private val brandToken = Token.generate<BRAND>()

    @Test
    fun `a product resolves to the cache key of every category it is linked to`() {
        val productToken = Token.generate<PRODUCT>()
        linkToNewNode(productToken, KITCHEN)
        linkToNewNode(productToken, DECOR)

        assertThat(dataLoader.fetchProductCategories(setOf(productToken)))
            .isEqualTo(mapOf(productToken to setOf(getCategoryCacheKey(KITCHEN), getCategoryCacheKey(DECOR))))
    }

    @Test
    fun `a removed category link is not served`() {
        val productToken = Token.generate<PRODUCT>()
        val kitchen = linkToNewNode(productToken, KITCHEN)
        linkToNewNode(productToken, DECOR)

        serviceEventFixture.updateProductCategoryTreeNodeLink(kitchen, productToken) { it.copy(deleted = true) }

        assertThat(dataLoader.fetchProductCategories(setOf(productToken)))
            .isEqualTo(mapOf(productToken to setOf(getCategoryCacheKey(DECOR))))
    }

    @Test
    fun `a link to a deleted category is not served`() {
        val productToken = Token.generate<PRODUCT>()
        val kitchen = linkToNewNode(productToken, KITCHEN)
        linkToNewNode(productToken, DECOR)

        serviceEventFixture.updateCategoryTreeNode(kitchen) { it.copy(deleted = true) }

        assertThat(dataLoader.fetchProductCategories(setOf(productToken)))
            .isEqualTo(mapOf(productToken to setOf(getCategoryCacheKey(DECOR))))
    }

    @Test
    fun `a product with no category still gets an entry, with no keys`() {
        val productToken = Token.generate<PRODUCT>()

        assertThat(dataLoader.fetchProductCategories(setOf(productToken)))
            .isEqualTo(mapOf(productToken to setOf<String>()))
    }

    private fun linkToNewNode(productToken: Token<PRODUCT>, pathIdentifier: String): Token<CATEGORY_TREE_NODE> {
        val node = testSetupHelper.createCategoryTreeNode(
            pathIdentifier = pathIdentifier,
            englishDisplayName = pathIdentifier,
        )
        serviceEventFixture.linkProductToCategoryTreeNode(
            categoryTreeNodeToken = node.token,
            brandToken = brandToken,
            productToken = productToken,
            categoryTreeNodePathIdentifier = pathIdentifier,
        )
        return node.token
    }
}
