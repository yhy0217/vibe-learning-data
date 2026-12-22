@file:TagProductArea(ProductArea.NAVIGATION_INFRASTRUCTURE)

package com.faire.catalogs.categories

import com.faire.category.FaireCategoryTreeProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private val CATEGORY_TREE_NODE_PRODUCTS by eventIdentifier<
    Pair<Token<CATEGORY_TREE_NODE>, Token<PRODUCT>>,
    CategoryTreeNodeProductEvent,
    >()

fun ServiceEventFixture.linkProductToCategoryTreeNode(
    categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
    brandToken: Token<BRAND>,
    productToken: Token<PRODUCT>,
    categoryTreeName: String = FaireCategoryTreeProvider.FAIRE_CATEGORY_TREE,
    categoryTreeNodePathIdentifier: String = "test-category",
): CategoryTreeNodeProductEvent = createEvent(CATEGORY_TREE_NODE_PRODUCTS, categoryTreeNodeToken to productToken) {
    CategoryTreeNodeProductEvent(
        productToken = productToken,
        brandToken = brandToken,
        categoryTreeNodeToken = categoryTreeNodeToken,
        categoryTreeName = categoryTreeName,
        categoryTreeNodePathIdentifier = categoryTreeNodePathIdentifier,
        deleted = false,
        version = 1L,
    )
}

fun ServiceEventFixture.updateProductCategoryTreeNodeLink(
    categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
    productToken: Token<PRODUCT>,
    eventModifier: (event: CategoryTreeNodeProductEvent) -> CategoryTreeNodeProductEvent,
): CategoryTreeNodeProductEvent = updateEvent(
    id = CATEGORY_TREE_NODE_PRODUCTS,
    storedKey = categoryTreeNodeToken to productToken,
    eventModifier = eventModifier,
)

fun ServiceEventFixture.deleteCategoryTreeNodesForProduct(
    productToken: Token<PRODUCT>,
) {
    val allEvents = getEvents(CATEGORY_TREE_NODE_PRODUCTS)
    val updateEvents = allEvents.filter { it.productToken == productToken }
        .map { it.copy(deleted = true) }
    for (event in updateEvents) {
        updateProductCategoryTreeNodeLink(
            categoryTreeNodeToken = event.categoryTreeNodeToken,
            productToken = event.productToken,
        ) { updateEvent ->
            updateEvent.copy(deleted = true)
        }
    }
}
