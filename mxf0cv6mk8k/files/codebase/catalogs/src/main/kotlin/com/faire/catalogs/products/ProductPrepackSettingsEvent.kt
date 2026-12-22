package com.faire.catalogs.products

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent

/**
 * Represents the creation or update of product prepack settings.
 */
@EventStreamName("product-prepack-settings")
data class ProductPrepackSettingsEvent(
    override val version: Long,
    val productToken: Token<PRODUCT>,
    val enableOpenSizingForUnpublishedPrePacks: Boolean,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productToken.id
}
