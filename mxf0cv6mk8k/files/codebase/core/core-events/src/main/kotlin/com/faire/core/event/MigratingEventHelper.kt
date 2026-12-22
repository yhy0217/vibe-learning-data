package com.faire.core.event

import com.faire.core.env.ServiceName
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.full.findParameterByName
import kotlin.reflect.full.instanceParameter
import kotlin.reflect.full.memberFunctions

@Singleton
class MigratingEventHelper @Inject internal constructor(
    private val serviceName: ServiceName,
) {

    // Store the copy methods for different event types for quicker access to save reflection lookups on the classes.
    private val eventCopyMethodAndParams = ConcurrentHashMap<KClass<*>, CopyMethodAndParams>()

    /**
     *  If and only if the event is a MigratingEvent, return a copy with the emittingService set to the current service.
     */
    fun <E : Event> copyWithEmittingService(event: E): E {
        // if the event is not a MigratingEvent, there's nothing to augment
        if (event !is MigratingEvent || event.emittingService != null) {
            return event
        }

        // All Events are data classes, but kotlin doesn't know that, so the compiler forbids directly calling event.copy().
        // Therefore, we use reflection to get the copy function we know must exist.
        // Similarly, because the event is a MigratingEvent, we know it must have a field called emittingService.
        val copyFnAndParam = eventCopyMethodAndParams.getOrPut(event::class) {
            val fn = event::class.memberFunctions.single { it.name == "copy" }
            CopyMethodAndParams(
                fn,
                fn.findParameterByName(MigratingEvent::emittingService.name)!!,
            )
        }

        @Suppress("UNCHECKED_CAST")
        val copyFn = copyFnAndParam.copyMethod as KFunction<E>
        val emittingServiceParameter = copyFnAndParam.emittingServiceParam

        val updatedEvent = copyFn.callBy(
            buildMap {
                put(copyFn.instanceParameter!!, event)
                put(emittingServiceParameter, serviceName)
            },
        )
        return updatedEvent
    }

    private data class CopyMethodAndParams constructor(
        val copyMethod: KFunction<*>,
        val emittingServiceParam: KParameter,
    )
}
