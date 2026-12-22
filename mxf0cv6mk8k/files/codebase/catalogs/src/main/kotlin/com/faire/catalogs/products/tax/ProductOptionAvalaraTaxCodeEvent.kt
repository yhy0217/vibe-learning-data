package com.faire.catalogs.products.tax

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent

@EventStreamName("product-option-avalara-tax-codes")
data class ProductOptionAvalaraTaxCodeEvent(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val avalaraTaxCode: String,
    val source: String,
    val batchId: String?,
    override val version: Long,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productOptionToken.id
}
