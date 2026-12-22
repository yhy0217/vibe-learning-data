package com.faire.catalogs.bulk_products.endpoint

import com.faire.api.ApiException.Companion.tooManyRequests
import com.faire.api.ApiException.Companion.unauthorized
import com.faire.api.requireRequest
import com.faire.capabilities.CapabilitiesClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.proto.data.BulkProductImportRun
import com.faire.ratelimit.RateLimitConfiguration
import com.faire.ratelimit.RateLimiterFactory
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val INVALID_IMPORT_MODE_MESSAGE = "Import mode must be COMMIT or DRY_RUN"

internal object BrandBulkProductsPaths {
    const val PREFIX = "/api/catalogs/brand/{brand_token}/bulk-products"
}

@Singleton
internal class BrandBulkProductsRequestGuard @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val rateLimiterFactory: RateLimiterFactory,
    private val capabilitiesClient: CapabilitiesClient,
) {
    fun authorizeBrand(requestBrandToken: String): Token<BRAND> {
        val brandToken = requestBrandToken.toToken<BRAND>()
        val sessionData = sessionDataProvider.getOrThrow()
        if (!sessionData.isUserOf(brandToken) && !capabilitiesClient.isFaireWorker(sessionData)) {
            throw SessionData.sessionException()
        }
        return brandToken
    }

    fun sessionUserTokenOrNull(): Token<USER>? = sessionDataProvider.getOrThrow().userToken

    fun requireSessionUserToken(message: String? = null): Token<USER> {
        return sessionUserTokenOrNull() ?: throw message?.let { unauthorized(it) } ?: unauthorized()
    }

    fun requireRequisitionAllowed(hasRequisitionToken: Boolean) {
        requireRequest(!hasRequisitionToken || !sessionDataProvider.getOrThrow().isBrand) {
            "Brand users are not allowed to specify a brand catalog update requisition token"
        }
    }

    fun acquireDocumentAccess(brandToken: Token<BRAND>) {
        val rateLimiter = rateLimiterFactory.get(RateLimitConfiguration.BULK_UPLOADER_DOCUMENT_ACCESS_HOURLY)
        if (!rateLimiter.tryAcquire(brandToken)) throw tooManyRequests("Rate limit exceeded")
    }

    fun requireKnownImportMode(mode: BulkProductImportRun.Mode?) {
        requireRequest(mode != BulkProductImportRun.Mode.MODE_UNKNOWN) { INVALID_IMPORT_MODE_MESSAGE }
    }
}
