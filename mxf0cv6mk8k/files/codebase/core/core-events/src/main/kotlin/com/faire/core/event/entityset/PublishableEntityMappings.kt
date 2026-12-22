package com.faire.core.event.entityset

import com.faire.core.event.PublishableEntityAccessors
import com.faire.persistence.DbEntity
import com.faire.persistence.entityset.EntityMapping
import com.faire.persistence.entityset.entityClassMapping
import com.faire.persistence.entityset.tableNameToEntityClassMapping
import javax.persistence.Table
import kotlin.reflect.KClass
import kotlin.reflect.full.findAnnotation

// Framework to precompute entity mappings later used in the event publishing flow.

// Map entity table name to its entity class.
internal fun publishableTableNameMapping(): EntityMapping<String, Class<out DbEntity>> {
    return tableNameToEntityClassMapping(PublishableTablesKey) { entityClass ->
        PublishableEntityAccessors.isPublishableContract(entityClass)
    }
}

// Map entity to the table and migratingId
internal fun publishableMetadataMapping(): EntityMapping<KClass<out DbEntity>, PublishableEntityMetadata> {
    return entityClassMapping(
        key = PublishableMetadataKey,
        includes = { entityClass ->
            val included = PublishableEntityAccessors.isPublishableContract(entityClass)
            if (included) {
                PublishableEntityAccessors.requireMigratingEntityIfCerGer(entityClass)
            }
            included
        },
        valueOf = { entityClass ->
            val tableName = checkNotNull(entityClass.kotlin.findAnnotation<Table>()) {
                "Publishable entity ${entityClass.name} must have @Table"
            }.name
            PublishableEntityMetadataFactory.forEntityClass(entityClass, tableName)
        },
    )
}

// Create the mappings to register in production and in tests.
internal fun publishableEntityMappings(): Set<EntityMapping<*, *>> {
    return setOf(
        publishableTableNameMapping(),
        publishableMetadataMapping(),
    )
}
