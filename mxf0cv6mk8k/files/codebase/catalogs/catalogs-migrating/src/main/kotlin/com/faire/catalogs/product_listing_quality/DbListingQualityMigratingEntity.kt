package com.faire.catalogs.product_listing_quality

import com.faire.persistence.DbEntity

/**
 * Defines a listing quality entity that is migrating the source of truth from monolith to catalogs service.
 *
 * But some child entities are not replicated, and are synced via their parent events. These ones can be marked with
 * this interface.
 */
@OnlyForListingQualityMigration
interface DbListingQualityMigratingEntity : DbEntity
