package com.faire.catalogs.bulk_products

import com.faire.core.event.DbMigratingReplicatedEntity
import com.faire.core.event.PublishableEntity
import com.faire.core.event.VersionedEntityEvent

/**
 * Full replicated entity contract for bulk-products migration. Composes [BulkProductsMigratingSourceEntity]
 * (lightweight ownership/filtering shape) with the heavier persistence and event-conversion contracts.
 */
@OnlyForBulkProductsMigration
interface DbBulkProductsMigratingReplicatedEntity<E : VersionedEntityEvent> :
    DbMigratingReplicatedEntity<E>,
    PublishableEntity<E>,
    BulkProductsMigratingSourceEntity
