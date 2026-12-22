package com.faire.core.event

import com.faire.core.http.S2sGrpcClientFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap

/**
 * Factory for creating [EventBackfillClient]s.
 */
@Singleton
internal class RealEventBackfillClientFactory @Inject constructor(
    private val s2sGrpcClientFactory: S2sGrpcClientFactory,
) : EventBackfillClientFactory {
    private val clientCache = ConcurrentHashMap<String, EventBackfillClient>()

    override fun createByName(serviceName: String): EventBackfillClient {
        // all misk faire_apps have a worker service which should be used for backfills
        val kubernetesService = if (serviceName.endsWith("-worker") || serviceName.endsWith("-web")) {
            serviceName
        } else {
            "$serviceName-worker"
        }
        return createByUrl("http://$kubernetesService")
    }

    override fun createByUrl(serviceUrl: String): EventBackfillClient {
        return clientCache.getOrPut(serviceUrl) {
            GrpcEventBackfillClient(s2sGrpcClientFactory.create(serviceUrl))
        }
    }
}
