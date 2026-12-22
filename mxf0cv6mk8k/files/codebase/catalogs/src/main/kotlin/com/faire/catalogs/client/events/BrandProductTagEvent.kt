package com.faire.catalogs.client.events

import com.faire.catalogs.client.events.CatalogsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.EventStreamName
import com.faire.core.event.ExposedEntityEvent
import com.faire.core.event.VersionedEntityEvent

/**
 * Represents a brand-facing tag that can be associated to a product
 *
 * Since each relation entry only contain a token and a boolean, it'd be about 16 bytes per entry.
 * This means we can sync up to 16,000 relations before hitting the message size limit.
 * As of Nov 2024, the maximum number of relations associated with a tag is 4,000, so scalability is not yet
 *  a concern for syncing relations this way.
 *
 * BrandProductTagRelationEvent cannot be published independently by their respective DB entities, because both of
 *  them uses a composite ID instead of an integer ID. For more reference, look into the test
 *  PublishableEntitiesUseIntegerIds and FD-216605, which has not been started as of Nov 2024.
 */
@EventStreamName("brand-product-tags")
data class BrandProductTagEvent(
    override val token: Token<BRAND_PRODUCT_TAG>,
    override val version: Long,
    val brandToken: Token<BRAND>,
    val name: String,
    val deleted: Boolean,
) : VersionedEntityEvent, ExposedEntityEvent<BRAND_PRODUCT_TAG>, CatalogsEvent {
    override fun shardingKey(): String = token.id

    /**
     * Used to sync DbBrandProductTagRelation between services, as the entities themselves
     * cannot be published independently due to having a composite ID
     */
    data class Relation(
        val productToken: Token<PRODUCT>,
        val deleted: Boolean,
    )
}
