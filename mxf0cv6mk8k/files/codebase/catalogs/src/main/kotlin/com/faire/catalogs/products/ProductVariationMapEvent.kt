package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent
import com.faire.localization.LocalizableStringIdentifier
import com.faire.proto.data.Image
import com.faire.proto.data.ProductVariationType

/**
 * Represents the current state of a product variation map.
 * This is sent each time the source of truth updates the map
 */
@EventStreamName("product-variation-maps")
data class ProductVariationMapEvent(
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    override val version: Long,
    val entries: List<Entry>,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String {
        return productToken.id
    }

    data class Entry(
        val name: String,
        val type: ProductVariationType,
        val values: List<Value>,
        val nameLocalizableStringId: LocalizableStringIdentifier? = null,
    )

    data class Value(
        val value: String,
        val orderIndex: Int,
        val images: List<Image> = listOf(),
        val valueLocalizableStringId: LocalizableStringIdentifier? = null,
    )
}
