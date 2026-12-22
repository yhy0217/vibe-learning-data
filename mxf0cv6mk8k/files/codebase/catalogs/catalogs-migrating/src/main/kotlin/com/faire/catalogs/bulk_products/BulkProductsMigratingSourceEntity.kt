package com.faire.catalogs.bulk_products

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.PrePublishEventFilterSubject

/**
 * Lightweight entity shape used by pre-publish filters so they can evaluate filtering without depending on the
 * heavier replicated-entity persistence or event-conversion contracts.
 *
 * [DbBulkProductsMigratingReplicatedEntity] composes this with the full replicated entity API.
 */
@OnlyForBulkProductsMigration
interface BulkProductsMigratingSourceEntity : PrePublishEventFilterSubject {
    val brandToken: Token<BRAND>
}
