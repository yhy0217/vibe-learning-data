package com.faire.core.event

import com.faire.common.filterNotNullValues
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.google.inject.TypeLiteral
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import kotlin.reflect.KClass
import kotlin.reflect.full.findAnnotation
import kotlin.reflect.full.functions
import kotlin.reflect.full.isSubclassOf
import kotlin.reflect.full.isSubtypeOf
import kotlin.reflect.full.starProjectedType
import kotlin.reflect.javaType
import kotlin.reflect.jvm.javaType

/**
 * Wrapper type to inject *all* event consumers.
 *
 * **Note:** This is injected within [AllEventConsumersModule].
 *
 * @see AllEventConsumersModule
 */
class AllEventConsumers internal constructor(
    private val all: Map<StreamName, EventStreamConsumerProviders>,
    private val eventConsumerConfigs: EventConsumerConfigs,
) : Map<StreamName, EventStreamConsumerProviders> by all {

    private val productAreaByConsumer: Map<KClass<out EventConsumer<Event>>, ProductArea>
    init {
        val singleProductAreas = singleEventConsumersTypesSequence()
            .associate { it.consumerType.kotlin to getProductAreaForSingle(it.consumerTypeLiteral) }
        val batchProductAreas = batchEventConsumersTypesSequence()
            .associate { it.consumerType.kotlin to getProductAreaForBatch(it.consumerTypeLiteral) }
        productAreaByConsumer = (singleProductAreas + batchProductAreas).filterNotNullValues()
    }

    // override to remove nullability
    override operator fun get(key: StreamName): EventStreamConsumerProviders {
        return all.getOrElse(key) { EventStreamConsumerProviders.empty(key, eventConsumerConfigs) }
    }

    fun getProductAreaForConsumer(klass: KClass<out EventConsumer<*>>): ProductArea {
        return productAreaByConsumer.getOrElse(klass) { ProductArea.EVENTS }
    }

    /**
     * Event and [EventWrapper] types deserialized by this service's consumers. Excludes [ProtoEvent] types, which use
     * the Wire deserialization path.
     */
    fun eventPayloadTypesSequence(): Sequence<Type> {
        return (singleEventConsumersTypesSequence() + batchEventConsumersTypesSequence())
            .map { it.consumerTypeLiteral.eventClass() }
            .filter { !ProtoEvent::class.java.isAssignableFrom(it) }
            .distinct()
            .flatMap { eventClass ->
                sequenceOf(eventClass as Type, eventClass.kotlin.eventWrapperType())
            }
    }

    private fun getProductAreaForBatch(consumerType: TypeLiteral<out BatchEventConsumer<*>>): ProductArea? {
        val consumerKlass = consumerType.rawType.kotlin
        val consumeBatchFunction = consumerKlass.functions.singleOrNull { function ->
            function.name == BatchEventConsumer<*>::consumeBatch.name
                && function.parameters.size == BatchEventConsumer<*>::consumeBatch.parameters.size
        }
        return consumeBatchFunction?.findAnnotation<TagProductArea>()?.area
            ?: consumerKlass.findAnnotation<TagProductArea>()?.area
            ?: consumerType.replicatedEntityType?.findAnnotation<TagProductArea>()?.area
    }

    private fun getProductAreaForSingle(consumerType: TypeLiteral<out SingleEventConsumer<*>>): ProductArea? {
        val consumerKlass = consumerType.rawType.kotlin
        val consumeFunction = consumerKlass.functions.singleOrNull { function ->
            function.name == SingleEventConsumer<*>::consume.name
                && function.parameters.size == SingleEventConsumer<*>::consume.parameters.size
        }

        return consumeFunction?.findAnnotation<TagProductArea>()?.area
            ?: consumerKlass.findAnnotation<TagProductArea>()?.area
            ?: consumerType.replicatedEntityType?.findAnnotation<TagProductArea>()?.area
    }
}

private fun AllEventConsumers.singleEventConsumersTypesSequence():
    Sequence<EventConsumerProvider<SingleEventConsumer<Event>>> {
    return values.asSequence()
        .flatMap { it.singleEventConsumerProviders.asSequence() }
}

private fun AllEventConsumers.batchEventConsumersTypesSequence():
    Sequence<EventConsumerProvider<BatchEventConsumer<Event>>> {
    return values.asSequence()
        .flatMap { it.batchEventConsumerProviders.asSequence() }
}

/**
 * Try to get the [DbEntity] type from the [TypeLiteral] of a [SingleEventConsumer] or [BatchEventConsumer] that is
 * a replicated entity consumer. Most of these are bound as just generic invocations, thus we need to do some reflection
 * arcane magic to extract that type.
 */
private val TypeLiteral<out EventConsumer<*>>.replicatedEntityType: KClass<out DbEntity>?
    get() {
        val klass = this.rawType.kotlin

        if (!klass.isSubclassOf(ReplicatedEntityEventConsumerContracts::class)) {
            return null
        }

        val isParameterizedType = rawType.typeParameters.isNotEmpty()
        val consumerParameterizedType: ParameterizedType
        if (!isParameterizedType) {
            val superType = klass.supertypes.first { kType ->
                kType.isSubtypeOf(ReplicatedEntityEventConsumerContracts::class.starProjectedType)
            }

            consumerParameterizedType = superType.javaType as ParameterizedType
        } else {
            consumerParameterizedType = this.type as ParameterizedType
        }

        val entityClazz = consumerParameterizedType.actualTypeArguments.first() as? Class<out DbEntity>
        return entityClazz?.kotlin
    }
