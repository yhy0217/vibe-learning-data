package com.faire.core.jobqueue

import com.faire.core.inject.ActionScoper
import com.faire.core.inject.seedMapEntry
import com.faire.core.session.RequestInformation
import com.faire.webserver.url_mapping.UrlBinding
import com.google.inject.Key
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.Optional
import javax.servlet.http.HttpServletRequest

@Singleton
class JobHandlerScopedRunner @Inject internal constructor(
    private val seedMapFilters: Set<@JvmSuppressWildcards SeedMapFilter>,
    private val actionScoper: ActionScoper,
) {
    fun <J : MqJob, R> runWithContextSeed(
        job: J,
        handler: JobHandler<J>,
        contextSpecificActionScopeSeed: Map<Key<*>, Any> = mapOf(),
        contextSpecificRequestScopeSeed: Map<Key<*>, Any> = mapOf(),
        block: () -> R,
    ): R {
        val unfilteredSeedMap = handler.generateSeedMap(job)
        val filteredSeedMap = filterSeedMap(unfilteredSeedMap) + contextSpecificRequestScopeSeed

        // TODO(Jeff) - Figure out a nicer way to provide the base ActionScope seed
        val actionScopeSeed = mapOf(
            seedMapEntry(Optional.empty<RequestInformation>()),
            seedMapEntry(Optional.empty<UrlBinding>()),
            seedMapEntry(Optional.empty<HttpServletRequest>()),
        ) + contextSpecificActionScopeSeed

        return actionScoper.with(actionScopeSeed + filteredSeedMap) {
            block()
        }
    }

    private fun filterSeedMap(seedMap: Map<Key<*>, Any>): Map<Key<*>, Any> {
        var filteredSeedMap = seedMap
        for (filter in seedMapFilters) {
            filteredSeedMap = filter.filter(filteredSeedMap)
        }
        return filteredSeedMap
    }
}
