package com.faire.catalogs.events

import com.faire.catalogs.bulk_products.BulkProductsMigratingSourceEntity
import com.faire.catalogs.bulk_products.BulkProductsServiceSourceChecker
import com.faire.core.event.PrePublishEventFilter
import com.faire.core.event.PrePublishEventFilterPriority
import com.faire.core.event.PrePublishEventFilterPriority.Priority
import com.faire.core.event.PrePublishEventFilterSubject
import com.faire.core.event.allowPublishWhenSubjectIs
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides a filter for bulk products migrating entities to avoid publishing events if the entity is known to not be
 * the source of truth.
 */
@Singleton
@PrePublishEventFilterPriority(Priority.HIGH)
class BulkProductsMigratingPublishableEntityPrePublishEventFilter @Inject internal constructor(
    private val bulkProductsServiceSourceChecker: BulkProductsServiceSourceChecker,
) : PrePublishEventFilter {

    override fun allowPublish(entity: PrePublishEventFilterSubject): Boolean =
        entity.allowPublishWhenSubjectIs<BulkProductsMigratingSourceEntity> {
            bulkProductsServiceSourceChecker.isSourceForBrand(it.brandToken)
        }
}
