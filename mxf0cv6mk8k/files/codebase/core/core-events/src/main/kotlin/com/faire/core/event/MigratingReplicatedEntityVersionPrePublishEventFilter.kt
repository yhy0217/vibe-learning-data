package com.faire.core.event

import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * if we publish an event with version < sourceVersion, it will be ignored by downstream systems since they'll
 * compare the version on the event to their sourceVersion and discard it as older
 * This can happen during rollout of new services if they haven't handled these versions correctly.
 * [MakeMigratingPublishableEntityVersionGtSourceVersionBackfill] can help fix entities in this state
 */
@Singleton
internal class MigratingReplicatedEntityVersionPrePublishEventFilter @Inject constructor() :
    PrePublishEventFilter {
    override fun allowPublish(entity: PrePublishEventFilterSubject): Boolean =
        entity.allowPublishWhenSubjectIs<DbMigratingReplicatedEntity<*>> { migratingEntity ->
            if (migratingEntity is PublishableEntity<*> && migratingEntity.version < migratingEntity.sourceVersion) {
                error(
                    "Cannot publish ${migratingEntity::class.simpleName} with id: ${migratingEntity.id}." +
                        " Version: ${migratingEntity.version} is less than sourceVersion: ${migratingEntity.sourceVersion}.",
                )
            }

            true
        }
}
