package com.faire.misk.logging

import com.faire.brand.valuesegments.BrandHvhpDiagnosticTagResolver.tagValue
import com.faire.brand.valuesegments.BrandHvhpFlagProvider
import com.faire.common.filterNotNullValues
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.LoggingMdc
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.web.NetworkChain
import misk.web.NetworkInterceptor
import kotlin.reflect.full.findAnnotation

/**
 * Add sessions information into logs and trace.
 */
internal class UserSessionsLoggingContextInterceptor private constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val tracer: Tracer,
    private val brandHvhpFlagProvider: BrandHvhpFlagProvider,
) : NetworkInterceptor {
    override fun intercept(chain: NetworkChain) {
        val userSessionData = try {
            sessionDataProvider.get()
        } catch (_: Exception) {
            null
        }

        if (userSessionData != null) {
            val sessionContext = sessionContext(userSessionData)

            val span = tracer.activeSpan()
            if (span != null) {
                for ((k, v) in sessionContext) {
                    span.setTag(k, v)
                }
            }

            LoggingMdc.patchLoggingContext(sessionContext)
        }

        chain.proceed(chain.httpCall)
    }

    private fun sessionContext(sessionData: SessionData): Map<String, String> {
        return mapOf(
            LogMetadataKeys.SESSION_TOKEN to sessionData.userSessionToken.id,
            LogMetadataKeys.SESSION_WRITE_MODE to sessionData.writeMode.name,
            LogMetadataKeys.SESSION_AUTH_TYPE to sessionData::class.simpleName,
            LogMetadataKeys.SESSION_AUTH_VERSION to sessionData.version?.toString(),
            LogMetadataKeys.SESSION_USER_TYPE to sessionData.type.name,
            LogMetadataKeys.SESSION_USER_TOKEN to sessionData.userTokenString,
            LogMetadataKeys.SESSION_BRAND_TOKEN to sessionData.brandTokenString,
            LogMetadataKeys.SESSION_BRAND_IS_HVHP to tagValue(brandHvhpFlagProvider, sessionData.brandToken),
            LogMetadataKeys.SESSION_RETAILER_TOKEN to sessionData.retailerTokenString,
            LogMetadataKeys.SESSION_IS_EMPLOYEE to sessionData.isEmployee.toString(),
            LogMetadataKeys.SESSION_IS_ADMIN to sessionData.userRoles.contains(UserRole.ADMIN).toString(),
            LogMetadataKeys.SESSION_USER_LOGGED_IN to sessionData.isLoggedIn.toString(),
            LogMetadataKeys.SESSION_CREATED_AT to sessionData.createdAt?.toString(),
            LogMetadataKeys.SESSION_IMPERSONATOR_TOKEN to sessionData.impersonatorTokenString,
            LogMetadataKeys.SESSION_SERVICE_ACCOUNT_NAME to sessionData.serviceAccountName,
        ).filterNotNullValues()
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val sessionDataProvider: SessionDataProvider,
        private val tracer: Tracer,
        private val brandHvhpFlagProvider: BrandHvhpFlagProvider,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): UserSessionsLoggingContextInterceptor? {
            if (action.function.findAnnotation<UserSession>() == null) {
                return null
            }

            return UserSessionsLoggingContextInterceptor(
                sessionDataProvider,
                tracer,
                brandHvhpFlagProvider,
            )
        }
    }
}
