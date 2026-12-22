package com.faire.catalogs.products.search.listeners.service

import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.flatMapToSet
import java.util.concurrent.ConcurrentHashMap
import javax.persistence.Embedded
import kotlin.reflect.KClass
import kotlin.reflect.KProperty1
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.hasAnnotation
import kotlin.reflect.full.memberProperties
import kotlin.reflect.jvm.javaField

/**
 * Resolves the [UpdateScope]s that a Hibernate entity's changed property names map to, via the
 * [RecomputeBrandProductSearchIndexOnUpdate] annotation declared on the entity's properties.
 *
 * A property with no annotation that is itself `@Embedded` defers to the same-named property on the embedded
 * type, so an annotation declared on a nested composite is still honored.
 */
internal object BrandProductSearchIndexUpdateScopeResolver {
    // Singleton used on a hot Hibernate write path. Use CHM + getOrPut (not computeIfAbsent): compute recurses
    // for @Embedded fields and must not run under a bin lock.
    private val classAndFieldNameToScopes = ConcurrentHashMap<Pair<KClass<*>, String>, Set<UpdateScope>>()

    fun resolveChangedScopes(entityClass: KClass<*>, changedPropertyNames: Collection<String>): Set<UpdateScope> =
        changedPropertyNames.flatMapToSet { scopesFor(entityClass, it) }

    private fun scopesFor(klass: KClass<*>, fieldName: String): Set<UpdateScope> =
        classAndFieldNameToScopes.getOrPut(klass to fieldName) { compute(klass, fieldName) }

    private fun compute(klass: KClass<*>, fieldName: String): Set<UpdateScope> {
        val property = klass.memberProperties.singleOrNull { it.name == fieldName } ?: return setOf()
        val updateScopes = property.getAnnotationScopes()
        if (updateScopes != null) return updateScopes
        if (property.hasEmbeddedAnnotation()) return compute(property.returnType.classifier as KClass<*>, fieldName)
        return setOf()
    }
}

private fun KProperty1<out Any, *>.getAnnotationScopes(): Set<UpdateScope>? {
    return findAnnotation<RecomputeBrandProductSearchIndexOnUpdate>()?.updateScopes?.toSet()
}

private fun KProperty1<out Any, *>.hasEmbeddedAnnotation(): Boolean {
    return javaField?.isAnnotationPresent(Embedded::class.java) == true || hasAnnotation<Embedded>()
}
