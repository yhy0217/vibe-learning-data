package com.faire.core.event

import com.faire.core.env.Env
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Drops consumed events that were published by a different logical environment, so environments sharing an event stream
 * (prerelease and staging2) do not consume each other's events.
 *
 * Events without [EventWrapper.publisher_environment] are kept: historical records, external events, and events from a
 * service that has not been switched over yet do not carry the field.
 */
@Singleton
internal class PublisherEnvironmentDispatchFilter @Inject constructor(
    private val env: Env,
) {
    fun dispatchableInCurrentEnvironment(
        wrappers: Collection<EventWrapper<Event>>,
    ): List<EventWrapper<Event>> {
        if (!env.isPrerelease && !env.isStaging2Only) return wrappers.toList()

        return wrappers.filter { wrapper ->
            val publisherEnvironment = wrapper.publisher_environment
            publisherEnvironment == null || publisherEnvironment == env.name
        }
    }
}
