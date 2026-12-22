package com.faire.misk.common

import com.faire.core.event.CerGerPublishableEntity
import com.faire.persistence.DatabaseType
import com.faire.persistence.DbEntity

object CerGerTransactorRegistrationDetector {
    fun cerGerEntities(entities: Set<Class<out DbEntity>>): Set<Class<out DbEntity>> {
        return entities.filterTo(linkedSetOf()) { CerGerPublishableEntity::class.java.isAssignableFrom(it) }
    }

    fun detectMissingRegistrations(
        cerGerEntitiesByDatabaseType: Map<DatabaseType, Set<Class<out DbEntity>>>,
    ): List<String> {
        val databaseTypes = cerGerEntitiesByDatabaseType.keys.sorted()
        val cerGerEntities = cerGerEntitiesByDatabaseType.values
            .asSequence()
            .flatten()
            .distinct()
            .sortedBy { it.name }
            .toList()

        return cerGerEntities.mapNotNull { entityClass ->
            val registeredOn = databaseTypes.filter { entityClass in cerGerEntitiesByDatabaseType.getValue(it) }
            if (registeredOn.size == databaseTypes.size) {
                null
            } else {
                "${entityClass.name} is registered on $registeredOn but not on ${databaseTypes - registeredOn.toSet()}"
            }
        }
    }
}
