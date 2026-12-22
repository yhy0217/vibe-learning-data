package com.faire.core.event

import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class MigratingReplicatedEntityInheritanceConfigurationPrePublishEventFilter @Inject constructor() :
    PrePublishEventFilter {
    override fun allowPublish(entity: PrePublishEventFilterSubject): Boolean =
        entity.allowPublishWhenSubjectIs<DbReplicatedEntity<*>> { replicatedEntity ->
            if (replicatedEntity !is DbMigratingReplicatedEntity<*>) {
                error(
                    "DbPublishableEntities of type ${replicatedEntity::class.simpleName} must not inherit " +
                        "directly from DbReplicatedEntity. Instead, inherit from DbMigratingReplicatedEntity",
                )
            }

            true
        }
}
