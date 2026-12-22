package com.faire.misk.sessions

import com.faire.common.RedactedString
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.AuthenticationTokenProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class MiskAuthenticationTokenProvider @Inject constructor(
    private val sessionData: ActionScopedOptional<SessionDataAndAuthenticationToken>,
) : AuthenticationTokenProvider {
    override fun getOrThrow(): RedactedString {
        return get() ?: throw IllegalStateException("Attempted to get null session")
    }

    override fun get(): RedactedString? {
        return sessionData.getIfInScope()?.authenticationToken
    }
}
