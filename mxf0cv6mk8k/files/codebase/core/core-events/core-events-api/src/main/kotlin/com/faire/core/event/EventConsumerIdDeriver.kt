package com.faire.core.event

import com.google.inject.TypeLiteral
import java.lang.reflect.ParameterizedType
import kotlin.reflect.full.isSubclassOf

internal object EventConsumerIdDeriver {

    fun derive(typeLiteral: TypeLiteral<out EventConsumer<*>>): EventConsumerId? {
        val replicatedEntityName = typeLiteral.replicatedEntitySimpleName
        if (replicatedEntityName != null) {
            return EventConsumerId.deriveFromEntityType(replicatedEntityName)
        }
        return EventConsumerId.derive(typeLiteral.rawType)
    }

    // For consumers implementing ReplicatedEntityEventConsumerContracts<E>, uses Guice's
    // TypeLiteral to resolve the concrete entity class E through the generic type hierarchy
    // (which Java normally erases at runtime). Returns the entity's simpleName for ID derivation.
    // e.g. a consumer extending ReplicatedEntityEventConsumerContracts<DbBrandProduct>
    // yields "DbBrandProduct" → consumer ID "brand-product-repl".
    //
    // Note: rawType.typeParameters is intentionally NOT checked here. Concrete subclasses such as
    //   class FooConsumer : ReplicatedEntityEventConsumer<DbFoo, FooEvent>()
    // have no declared type parameters (rawType.typeParameters is empty), but getSupertype() still
    // resolves the bound type arguments via the class hierarchy metadata retained by the JVM.
    private val TypeLiteral<out EventConsumer<*>>.replicatedEntitySimpleName: String?
        get() {
            val klass = rawType.kotlin
            if (!klass.isSubclassOf(ReplicatedEntityEventConsumerContracts::class)) return null
            val contractsType = getSupertype(ReplicatedEntityEventConsumerContracts::class.java).type as? ParameterizedType
                ?: return null
            val entityClazz = contractsType.actualTypeArguments.firstOrNull() as? Class<*>
            return entityClazz?.simpleName
        }
}
