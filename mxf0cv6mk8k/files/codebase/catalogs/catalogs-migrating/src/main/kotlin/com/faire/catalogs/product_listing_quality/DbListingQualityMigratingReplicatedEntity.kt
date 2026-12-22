package com.faire.catalogs.product_listing_quality

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.event.PublishableEntity
import com.faire.core.event.VersionedEntityEvent
import com.faire.product_listing_quality.ProductListingQualityRecommendationCreationSource
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation

/**
 * Defines an entity that is migrating to `catalogs` service and is both a replicated and publishable entity.
 *
 * Implementing this interface is optional and it is used to reduce the number of unnecessary jobs enqueued when the
 * tables are updated on the service that is not the source of truth.
 */
@OnlyForListingQualityMigration
interface DbListingQualityMigratingReplicatedEntity<E : VersionedEntityEvent> :
    DbMigratingReplicatedEntity<E>, PublishableEntity<E>, DbListingQualityMigratingEntity {
    /**
     * Brand token for the brand this entity belongs to.
     * Needed to look up the source of truth for the entity in automations.
     */
    val brandToken: Token<BRAND>

    /**
     * The creation source for the recommendation (e.g., OFFLINE, REAL_TIME).
     * Needed to determine the source of truth for the entity.
     */
    val creationSource: ProductListingQualityRecommendationCreationSource

    /**
     * The type of recommendation (e.g., TITLE, DESCRIPTION, HERO_IMAGE_AUTO_CROP).
     * Needed to determine the source of truth for the entity.
     */
    val recommendationType: ProductListingQualityRecommendation.Type
}
