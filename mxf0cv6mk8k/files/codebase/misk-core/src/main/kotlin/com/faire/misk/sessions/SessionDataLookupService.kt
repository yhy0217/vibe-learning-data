package com.faire.misk.sessions

/**
 * Interface for looking up existing or creating new sessions.
 */
interface SessionDataLookupService {
    fun getExistingSessionData(
        sessionAccessTokenList: String?,
        cookieValue: String?,
        account: String?,
        logWhenNoSessionProvided: Boolean,
        recordKidMetric: Boolean = true,
    ): SessionDataAndAuthenticationToken?

    fun createNewSessionData(): SessionDataAndAuthenticationToken

    companion object {
        const val LOOKUP_TYPE_METRICS_TAG = "faire.session_data_lookup.type"

        const val TYPE_LABEL = "type"
        enum class SESSION_LOOKUP_TYPES {
            UNKNOWN,
            SESSION_COOKIE_OR_JWT,
            SESSION_TOKEN,
            JWT,
        }

        const val STATUS_LABEL = "status"
        enum class SESSION_LOOKUP_STATUS {
            SUCCESS,
            FAILURE,
            ERROR,
            MISSING,
        }
    }
}
