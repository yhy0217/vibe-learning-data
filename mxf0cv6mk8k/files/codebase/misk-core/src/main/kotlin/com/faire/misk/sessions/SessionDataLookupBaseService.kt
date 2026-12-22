package com.faire.misk.sessions

import com.faire.common.RedactedString
import com.faire.core.http.safeExecute
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.metrics.MetricsClient
import com.faire.session.CreateNewRequest
import com.faire.session.SessionsClient
import com.faire.session.UserSessionData
import com.faire.settings.Settings

/**
 * Abstract base for session data lookup services that create new sessions via the sessions gRPC client.
 * Shared helpers live on [SessionDataLookupCoreService].
 */
internal abstract class SessionDataLookupBaseService(
    val sessionsClient: SessionsClient,
    metricsClient: MetricsClient,
    settings: Settings,
    clock: Clock,
) : SessionDataLookupCoreService(metricsClient, settings, clock), SessionDataLookupService {

    /**
     * Creates a new session if no other (valid) one has been found.
     * Note that this will always make a (potentially inter-region) GRPC call.
     */
    override fun createNewSessionData(): SessionDataAndAuthenticationToken {
        val response = sessionsClient.CreateNew()
            .safeExecute(
                request = CreateNewRequest(
                    data_ = UserSessionData(
                        expires_at = loggedOutExpiresAt(),
                    ),
                ),
                defaultResponse = { _, th: Throwable ->
                    // Note, if we want to handle session service failure more elegantly we
                    //   could issue new logged out sessions here and accept them by default
                    throw th
                },
            )

        checkNotNull(response.data_) { "sessions CreateNew returned null session data" }
        checkNotNull(response.cookie_payload) { "session CreateNew returned null cookie payload" }

        return SessionDataAndAuthenticationToken(
            SessionData.fromUserSessionData(response.data_!!),
            RedactedString(response.cookie_payload!!),
        )
    }
}
