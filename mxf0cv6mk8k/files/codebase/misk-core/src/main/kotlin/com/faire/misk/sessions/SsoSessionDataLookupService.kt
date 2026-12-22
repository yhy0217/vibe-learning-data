package com.faire.misk.sessions

import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.misk.authentication.SsoSessionData
import com.faire.misk.authentication.SsoUserAuthenticator
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.util.UUID

private val logger = Logger.getLogger(ProductArea.AUTH)

/**
 * [SessionDataLookupService] for SSO-authenticated tools apps. Reads identity from the
 * email/user and groups headers forwarded by oauth2-proxy.
 */
@Singleton
internal class SsoSessionDataLookupService @Inject constructor(
    private val actionScopedRequestInformation: ActionScopedOptional<RequestInformation>,
) : SessionDataLookupService {

    override fun getExistingSessionData(
        sessionAccessTokenList: String?,
        cookieValue: String?,
        account: String?,
        logWhenNoSessionProvided: Boolean,
        recordKidMetric: Boolean,
    ): SessionDataAndAuthenticationToken? {
        val requestInfo = actionScopedRequestInformation.getIfInScope() ?: return null

        val email = requestInfo.getHeader(SsoUserAuthenticator.EMAIL_HEADER)
            ?: requestInfo.getHeader(SsoUserAuthenticator.USER_HEADER)

        if (email == null) {
            if (logWhenNoSessionProvided) {
                logger.info("No SSO identity found in request headers")
            }
            return null
        }

        val groups = requestInfo.getHeader(GROUPS_HEADER)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?.toSet()
            ?: setOf()

        val sessionData = SsoSessionData(
            sub = email,
            jti = UUID.randomUUID().toString(),
            groups = groups,
            email = email,
        )
        return SessionDataAndAuthenticationToken(sessionData, null)
    }

    override fun createNewSessionData(): SessionDataAndAuthenticationToken {
        return getExistingSessionData(
            sessionAccessTokenList = null,
            cookieValue = null,
            account = null,
            logWhenNoSessionProvided = false,
        ) ?: SessionDataAndAuthenticationToken(
            SsoSessionData(
                sub = "anonymous",
                jti = UUID.randomUUID().toString(),
                groups = setOf(),
                email = "anonymous",
            ),
            null,
        )
    }

    companion object {
        const val GROUPS_HEADER = "X-Forwarded-Groups"
    }
}
