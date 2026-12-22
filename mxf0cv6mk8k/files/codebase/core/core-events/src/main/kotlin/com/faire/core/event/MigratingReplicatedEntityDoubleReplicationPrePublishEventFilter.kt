package com.faire.core.event

import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class MigratingReplicatedEntityDoubleReplicationPrePublishEventFilter @Inject constructor() :
    PrePublishEventFilter {
    override fun allowPublish(entity: PrePublishEventFilterSubject): Boolean =
        entity.allowPublishWhenSubjectIs<DbMigratingReplicatedEntity<*>> { !it.wasReplicated }
}
