package com.faire.misk.sessions

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.SessionData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScopedProvider
import java.util.Optional

@Singleton
internal class MiskOptionalSessionDataProvider @Inject constructor(
    private val sessionData: ActionScopedOptional<SessionDataAndAuthenticationToken>,
) : ActionScopedProvider<Optional<SessionData>> {
    override fun get(): Optional<SessionData> {
        return Optional.ofNullable(sessionData.getIfInScope()?.sessionData)
    }
}
