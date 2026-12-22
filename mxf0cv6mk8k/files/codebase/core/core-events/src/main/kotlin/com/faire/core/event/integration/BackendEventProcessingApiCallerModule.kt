package com.faire.core.event.integration

import com.faire.core.env.ContainerType
import com.faire.core.http.BackendCallingRetrofitBuilder
import com.faire.core.http.FaireApiConfig
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Singleton
import retrofit2.create

class BackendEventProcessingApiCallerModule(private val faireApiConfig: FaireApiConfig) : KAbstractModule() {
    @Singleton
    @Provides
    internal fun eventProcessingServiceApi(
        backendCallingRetrofitBuilder: BackendCallingRetrofitBuilder,
    ): EventProcessingServiceApi = backendCallingRetrofitBuilder
        .build(
            // Most services are configured with 5s limits, which is fine for user traffic.
            // But this is called by backfila, so it can be longer.
            faireApiConfig.copy(
                read_timeout_seconds = 30,
                write_timeout_seconds = 30,
            ),
            targetContainerType = ContainerType.WORKER,
        )
        .create()
}
