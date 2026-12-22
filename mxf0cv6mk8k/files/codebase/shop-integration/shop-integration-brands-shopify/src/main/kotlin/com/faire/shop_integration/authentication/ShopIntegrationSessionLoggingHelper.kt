package com.faire.shop_integration.authentication

import com.faire.brand.valuesegments.BrandHvhpDiagnosticTagResolver
import com.faire.brand.valuesegments.BrandHvhpFlagProvider
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.filterNotNullValues
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.LoggingMdc
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.shop_integration.faire.brand.BrandLinkDefaultUserTokenQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Helper service to add standardized session data to logs for shop-integration endpoints.
 * This ensures JWT-authenticated endpoints have the same session data in logs as traditional
 * session-authenticated endpoints.
 */
@Singleton
internal class ShopIntegrationSessionLoggingHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val tracer: Tracer,
    private val brandHvhpFlagProvider: BrandHvhpFlagProvider,
) {
    /**
     * Adds comprehensive session data to the logging context for brand-scoped JWT endpoints.
     * This mimics the behavior of UserSessionsLoggingContextInterceptor for traditional sessions.
     */
    fun addBrandSessionLoggingContext(
        brandToken: Token<BRAND>,
        brandLinkId: Id<DbBrandLink>?,
    ) {
        val userToken = brandLinkId?.let { linkId ->
            transactor.callReplicaReadOnly { session ->
                BrandLinkDefaultUserTokenQueries.findDefaultUserToken(session, linkId)?.userToken
            }
        }

        val sessionContext = createBrandSessionContext(
            brandToken = brandToken,
            userToken = userToken,
        )

        addSessionContextToLogging(sessionContext)
    }

    private fun addSessionContextToLogging(sessionContext: Map<String, String>) {
        // Add to tracing span
        val span = tracer.activeSpan()
        if (span != null) {
            for ((k, v) in sessionContext) {
                span.setTag(k, v)
            }
        }

        // Add to logging MDC
        LoggingMdc.patchLoggingContext(sessionContext)
    }

    private fun createBrandSessionContext(
        brandToken: Token<BRAND>,
        userToken: Token<USER>?,
    ): Map<String, String> {
        return mapOf(
            // Core session data - mimicking UserSessionsLoggingContextInterceptor
            LogMetadataKeys.SESSION_AUTH_TYPE to "ShopifyJwtAuthentication",
            LogMetadataKeys.SESSION_USER_TYPE to "USER", // Session type for user sessions (not role-based)
            LogMetadataKeys.SESSION_BRAND_TOKEN to brandToken.id,
            LogMetadataKeys.SESSION_BRAND_IS_HVHP to BrandHvhpDiagnosticTagResolver.tagValue(brandHvhpFlagProvider, brandToken),
            LogMetadataKeys.SESSION_USER_TOKEN to userToken?.id,
            LogMetadataKeys.SESSION_IS_EMPLOYEE to "false", // JWT users are not employees
            LogMetadataKeys.SESSION_IS_ADMIN to "false", // JWT users are not admins

            // Shop integration specific context (already added by BrandLinkScoping)
            // These will be merged with existing context:
            // - SESSION_BRAND_TOKEN (will be overwritten with same value)
            // - BRAND_LINK_TOKEN
            // - POS_LINK_TOKEN
            // - POS_TYPE
        ).filterNotNullValues()
    }
}
