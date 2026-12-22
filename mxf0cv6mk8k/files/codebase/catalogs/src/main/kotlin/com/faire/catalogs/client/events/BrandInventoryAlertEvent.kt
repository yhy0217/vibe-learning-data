package com.faire.catalogs.client.events

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.joda.time.DateTime

@TagProductArea(ProductArea.INVENTORY)
@EventStreamName("brand-inventory-alerts")
data class BrandInventoryAlertEvent(
    val brandToken: Token<BRAND>,
    val digestToken: String,
    val products: List<Product>,
    val oldestStatusChangedAt: DateTime,
) : CatalogsEvent {
    override fun shardingKey(): String = brandToken.id

    data class Product(
        val productToken: Token<PRODUCT>,
        val productName: String,
        val status: Status,
    )

    enum class Status {
        OUT_OF_STOCK,
        LOW_STOCK,
    }
}
