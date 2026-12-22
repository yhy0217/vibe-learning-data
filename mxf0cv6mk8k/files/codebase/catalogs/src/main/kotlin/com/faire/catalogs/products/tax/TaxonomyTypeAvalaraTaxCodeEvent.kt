package com.faire.catalogs.products.tax

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.event.EventStreamName
import com.faire.core.event.VersionedEntityEvent

@EventStreamName("taxonomy-type-avalara-tax-codes")
data class TaxonomyTypeAvalaraTaxCodeEvent(
    val taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    val avalaraTaxCode: String,
    val isRisky: Boolean,
    override val version: Long,
) : VersionedEntityEvent, CatalogsEvent {
    override fun shardingKey(): String = taxonomyTypeToken.id
}
