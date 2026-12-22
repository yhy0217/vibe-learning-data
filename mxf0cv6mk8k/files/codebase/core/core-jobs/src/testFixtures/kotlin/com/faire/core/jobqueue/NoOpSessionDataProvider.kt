package com.faire.core.jobqueue

import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import jakarta.inject.Inject

/**
 * No-op implementation of SessionDataProvider for tests that don't need session data.
 */
class NoOpSessionDataProvider @Inject constructor() : SessionDataProvider {
    override fun get(): SessionData? = null

    override fun getOrThrow(): SessionData {
        throw IllegalStateException("No session data available in test context")
    }
}
