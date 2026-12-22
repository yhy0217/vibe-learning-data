package com.faire.misk.authentication

import com.faire.api.ApiException
import com.faire.capabilities.CapabilitiesClient
import com.faire.capabilities.CapabilityShadowEvaluator
import com.faire.capabilities.RequiredCapabilities
import com.faire.core.env.Env
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.withLabelsFrom
import com.faire.core.session.AuthzUtility
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.core.session.UserType
import com.faire.misk.authentication.metrics.AuthUserSessionAccessDeniedMetric
import com.faire.misk.authentication.metrics.AuthUserSessionAccessGrantedMetric
import com.faire.misk.authentication.metrics.AuthUserSessionAccessLabelScope.Labels
import com.faire.proto.data.UserRole
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import misk.web.PathPattern
import org.jetbrains.annotations.VisibleForTesting
import kotlin.reflect.full.findAnnotation

private val logger = Logger.getLogger(ProductArea.AUTH)

/**
 * Checks the user session's roles and capabilities to determine if the user is authorized to access the given endpoint.
 *
 * All changes should be made in sync with the [UserSessionAuthorizerFilterFactory].
 */
internal class UserSessionAuthorizationInterceptor private constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val capabilitiesClient: CapabilitiesClient,
    private val userSession: UserSession,
    private val requiredCapabilities: RequiredCapabilities?,
    private val productArea: ProductArea,
    private val actionScopedPathPattern: ActionScopedOptional<PathPattern>,
    private val authzUtility: AuthzUtility,
    private val env: Env,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        val sessionData = sessionDataProvider.get()
        val pathTemplate = actionScopedPathPattern.getOrThrow().pattern

        val userType = if (sessionData?.isEmployee == true) UserType.EMPLOYEE else UserType.NON_EMPLOYEE

        authzUtility.setAllowPublic(userSession.allowPublic)
        authzUtility.setAllowAnyRole(userSession.allowAnyRole)

        if (userSession.allowPublic) {
            authzUtility.setAllowed(true)
            authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.PublicAccess))
            AuthUserSessionAccessGrantedMetric
                .withLabelsFrom(productArea)
                .increment(
                    Labels.API withValue pathTemplate,
                    Labels.AUTHORIZED_WITH withValue AccessCheckType.PUBLIC_ACCESS,
                    Labels.USER_TYPE withValue userType,
                )
        } else {
            if (sessionData == null) {
                val nullRequiredCapability = requiredCapabilities == null
                val allAllowedRole = userSession.allowedRoles.none { it != UserRole.ALL }
                if (!userSession.optional || !nullRequiredCapability || !allAllowedRole) {
                    logger.info("Denying access for session-less call to $pathTemplate")
                    throw ApiException.unauthorized()
                }
            }
            val capabilityResult = if (requiredCapabilities != null && sessionData != null) {
                capabilitiesStatus(requiredCapabilities, sessionData, capabilitiesClient)
            } else {
                CapabilitiesClient.CapabilityResponse(
                    capabilityResult = CapabilitiesClient.CapabilityResult.NO_ACCESS_TO_CAPABILITIES,
                    missingCapabilities = listOf(),
                    wouldDenyCapabilities = false,
                )
            }

            authzUtility.setWouldDenyCapabilities(capabilityResult.wouldDenyCapabilities ?: false)
            authzUtility.addChecksCapabilities(requiredCapabilities?.requiredCapabilities?.map { it.name } ?: listOf())

            when (capabilityResult.capabilityResult) {
                CapabilitiesClient.CapabilityResult.DENIED_CAPABILITIES -> {
                    authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.Capabilities))
                    authzUtility.setAllowed(false)
                    authzUtility.addMissingCapabilities(capabilityResult.missingCapabilities)
                    val shadowDirection = CapabilityShadowEvaluator.recordMismatchIfAny(
                        sessionData = sessionData!!,
                        env = env,
                        requiredCapabilities = requiredCapabilities,
                        liveGranted = false,
                        pathTemplate = pathTemplate,
                    )
                    AuthUserSessionAccessDeniedMetric
                        .withLabelsFrom(productArea)
                        .increment(
                            Labels.API withValue pathTemplate,
                            Labels.AUTHORIZED_WITH withValue AccessCheckType.CAPABILITIES,
                            Labels.USER_TYPE withValue userType,
                            Labels.SHADOW_DIRECTION withValue shadowDirection,
                        )
                    if (env.isTest) {
                        logger.warn("User did not meet required group membership")
                    }
                    logger.localInfo { "capability check returned false for ${sessionData.userToken} for path $pathTemplate" }
                    throw ApiException.forbidden("Missing capabilities: ${capabilityResult.missingCapabilities}")
                }

                CapabilitiesClient.CapabilityResult.HAS_CAPABILITIES -> {
                    authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.Capabilities))
                    authzUtility.setAllowed(true)
                    val shadowDirection = CapabilityShadowEvaluator.recordMismatchIfAny(
                        sessionData = sessionData!!,
                        env = env,
                        requiredCapabilities = requiredCapabilities,
                        liveGranted = true,
                        pathTemplate = pathTemplate,
                    )
                    AuthUserSessionAccessGrantedMetric
                        .withLabelsFrom(productArea)
                        .increment(
                            Labels.API withValue pathTemplate,
                            Labels.AUTHORIZED_WITH withValue AccessCheckType.CAPABILITIES,
                            Labels.USER_TYPE withValue userType,
                            Labels.SHADOW_DIRECTION withValue shadowDirection,
                        )
                }

                CapabilitiesClient.CapabilityResult.NO_ACCESS_TO_CAPABILITIES -> {
                    val shouldAllow = shouldAllowAccessByUserRole(
                        userSession,
                        sessionData,
                    )
                    if (!shouldAllow) {
                        authzUtility.setAllowed(false)
                        AuthUserSessionAccessDeniedMetric
                            .withLabelsFrom(productArea)
                            .increment(
                                Labels.API withValue pathTemplate,
                                Labels.AUTHORIZED_WITH withValue AccessCheckType.USER_ROLE,
                                Labels.USER_TYPE withValue userType,
                            )
                        if (env.isTest) {
                            logger.warn("User did not meet required group membership")
                        }
                        logger.info("Denying access for ${sessionData?.userToken} to $pathTemplate")
                        throw ApiException.unauthorized()
                    } else {
                        authzUtility.setAllowed(true)
                    }

                    AuthUserSessionAccessGrantedMetric
                        .withLabelsFrom(productArea)
                        .increment(
                            Labels.API withValue pathTemplate,
                            Labels.AUTHORIZED_WITH withValue AccessCheckType.USER_ROLE,
                            Labels.USER_TYPE withValue userType,
                        )
                }
            }
        }

        chain.proceed(chain.httpCall)
    }

    // TODO(mgersh): combine with UserSessionAuthorizerFilterFactory
    private fun shouldAllowAccessByUserRole(
        userSession: UserSession,
        userSessionData: SessionData?,
    ): Boolean {
        authzUtility.addChecksRoles(userSession.allowedRoles.map { it.name })

        val allowedRoles = userSession.allowedRoles.toSet()

        // Everyone is allowed
        // Note that UserRole.ALL allows any access, including unauthenticated users.
        if (allowedRoles.contains(UserRole.ALL)) {
            authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.UserRoles))
            return true
        }

        if (userSession.allowAnyRole && userSessionData?.isLoggedIn == true) {
            authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.UserRoles))
            return true
        }

        val userRoles = userSessionData?.userRoles ?: setOf()

        // The user roles contains at least one of the allowed roles. Grant access
        if (allowedRoles.intersect(userRoles).isNotEmpty()) {
            authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.UserRoles))
            return true
        }

        // Impersonating admin is allowed
        if (userSessionData?.isImpersonating == true && userSession.allowsWhileImpersonating) {
            authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.ImpersonateAdmin))
            return true
        }

        authzUtility.addMissingRoles(allowedRoles.map { it.name })
        authzUtility.addPerformedBy(listOf(AuthzUtility.AuthzPerformedBy.UserRoles))
        return false
    }

    @VisibleForTesting
    fun capabilitiesStatus(
        requiredCapabilities: RequiredCapabilities?,
        sessionData: SessionData,
        capabilitiesClient: CapabilitiesClient,
    ): CapabilitiesClient.CapabilityResponse {
        if (sessionData.userToken == null) {
            return CapabilitiesClient.CapabilityResponse(
                capabilityResult = CapabilitiesClient.CapabilityResult.NO_ACCESS_TO_CAPABILITIES,
                missingCapabilities = listOf(),
                wouldDenyCapabilities = true,
            )
        }

        return capabilitiesClient.hasCapabilities(
            userToken = sessionData.userToken!!,
            accountUserToken = sessionData.accountUserToken,
            capabilitiesRequired = requiredCapabilities!!.requiredCapabilities.toSet(),
        )
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val sessionDataProvider: SessionDataProvider,
        private val capabilitiesClient: CapabilitiesClient,
        private val actionScopedPathPattern: ActionScopedOptional<PathPattern>,
        private val authzUtility: AuthzUtility,
        private val env: Env,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor? {
            val userSession = action.function.findAnnotation<UserSession>() ?: return null
            val requiredCapabilities = action.function.findAnnotation<RequiredCapabilities>()
            val productArea = action.function.findAnnotation<TagProductArea>()
                ?: action.functionAsJavaMethod?.declaringClass?.getAnnotation(TagProductArea::class.java)
            return UserSessionAuthorizationInterceptor(
                sessionDataProvider = sessionDataProvider,
                capabilitiesClient = capabilitiesClient,
                userSession = userSession,
                requiredCapabilities = requiredCapabilities,
                productArea = productArea?.area ?: ProductArea.AUTH,
                actionScopedPathPattern = actionScopedPathPattern,
                authzUtility = authzUtility,
                env = env,
            )
        }
    }

    companion object {
        enum class AccessCheckType {
            CAPABILITIES,
            USER_ROLE,
            PUBLIC_ACCESS,
        }
    }
}
