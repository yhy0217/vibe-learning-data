package com.faire.catalogs.prepack

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PREPACK_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent
import com.faire.proto.data.ProductCollection
import org.joda.time.DateTime

/**
 * Event is published when a PrePack is created or updated.
 */
@EventStreamName("product-collections")
data class ProductCollectionEvent(
    override val token: Token<PREPACK>,
    override val version: Long,
    val state: ProductCollection.State,
    @Deprecated("This field is redundant. All Product Collections are of type PREPACK.")
    val type: ProductCollection.Type = ProductCollection.Type.PREPACK,
    // Null if the collection is not a prepack
    val description: String?,
    // Empty if the collection is not a prepack. This holds active items of prepack.
    val prepackItems: List<Item>,

    // Empty if the collection is not a prepack. This holds inactive items of prepack.
    val inactivePrepackItems: List<Item>,

    val extraDataForCatalogSync: ExtraDataForCatalogSync? = null,
    val brandToken: Token<BRAND>,
    val createdAt: DateTime? = null,
    val updatedAt: DateTime? = null,
) : VersionedEntityEvent, ExposedEntityEvent<PREPACK>, CatalogsEvent {
    override fun shardingKey(): String = token.id

    /**
     * Item belonging to a PrePack.
     */
    data class Item(
        val token: Token<PREPACK_ITEM>,
        val productOptionToken: Token<PRODUCT_OPTION>,
        val productToken: Token<PRODUCT>,
        val quantity: Long,
    )

    /**
     * Extra data for catalogs for an Item belonging to a PrePack.
     */
    data class ItemForCatalogSync(
        val token: Token<PREPACK_ITEM>,
        val productOptionToken: Token<PRODUCT_OPTION>?,
        val productToken: Token<PRODUCT>?,
        @Deprecated("child collections no longer exist. Use ProductBasedCollections instead.")
        val childProductCollectionToken: Token<PREPACK>? = null,
        val quantity: Long,
        val ordering: Int?,
    )

    /**
     * Extra data for catalogs for a PrePack.
     */
    data class ExtraDataForCatalogSync(
        val hasPreorders: Boolean,
        val name: String? = null,
        val bundle: ProductCollection.CollectionBundle? = null,
        val ordering: Int? = null,
        val idempotenceToken: String? = null,
        val items: List<ItemForCatalogSync>? = null,
    )
}
