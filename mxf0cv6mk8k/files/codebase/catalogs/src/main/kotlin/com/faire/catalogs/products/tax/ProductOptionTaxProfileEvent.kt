package com.faire.catalogs.products.tax

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent

/**
 * Replication event to for the join table between a product option and a tax profile.
 */
@EventStreamName("product-option-tax-profiles")
data class ProductOptionTaxProfileEvent(
    val productOptionToken: Token<PRODUCT_OPTION>,
    // SHA-256 hash of reduced rates. Decode to ByteArray with `HashCode.fromString(reducedRatesSha256Hash).asBytes()`
    // null indicates that there previously existed a tax profile for this option but it has been unlinked.
    val reducedRatesSha256Hash: String?,
    override val version: Long,
    val brandToken: Token<BRAND>,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = productOptionToken.id
}
