package com.faire.core.event.e2e

import com.faire.common.toJodaDuration
import com.faire.core.env.ConfigVars
import com.faire.core.event.PostEventsRequest
import com.faire.core.http.BackendCallingRetrofitBuilder
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provides
import jakarta.inject.Inject
import jakarta.inject.Singleton
import retrofit2.create
import java.time.Duration

/** Installs a real [InternalE2EEventsClient] that talks to the monolith internal API. */
object RealInternalE2EEventsClientModule : KAbstractModule() {
    override fun configure() {
        bind<InternalE2EEventsClient>().to<RealInternalE2EEventsClient>()
    }

    @Singleton
    @Provides
    internal fun provideE2EEventsApi(
        backendCallingRetrofitBuilder: BackendCallingRetrofitBuilder,
        configVars: ConfigVars,
    ): E2EEventsApi {
        val timeoutMillis = configVars.getLong(E2EEventBusConfigKey.E2E_EVENT_BUS_BACKEND_TIMEOUT_MILLIS)
        return backendCallingRetrofitBuilder.build(
            timeout = Duration.ofMillis(timeoutMillis).toJodaDuration(),
            skipLocaleHeaders = true,
        ).create()
    }
}

@Singleton
internal class RealInternalE2EEventsClient @Inject internal constructor(
    private val e2eEventsApi: E2EEventsApi,
) : InternalE2EEventsClient {
    override fun postEvents(request: PostEventsRequest) {
        val response = e2eEventsApi.postEvents(request).execute()
        if (!response.isSuccessful) {
            throw Exception(
                "Failed to post ${request.eventStreamName} events to backend: " +
                    "${response.code()} ${response.errorBody()?.string()}",
            )
        }
    }
}
