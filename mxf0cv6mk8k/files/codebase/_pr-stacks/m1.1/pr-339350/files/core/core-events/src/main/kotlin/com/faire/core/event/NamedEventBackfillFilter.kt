package com.faire.core.event

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.concurrentMapOf
import com.faire.common.toSnakeCase
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.SerializablePrimaryKeyToken
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.squareup.wire.Message
import javax.persistence.Column
import javax.persistence.Id
import kotlin.reflect.KClass
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.memberProperties
import kotlin.reflect.jvm.javaField

/**
 * Derived primary key metadata for a [NamedEventBackfillFilter]'s entity class.
 */
data class NamedEventBackfillPrimaryKey(
    val hibernateName: String,
    val columnName: String,
)

/**
 * Contract for source-service-registered Yawn filters used by named entity event backfills.
 */
interface NamedEventBackfillFilter<E : DbEntity, Pkey : Any, M : Message<M, *>> {
    val name: String
    val entityClass: KClass<E>
    val parametersClass: KClass<M>
    val batchSize: Long get() = 50
    val numThreads: Int get() = 5
    val extraSleepMs: Long? get() = null
    val primaryKey: NamedEventBackfillPrimaryKey
        get() = NamedEventBackfillPrimaryKeyResolver.resolve(entityClass)

    fun buildCriteria(session: ReadSession, params: M): EntityYawnQueryBuilder<E, *>

    fun loadBatch(session: ReadSession, keys: List<Pkey>): List<E> {
        return NamedEventBackfillDefaultBatchLoader.loadBatch(
            session = session,
            entityClass = entityClass,
            primaryKey = primaryKey,
            keys = keys,
        )
    }
}

/**
 * Resolves the Hibernate property name and SQL column name for a [NamedEventBackfillFilter]'s entity class.
 */
object NamedEventBackfillPrimaryKeyResolver {
    private const val EXPOSED_ENTITY_PRIMARY_KEY_NAME = "token"

    private val primaryKeyCache = concurrentMapOf<KClass<out DbEntity>, NamedEventBackfillPrimaryKey>()
    private val idPropertyNamesCache = concurrentMapOf<KClass<out DbEntity>, Set<String>>()

    fun resolve(entityClass: KClass<out DbEntity>): NamedEventBackfillPrimaryKey {
        return primaryKeyCache.getOrPut(entityClass) { computePrimaryKey(entityClass) }
    }

    internal fun isHibernateIdProperty(
        entityClass: KClass<out DbEntity>,
        propertyName: String,
    ): Boolean {
        return propertyName in getIdPropertyNames(entityClass)
    }

    private fun computePrimaryKey(entityClass: KClass<out DbEntity>): NamedEventBackfillPrimaryKey {
        if (DbExposedEntity::class.java.isAssignableFrom(entityClass.java)) {
            val columnName = resolveColumnName(entityClass, EXPOSED_ENTITY_PRIMARY_KEY_NAME)
                ?: EXPOSED_ENTITY_PRIMARY_KEY_NAME
            return NamedEventBackfillPrimaryKey(
                hibernateName = EXPOSED_ENTITY_PRIMARY_KEY_NAME,
                columnName = columnName,
            )
        }

        val idProperties = getIdPropertyNames(entityClass)
        require(idProperties.isNotEmpty()) {
            "No @Id primary key found for ${entityClass.qualifiedName}"
        }
        require(idProperties.size == 1) {
            "Expected a single @Id primary key for ${entityClass.qualifiedName}, found: ${idProperties.joinToString()}"
        }

        val hibernateName = idProperties.single()
        val columnName = resolveColumnName(entityClass, hibernateName) ?: hibernateName.toSnakeCase()
        return NamedEventBackfillPrimaryKey(
            hibernateName = hibernateName,
            columnName = columnName,
        )
    }

    private fun getIdPropertyNames(entityClass: KClass<out DbEntity>): Set<String> {
        return idPropertyNamesCache.getOrPut(entityClass) { findIdPropertyNames(entityClass) }
    }

    private fun findIdPropertyNames(entityClass: KClass<out DbEntity>): Set<String> {
        val names = linkedSetOf<String>()

        classHierarchy(entityClass.java).forEach { clazz ->
            clazz.declaredFields
                .filter { it.isAnnotationPresent(Id::class.java) }
                .forEach { names.add(it.name) }
        }

        entityClass.memberProperties
            .filter { property ->
                property.findAnnotation<Id>() != null ||
                    property.getter.findAnnotation<Id>() != null ||
                    property.javaField?.isAnnotationPresent(Id::class.java) == true
            }
            .forEach { names.add(it.name) }

        return names.toSet()
    }

    private fun resolveColumnName(
        entityClass: KClass<out DbEntity>,
        propertyName: String,
    ): String? {
        classHierarchy(entityClass.java).forEach { clazz ->
            val field = clazz.declaredFields.firstOrNull { it.name == propertyName }
            val columnName = field?.getAnnotation(Column::class.java)?.name?.takeIf { it.isNotBlank() }
            if (columnName != null) {
                return columnName
            }
        }

        val property = entityClass.memberProperties.firstOrNull { it.name == propertyName }
        val annotation = property?.findAnnotation<Column>()
            ?: property?.getter?.findAnnotation<Column>()
            ?: property?.javaField?.getAnnotation(Column::class.java)
        return annotation?.name?.takeIf { it.isNotBlank() }
    }

    private fun classHierarchy(clazz: Class<*>): Sequence<Class<*>> {
        return generateSequence(clazz) { it.superclass }
    }
}

internal object NamedEventBackfillDefaultBatchLoader {
    fun <E : DbEntity, Pkey : Any> loadBatch(
        session: ReadSession,
        entityClass: KClass<E>,
        primaryKey: NamedEventBackfillPrimaryKey,
        keys: List<Pkey>,
    ): List<E> {
        if (keys.isEmpty()) return listOf()

        if (NamedEventBackfillPrimaryKeyResolver.isHibernateIdProperty(entityClass, primaryKey.hibernateName)) {
            val serializableKeys = keys.map { key -> toSerializablePrimaryKey<E>(entityClass, key) }
            return session.get(entityClass.java, serializableKeys)
        }

        if (DbExposedEntity::class.java.isAssignableFrom(entityClass.java) && keys.all { it is Token<*> }) {
            return loadExposedByTokens(session, entityClass, keys)
        }

        error(
            "Default loadBatch cannot load ${entityClass.qualifiedName} by non-@Id property '${primaryKey.hibernateName}'",
        )
    }

    private fun <E : DbEntity> toSerializablePrimaryKey(
        entityClass: KClass<E>,
        key: Any,
    ): SerializablePrimaryKey<E> {
        return when (key) {
            is Token<*> -> SerializablePrimaryKeyToken(key)
            is SerializablePrimaryKey<*> -> key as SerializablePrimaryKey<E>
            else -> error("Unsupported primary key type ${key::class.qualifiedName} for ${entityClass.qualifiedName}")
        }
    }

    private fun <E : DbEntity, Pkey : Any> loadExposedByTokens(
        session: ReadSession,
        entityClass: KClass<E>,
        keys: List<Pkey>,
    ): List<E> {
        val exposedClass = entityClass.java as Class<DbExposedEntity<TokenType>>
        val tokens = keys.map { it as Token<TokenType> }
        return session.getByTokens(exposedClass, tokens) as List<E>
    }
}
