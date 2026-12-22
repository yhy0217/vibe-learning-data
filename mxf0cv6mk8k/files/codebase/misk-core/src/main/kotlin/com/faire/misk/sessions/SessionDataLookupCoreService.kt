package com.faire.misk.sessions

import com.faire.core.session.SessionDurationConstants
import com.faire.core.session.SessionDurationConstants.getSessionDurationFromConfiguration
import com.faire.core.session.SessionSettings.USER_SESSION_DURATIONS
import com.faire.core.time.Clock
import com.faire.metrics.MetricsClient
import com.faire.metrics.SafeMetricLabel
import com.faire.misk.sessions.SessionDataLookupService.Companion.LOOKUP_TYPE_METRICS_TAG
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_STATUS
import com.faire.misk.sessions.SessionDataLookupService.Companion.SESSION_LOOKUP_TYPES
import com.faire.misk.sessions.SessionDataLookupService.Companion.STATUS_LABEL
import com.faire.misk.sessions.SessionDataLookupService.Companion.TYPE_LABEL
import com.faire.settings.Settings
import org.jetbrains.annotations.VisibleForTesting

/**
 * Shared helpers for [SessionDataLookupService] implementations that use metrics, settings, and clock
 * (for example session expiry configuration and lookup counters).
 */
abstract class SessionDataLookupCoreService(
    protected val metricsClient: MetricsClient,
    protected val settings: Settings,
    protected val clock: Clock,
) {
    @VisibleForTesting
    protected fun loggedOutExpiresAt(): Long? {
        val duration = getSessionDurationFromConfiguration(
            isMobileSession = false,
            userType = SessionDurationConstants.SessionDurationUserType.UNKNOWN,
            sessionConfiguration = settings.get(USER_SESSION_DURATIONS),
        )
        return if (duration != null) {
            clock.currentDateTime()
                .plusSeconds(duration)
                .plusHours(SessionDurationConstants.SESSION_EXPIRY_BUFFER_HOURS)
                .millis
        } else {
            null
        }
    }

    /**
     * Extracts the last non-blank token from a comma-separated list of session access tokens.
     */
    @VisibleForTesting
    protected fun extractLastToken(sessionAccessTokenList: String?): String? {
        return sessionAccessTokenList
            ?.split(",")
            ?.filterNot { it.isBlank() }
            ?.lastOrNull()
            ?.trim()
    }

    @VisibleForTesting
    protected fun logMetric(type: SESSION_LOOKUP_TYPES, status: SESSION_LOOKUP_STATUS) {
        metricsClient.incrementCounter(
            LOOKUP_TYPE_METRICS_TAG,
            listOf(
                SafeMetricLabel(TYPE_LABEL, type),
                SafeMetricLabel(STATUS_LABEL, status),
            ),
        )
    }
}
