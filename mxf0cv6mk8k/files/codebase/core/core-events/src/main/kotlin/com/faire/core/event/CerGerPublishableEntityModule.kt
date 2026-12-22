package com.faire.core.event

import com.faire.persistence.DbEntity
import com.faire.persistence.ServiceMigrationConfiguration
import com.google.inject.Module
import org.jetbrains.annotations.VisibleForTesting

@Suppress("FunctionName") // Acts as a class definition
fun <E> CerGerPublishableEntityModule(
    entity: Class<out E>,
): Module where
                E : CerGerPublishableEntity<GerCerVersionedEntityEvent>,
                E : DbEntity,
                E : ServiceMigrationConfiguration.MigratingEntity {
    return publishableEntityGuiceModule(
        PublishableEntityEventTypeResolver.resolve(
            entityClass = entity,
            publishableInterface = CerGerPublishableEntity::class.java,
            eventBound = GerCerVersionedEntityEvent::class.java,
        ),
    )
}

@Suppress("FunctionName") // Acts as a class definition
inline fun <reified E> CerGerPublishableEntityModule(): Module where
                                                                     E : CerGerPublishableEntity<GerCerVersionedEntityEvent>,
                                                                     E : DbEntity,
                                                                     E : ServiceMigrationConfiguration.MigratingEntity {
    return CerGerPublishableEntityModule(E::class.java)
}

@VisibleForTesting
internal fun getEventPublishedByCerGerEntity(
    entity: Class<out CerGerPublishableEntity<GerCerVersionedEntityEvent>>,
): Class<out GerCerVersionedEntityEvent> {
    return PublishableEntityEventTypeResolver.resolve(
        entityClass = entity,
        publishableInterface = CerGerPublishableEntity::class.java,
        eventBound = GerCerVersionedEntityEvent::class.java,
    )
}
