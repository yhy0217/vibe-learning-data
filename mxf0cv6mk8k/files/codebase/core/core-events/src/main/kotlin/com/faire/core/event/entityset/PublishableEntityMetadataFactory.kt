package com.faire.core.event.entityset

import com.faire.common.Token
import com.faire.core.event.MigratingId
import com.faire.persistence.DbEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializablePrimaryKeyToken
import java.lang.reflect.Modifier

internal object PublishableEntityMetadataFactory {
    fun forEntityClass(entityClass: Class<out DbEntity>, tableName: String): PublishableEntityMetadata {
        return PublishableEntityMetadata(
            tableName = tableName,
            getMigratingIdValue = getMigratingIdProperty(entityClass),
        )
    }

    @Suppress("MustHaveTypedSessionWithDbEntity")
    private fun getMigratingIdProperty(clazz: Class<*>): (entity: DbEntity) -> SerializablePrimaryKey<*>? {
        val migratingIdField = clazz.declaredFields.singleOrNull {
            !Modifier.isStatic(it.modifiers) && it.isAnnotationPresent(MigratingId::class.java)
        } ?: return { null }
        migratingIdField.isAccessible = true

        val fieldType = migratingIdField.type
        when {
            SerializablePrimaryKey::class.java.isAssignableFrom(fieldType) -> {
                return { migratingIdField.get(it) as SerializablePrimaryKey<*>? }
            }
            Token::class.java.isAssignableFrom(fieldType) -> {
                return { entity: DbEntity ->
                    @Suppress("UNCHECKED_CAST")
                    SerializablePrimaryKeyToken<DbEntity, Any>(migratingIdField.get(entity) as Token<Any>)
                }
            }
            else -> {
                error(
                    "@MigratingId must annotate a SerializablePrimaryKey: " +
                        "${clazz.simpleName}.${migratingIdField.name} is ${fieldType.simpleName}",
                )
            }
        }
    }
}
