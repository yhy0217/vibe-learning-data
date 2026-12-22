package com.faire.misk.sessions

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class MiskSessionDataProvider @Inject constructor(
    private val sessionData: ActionScopedOptional<SessionDataAndAuthenticationToken>,
) : SessionDataProvider {
    override fun getOrThrow(): SessionData {
        return get() ?: throw IllegalStateException("Attempted to get null session")
    }

    override fun get(): SessionData? {
        return sessionData.getIfInScope()?.sessionData
    }
}
