package com.faire.core.event

import com.faire.core.cache.WireAdapter
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Module
import java.lang.reflect.ParameterizedType

internal object PublishableEntityEventTypeResolver {
    fun <Evt : Event> resolve(
        entityClass: Class<*>,
        publishableInterface: Class<*>,
        eventBound: Class<Evt>,
    ): Class<out Evt> {
        val eventType = maybeFindEventTypeFromDirectInterface(entityClass, publishableInterface, eventBound)
            ?: maybeFindEventTypeFromGetEventMethod(entityClass, eventBound)

        // Technically, could also override getEvent in the class, but that's more effort and more
        // verbose than the suggestion to just directly implement the publishable interface.
        return checkNotNull(eventType) {
            "Unable to compute published event type for ${entityClass.name}." +
                " Directly implement ${publishableInterface.simpleName}<E>."
        }
    }

    /**
     * Try and get the event type from a direct implementation of [publishableInterface] and reading the generic parameter.
     */
    private fun <Evt : Event> maybeFindEventTypeFromDirectInterface(
        entityClass: Class<*>,
        publishableInterface: Class<*>,
        eventBound: Class<Evt>,
    ): Class<out Evt>? {
        val directImplementedInterface = entityClass.genericInterfaces.asSequence()
            .filterIsInstance<ParameterizedType>()
            .singleOrNull { it.rawType == publishableInterface }
        val typeArgument = directImplementedInterface?.actualTypeArguments?.single() as? Class<*>
        if (typeArgument == null || !eventBound.isAssignableFrom(typeArgument)) {
            return null
        }
        @Suppress("UNCHECKED_CAST")
        return typeArgument as Class<out Evt>
    }

    /**
     * Since [entityClass] implements a publishable interface with getEvent, try to find the event type by looking for
     * the overridden implementation of that method.
     */
    private fun <Evt : Event> maybeFindEventTypeFromGetEventMethod(
        entityClass: Class<*>,
        eventBound: Class<Evt>,
    ): Class<out Evt>? {
        val getEventMethod = entityClass.declaredMethods.asSequence()
            .filter { it.name == "getEvent" }
            .filter { it.parameterCount == 1 && WireAdapter::class.java.isAssignableFrom(it.parameters.single().type) }
            .singleOrNull {
                // Find the implementation that returns a concrete subclass of [eventBound]. Due to Java's inheritance,
                // bridge methods may return Event or the bound type itself; filter those out.
                eventBound.isAssignableFrom(it.returnType) &&
                    it.returnType != eventBound &&
                    it.returnType != Event::class.java
            }

        @Suppress("UNCHECKED_CAST")
        return getEventMethod?.returnType as? Class<out Evt>
    }
}

internal fun publishableEntityGuiceModule(eventClass: Class<out Event>): Module {
    return object : KAbstractModule() {
        override fun configure() {
            install(PublishableEntitiesModule)
            install(EventPublisherModule.create(eventClass))
        }
    }
}
