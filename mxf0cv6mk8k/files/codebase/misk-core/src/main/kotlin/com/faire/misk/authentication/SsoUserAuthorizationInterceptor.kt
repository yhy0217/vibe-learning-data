package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.RequiredCapabilities
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.AuthzUtility
import com.faire.core.session.SessionDataProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.web.HttpCall
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import kotlin.reflect.full.findAnnotation

private val logger = Logger.getLogger(ProductArea.AUTH)

/**
 * Authorization interceptor for SSO-protected endpoints. Handles both group-based validation
 * (via [SsoUserAccess.allowedGroups]) and capability-based checking (via [RequiredCapabilities]).
 *
 * Group validation is the legacy path; capability checking is the preferred forward direction.
 */
internal class SsoUserAuthorizationInterceptor private constructor(
    private val ssoUserAccess: SsoUserAccess,
    private val requiredCapabilities: RequiredCapabilities?,
    private val actionScopedHttpCall: ActionScoped<HttpCall>,
    private val sessionDataProvider: SessionDataProvider?,
    private val capabilitiesClient: CapabilitiesClient?,
    private val authzUtility: AuthzUtility,
    private val env: Env,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.SsoUserAccess))

        if (!ssoUserAccess.dontValidateGroups) {
            val httpCall = actionScopedHttpCall.get()
            val allowedGroupSet = ssoUserAccess.allowedGroups.toSet()

            val groups = httpCall.requestHeaders["X-Forwarded-Groups"]?.split(",") ?: listOf()

            if (groups.intersect(allowedGroupSet).isEmpty()) {
                authzUtility.setAllowed(false)

                if (env.isTest) {
                    logger.warn("User did not meet required group membership")
                }

                throw ApiException.forbidden("User did not meet required group membership")
            }
        }

        if (requiredCapabilities != null) {
            checkNotNull(sessionDataProvider) {
                "SessionDataProvider not bound — install FaireMiskServiceModule or MiskSessionsModule " +
                    "alongside SsoAuthModule to use @RequiredCapabilities on SSO endpoints"
            }
            checkNotNull(capabilitiesClient) {
                "CapabilitiesClient not bound — install a capabilities module alongside SsoAuthModule " +
                    "to use @RequiredCapabilities on SSO endpoints"
            }

            authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.Capabilities))
            authzUtility.addChecksCapabilities(requiredCapabilities.requiredCapabilities.map { it.name })

            val sessionData = sessionDataProvider.get()
            if (sessionData?.userToken == null) {
                authzUtility.setAllowed(false)
                throw ApiException.forbidden("SSO session not available for capability check")
            }

            val result = capabilitiesClient.hasCapabilities(
                userToken = sessionData.userToken!!,
                accountUserToken = null,
                capabilitiesRequired = requiredCapabilities.requiredCapabilities.toSet(),
            )
            result.throwIfForbiddenOrUnauthorized()
        }

        authzUtility.setAllowed(true)
        chain.proceed(chain.httpCall)
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val actionScopedHttpCall: ActionScoped<HttpCall>,
        private val authzUtility: AuthzUtility,
        private val env: Env,
    ) : NetworkInterceptor.Factory {
        // Optional: only required when an endpoint uses @RequiredCapabilities. Apps that install
        // SsoAuthModule without FaireMiskServiceModule/MiskSessionsModule (e.g. backfila) won't
        // have these bound, and must not fail at injector creation for endpoints that don't need them.
        @com.google.inject.Inject(optional = true)
        private var sessionDataProvider: SessionDataProvider? = null

        @com.google.inject.Inject(optional = true)
        private var capabilitiesClient: CapabilitiesClient? = null

        override fun create(action: Action): NetworkInterceptor? {
            val ssoUserAccess = action.function.findAnnotation<SsoUserAccess>() ?: return null
            val requiredCapabilities = action.function.findAnnotation<RequiredCapabilities>()
            return SsoUserAuthorizationInterceptor(
                ssoUserAccess = ssoUserAccess,
                requiredCapabilities = requiredCapabilities,
                actionScopedHttpCall = actionScopedHttpCall,
                sessionDataProvider = sessionDataProvider,
                capabilitiesClient = capabilitiesClient,
                authzUtility = authzUtility,
                env = env,
            )
        }
    }
}
