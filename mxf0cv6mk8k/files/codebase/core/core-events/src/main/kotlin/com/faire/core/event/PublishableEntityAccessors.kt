package com.faire.core.event

import com.faire.core.cache.WireAdapter
import com.faire.persistence.DbEntity
import com.faire.persistence.ServiceMigrationConfiguration

internal object PublishableEntityAccessors {
    fun versionOrNull(entity: Any): Long? {
        return when (entity) {
            is PublishableEntity<*> -> entity.version
            is CerGerPublishableEntity<*> -> entity.version
            else -> null
        }
    }

    fun getEventOrNull(entity: Any, wireAdapter: WireAdapter): Event? {
        return when (entity) {
            is PublishableEntity<*> -> entity.getEvent(wireAdapter)
            is CerGerPublishableEntity<*> -> entity.getEvent(wireAdapter)
            else -> null
        }
    }

    fun isPublishableContract(entityClass: Class<*>): Boolean {
        return PublishableEntity::class.java.isAssignableFrom(entityClass) ||
            CerGerPublishableEntity::class.java.isAssignableFrom(entityClass)
    }

    fun requireMigratingEntityIfCerGer(entityClass: Class<out DbEntity>) {
        if (!CerGerPublishableEntity::class.java.isAssignableFrom(entityClass)) {
            return
        }
        check(ServiceMigrationConfiguration.MigratingEntity::class.java.isAssignableFrom(entityClass)) {
            "CerGerPublishableEntity ${entityClass.name} must also implement " +
                "ServiceMigrationConfiguration.MigratingEntity"
        }
    }
}
