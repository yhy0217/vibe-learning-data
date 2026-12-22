package com.faire.catalogs.categories

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent

/**
 * Event that represents a product being associated with a category tree node.
 */
@EventStreamName("category-tree-node-products")
data class CategoryTreeNodeProductEvent(
    val brandToken: Token<BRAND>,
    val productToken: Token<PRODUCT>,
    val categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
    val categoryTreeName: String,
    val categoryTreeNodePathIdentifier: String,
    val deleted: Boolean,
    override val version: Long,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
