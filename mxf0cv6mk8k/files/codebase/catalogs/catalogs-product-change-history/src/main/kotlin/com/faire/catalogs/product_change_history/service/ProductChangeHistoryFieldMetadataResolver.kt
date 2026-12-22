package com.faire.catalogs.product_change_history.service

import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.proto.data.ProductFieldChange
import java.util.concurrent.ConcurrentHashMap
import javax.persistence.Column
import javax.persistence.Embedded
import kotlin.reflect.KClass
import kotlin.reflect.KProperty1
import kotlin.reflect.full.memberProperties
import kotlin.reflect.jvm.isAccessible
import kotlin.reflect.jvm.javaField

/**
 * Resolves, via reflection, whether an entity class and its properties are logged by
 * [ProductChangeHistoryLogHibernateListener], including fields nested inside an `@Embedded` class.
 * Results are cached per class/property since entity shapes don't change at runtime.
 */
internal object ProductChangeHistoryFieldMetadataResolver {
    private val annotatedEntityCache = ConcurrentHashMap<Class<*>, Boolean>()
    private val fieldMetadataCache = ConcurrentHashMap<String, FieldMetadata>()

    fun isProductChangeHistoryLoggedEntity(javaClass: Class<*>): Boolean {
        return annotatedEntityCache.getOrPut(javaClass) {
            javaClass.isAnnotationPresent(ProductChangeHistoryLoggedEntity::class.java)
        }
    }

    fun hasProductChangeHistoryLoggedFieldAnnotation(javaClass: Class<*>, propertyName: String): Boolean {
        val metadata = getFieldMetadata(javaClass, propertyName)
        return metadata.isDirectlyAnnotated || metadata.annotatedEmbeddedFields.isNotEmpty()
    }

    fun getFieldType(javaClass: Class<*>, propertyName: String): ProductFieldChange.FieldType {
        val metadata = getFieldMetadata(javaClass, propertyName)
        return metadata.fieldType!!
    }

    fun getFieldMetadata(javaClass: Class<*>, propertyName: String): FieldMetadata {
        val key = classPropertyQualifiedName(javaClass, propertyName)
        return fieldMetadataCache.getOrPut(key) {
            val kotlinClass = javaClass.kotlin
            val property = kotlinClass.memberProperties.firstOrNull { it.name == propertyName }
            val javaField = property?.javaField

            // Direct fields are filtered against Hibernate's own propertyNames list by the caller, so
            // transient (non-@Column) annotated fields never reach the listener even though they're
            // flagged here. Nested embedded fields have no such filtering from Hibernate, so @Column is
            // checked explicitly below.
            val directAnnotation = javaField?.getAnnotation(ProductChangeHistoryLoggedEntity.Field::class.java)
            val isDirectlyAnnotated = directAnnotation != null
            val fieldType = directAnnotation?.fieldType

            val embeddedFields = if (javaField?.isAnnotationPresent(Embedded::class.java) == true) {
                val embeddedType = javaField.type
                val embeddedKotlinClass = embeddedType.kotlin

                embeddedType.declaredFields.mapNotNull { field ->
                    if (!field.isAnnotationPresent(Column::class.java)) {
                        return@mapNotNull null
                    }

                    val nestedAnnotation = field.getAnnotation(ProductChangeHistoryLoggedEntity.Field::class.java)
                    if (nestedAnnotation != null) {
                        EmbeddedFieldMetadata(
                            nestedPropertyName = field.name,
                            fieldType = nestedAnnotation.fieldType,
                            propertyGetter = propertyGetter(embeddedKotlinClass, field.name),
                        )
                    } else {
                        null
                    }
                }
            } else {
                listOf()
            }

            FieldMetadata(
                isDirectlyAnnotated = isDirectlyAnnotated,
                fieldType = fieldType,
                annotatedEmbeddedFields = embeddedFields,
            )
        }
    }

    private fun propertyGetter(kotlinClass: KClass<*>, propertyName: String): KProperty1<Any, *> {
        val property = kotlinClass.members.single { it.name == propertyName } as KProperty1<Any, *>
        property.isAccessible = true
        return property
    }

    private fun classPropertyQualifiedName(javaClass: Class<*>, propertyName: String): String = "$javaClass.$propertyName"

    data class FieldMetadata(
        val isDirectlyAnnotated: Boolean,
        val fieldType: ProductFieldChange.FieldType?,
        val annotatedEmbeddedFields: List<EmbeddedFieldMetadata>,
    )

    data class EmbeddedFieldMetadata(
        val nestedPropertyName: String,
        val fieldType: ProductFieldChange.FieldType,
        val propertyGetter: KProperty1<Any, *>,
    )
}
