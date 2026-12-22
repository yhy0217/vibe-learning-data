package com.faire.misk.web

import com.faire.app.AppHeaders
import com.faire.core.session.SessionDataProvider
import com.faire.misk.web.EntityTagCacheControlSettings.DISABLE_ETAG_CACHE_CONTROL_INTERCEPTOR
import com.faire.misk.web.EntityTagCacheControlSettings.ENTITY_TAG_CACHE_CONTROL_MAX_AGE_SECONDS
import com.faire.settings.Settings
import com.faire.webserver.EntityTagCacheControlHeader
import com.faire.webserver.EntityTagUtils
import com.google.common.net.HttpHeaders
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import misk.web.Response
import okhttp3.CacheControl
import okhttp3.Headers
import java.util.concurrent.TimeUnit
import kotlin.reflect.full.findAnnotation

// Mirrors EntityTagHeaderFilterFactory.MOBILE_HOMEPAGE_MAX_AGE_SEC in the monolith: logged-in mobile-app
// homepage requests get a short TTL so layout changes propagate quickly.
private const val MOBILE_HOMEPAGE_MAX_AGE_SECONDS = 10

/**
 * Misk implementation of the Jersey-based `EntityTagHeaderFilterFactory` used in the backend monolith.
 *
 * For endpoints annotated with [EntityTagCacheControlHeader], on requests from a logged-in retailer, this:
 *  - generates an ETag fingerprint from the response body,
 *  - returns `304 Not Modified` (via [com.faire.api.NotModifiedException]) when the client's `If-None-Match`
 *    header matches the current ETag,
 *  - otherwise sets `ETag`, `Cache-Control` (max-age) and `Age` response headers.
 *
 * Logged-out requests are never cached, since annotated endpoints may return different content to anonymous
 * callers and there is no cache key that varies on login state.
 *
 * This is equivalent to the Jersey-based filter used in the backend monolith, but designed for Misk services.
 */
internal class EntityTagCacheControlInterceptor private constructor(
    private val entityTagUtils: EntityTagUtils,
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
) : ApplicationInterceptor {
    override fun intercept(chain: Chain): Any {
        val result = chain.proceed(chain.args)

        // Kill switch, evaluated per-request so the FSL override takes effect without a redeploy: when disabled,
        // skip ETag/Cache-Control handling entirely and return the response unmodified.
        if (settings.get(DISABLE_ETAG_CACHE_CONTROL_INTERCEPTOR)) {
            return result
        }

        // Don't cache logged out responses
        if (sessionDataProvider.get()?.retailerToken == null) {
            return result
        }

        // Do not add caching headers for client/server errors.
        val statusCode = when (result) {
            is Response<*> -> result.statusCode
            else -> chain.httpCall.statusCode
        }
        if (statusCode >= 400) {
            return result
        }

        val entity = when (result) {
            is Response<*> -> result.body
            else -> result
        } ?: return result

        val responseETag = entityTagUtils.findOverriddenETagStringFromResponse(entity)
            ?: entityTagUtils.generateETagFromEntity(entity)
        // The same object can be serialized as JSON or protobuf, and the bytes differ per representation, so the
        // ETag must too. Prefix it with the negotiated representation (and Vary on Accept below) so a client can't
        // validate a cached JSON body against a protobuf request and get a spurious 304. We emit and compare the
        // same value, so a client echoing it back via `If-None-Match` for the same representation still gets a 304.
        val responseETagValue = "\"${responseRepresentation(chain)}-$responseETag\""

        val ifNoneMatch = chain.httpCall.requestHeaders[HttpHeaders.IF_NONE_MATCH]
        if (ifNoneMatch != null) {
            entityTagUtils.validateETagCacheControlHeadersOrThrow(ifNoneMatch, responseETagValue)
        }

        val cacheControl = CacheControl.Builder()
            .maxAge(resolveMaxAgeSeconds(chain), TimeUnit.SECONDS)
            .build()
            .toString()
        chain.httpCall.setResponseHeader(HttpHeaders.CACHE_CONTROL, cacheControl)
        chain.httpCall.setResponseHeader(HttpHeaders.ETAG, responseETagValue)
        chain.httpCall.setResponseHeader(HttpHeaders.AGE, "0")
        // The response varies by representation; appended (not set) so an existing Vary (e.g. Accept-Encoding) stays.
        chain.httpCall.addResponseHeaders(Headers.headersOf(HttpHeaders.VARY, HttpHeaders.ACCEPT))

        return result
    }

    /**
     * Discriminates the negotiated response representation so JSON and protobuf get distinct ETags. Derived from
     * the request `Accept` header (the per-request signal available before marshalling); endpoints here negotiate
     * only JSON and protobuf.
     */
    private fun responseRepresentation(chain: Chain): String {
        val accept = chain.httpCall.requestHeaders[HttpHeaders.ACCEPT].orEmpty()
        return if (accept.contains("protobuf", ignoreCase = true)) "protobuf" else "json"
    }

    /**
     * Mirrors `EntityTagHeaderFilterFactory` in the monolith: logged-in mobile-app requests to the homepage /
     * page-layout get a short fixed TTL so layout changes propagate quickly; everything else uses the
     * configurable, environment-aware default (shorter in staging).
     */
    private fun resolveMaxAgeSeconds(chain: Chain): Int {
        return if (isMobileHomepageRequest(chain)) {
            MOBILE_HOMEPAGE_MAX_AGE_SECONDS
        } else {
            settings.get(ENTITY_TAG_CACHE_CONTROL_MAX_AGE_SECONDS)
        }
    }

    private fun isMobileHomepageRequest(chain: Chain): Boolean {
        val path = chain.httpCall.url.encodedPath
        if (!path.contains("layout/home") && !path.contains("page-layout")) return false

        val appOs = chain.httpCall.requestHeaders[AppHeaders.APP_OS]?.lowercase()
        return appOs in AppHeaders.MobileAppOS.appOsNames
    }

    /**
     * Factory for the above class
     */
    @Singleton
    internal class Factory @Inject constructor(
        private val entityTagUtils: EntityTagUtils,
        private val settings: Settings,
        private val sessionDataProvider: SessionDataProvider,
    ) : ApplicationInterceptor.Factory {
        override fun create(action: Action): ApplicationInterceptor? {
            val annotation = action.function.findAnnotation<EntityTagCacheControlHeader>()
                ?: action.functionAsJavaMethod?.declaringClass?.getAnnotation(EntityTagCacheControlHeader::class.java)

            return annotation?.let {
                EntityTagCacheControlInterceptor(entityTagUtils, settings, sessionDataProvider)
            }
        }
    }
}
