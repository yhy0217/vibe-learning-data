package com.faire.misk.sessions

import com.faire.core.session.SessionData
import com.faire.core.session.TestSessionDataProvider
import jakarta.inject.Inject
import misk.scope.ActionScopedProvider
import java.util.Optional

/**
 * A simple wrapper around [TestSessionDataProvider] to provide SessionData.
 *
 * This is completely different from the real [ActionScopedSessionDataProvider] in that it does not need a sessions
 * client.
 */
internal class TestActionScopedSessionDataProvider @Inject constructor(
    private val sessionDataProvider: TestSessionDataProvider,
) : ActionScopedProvider<Optional<SessionData>> {
    override fun get(): Optional<SessionData> {
        return Optional.ofNullable(sessionDataProvider.get())
    }
}
