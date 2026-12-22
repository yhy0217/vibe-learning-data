package com.faire.core.event

import com.faire.core.gson.GsonAdapterWarmTarget
import jakarta.inject.Inject
import java.lang.reflect.Type

internal class EventPayloadWarmTarget @Inject constructor(
    private val allEventConsumers: AllEventConsumers,
) : GsonAdapterWarmTarget {
    override fun types(): Sequence<Type> = allEventConsumers.eventPayloadTypesSequence()
}
