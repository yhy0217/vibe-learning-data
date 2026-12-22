package com.faire.misk.sessions

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.session.RequestInformation
import com.faire.misk.authentication.SsoUserAccess
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScopedProvider
import java.util.Optional
import kotlin.reflect.full.findAnnotation

/**
 * Action-scoped provider that populates [SessionDataAndAuthenticationToken] for SSO endpoints
 * (those annotated with [SsoUserAccess]). Analogous to
 * [ReadOnlyActionScopedSessionDataAndAuthenticationTokenProvider] but gated on [SsoUserAccess]
 * rather than `@UserSession`.
 */
@Singleton
internal class SsoActionScopedSessionDataProvider @Inject constructor(
    private val actionScopedAction: ActionScopedOptional<Action>,
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
    private val ssoSessionDataLookupService: SsoSessionDataLookupService,
) : ActionScopedProvider<Optional<SessionDataAndAuthenticationToken>> {

    override fun get(): Optional<SessionDataAndAuthenticationToken> {
        if (actionScopedRequestInformation.getIfInScope() == null) {
            return Optional.empty()
        }

        val action = actionScopedAction.getIfInScope() ?: return Optional.empty()
        action.function.findAnnotation<SsoUserAccess>() ?: return Optional.empty()

        val result = ssoSessionDataLookupService.getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = null,
            account = null,
            logWhenNoSessionProvided = false,
        )
        return Optional.ofNullable(result)
    }
}
