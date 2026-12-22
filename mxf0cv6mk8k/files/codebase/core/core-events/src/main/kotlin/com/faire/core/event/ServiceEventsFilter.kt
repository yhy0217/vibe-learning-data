package com.faire.core.event

import com.faire.core.env.ServiceName
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ServiceEventsFilter @Inject constructor(
    private val serviceName: ServiceName,
) : EventFilter {
    override fun shouldPublish(event: Event): Boolean {
        // If the event is not a service event, we know we can publish it as it does not apply to this filter.
        if (event !is ServiceEvent) return true

        // We publish the event if and only if the `owningServiceName` matches the current service name.
        return event.owningServiceName == serviceName.serviceName
    }
}
