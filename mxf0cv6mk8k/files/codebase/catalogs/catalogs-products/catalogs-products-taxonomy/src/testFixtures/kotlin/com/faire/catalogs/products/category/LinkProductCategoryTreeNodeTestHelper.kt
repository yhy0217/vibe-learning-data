package com.faire.catalogs.products.category

import com.faire.catalogs.products.service.LinkProductCategoryTreeNodeHelper
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting

/**
 * Test helper that provides access to [LinkProductCategoryTreeNodeHelper] for integration tests in other catalogs sub-modules.
 * This allows tests to synchronously link products to category tree nodes without relying on event processing.
 */
@VisibleForTesting
@TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)
@Singleton
class LinkProductCategoryTreeNodeTestHelper @Inject internal constructor(
    private val linkProductCategoryTreeNodeHelper: LinkProductCategoryTreeNodeHelper,
) {
    /**
     * Links a product to a category tree node synchronously in the database.
     * This is preferred over event-based linking in tests for immediate, reliable results.
     */
    fun linkProductToCategoryTreeNode(
        productToken: Token<PRODUCT>,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
    ) {
        linkProductCategoryTreeNodeHelper.linkProductToCategoryTreeNode(
            productToken = productToken,
            categoryTreeNodeToken = categoryTreeNodeToken,
        )
    }
}
