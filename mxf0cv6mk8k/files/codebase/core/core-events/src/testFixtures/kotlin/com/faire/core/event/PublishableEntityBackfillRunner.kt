package com.faire.core.event

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.core.event.PublishableEntityBackfillConstants.ALL_SERVICES_UNSAFE
import com.faire.persistence.DbExposedEntity
import jakarta.inject.Inject
import kotlin.reflect.KClass
import kotlin.reflect.full.isSubclassOf

/**
 * Test helper for running PublishableEntityBackfills in tests.
 *
 * @param targetServiceName The target service name. Use [ALL_SERVICES_UNSAFE] to publish to all
 * services (WARNING: can overwhelm downstream consumers in production).
 */
class PublishableEntityBackfillRunner @Inject internal constructor(
    private val backfila: Backfila,
) {
    fun runPublishableEntityBackfill(
        entityClass: KClass<out PublishableEntity<*>>,
        filter: String? = null,
        targetServiceName: String,
    ) {
        if (entityClass.isSubclassOf(DbExposedEntity::class)) {
            backfila.runBackfill<ExposedPublishableEntityBackfill, _>(
                params = ExposedPublishableEntityBackfillParameters(
                    entityClass = entityClass.qualifiedName!!,
                    entityFilter = filter,
                    targetServiceName = targetServiceName,
                ),
            )
        } else {
            backfila.runBackfill<PublishableEntityBackfill, _>(
                params = PublishableEntityBackfillParameters(
                    entityClass = entityClass.qualifiedName!!,
                    entityFilter = filter,
                    targetServiceName = targetServiceName,
                ),
            )
        }
    }
}
