package com.faire.misk.web

import com.faire.core.session.SessionDataProvider
import com.faire.settings.SettingOverrideEdgeCachePolicy
import com.faire.webserver.CacheControlGate
import com.faire.webserver.CacheControlHeader
import com.faire.webserver.ExtraHttpHeaders
import com.faire.webserver.toCacheControlValue
import com.google.common.net.HttpHeaders
import com.google.inject.Injector
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import misk.web.Response
import okhttp3.CacheControl
import kotlin.reflect.full.findAnnotation

/**
 * Misk implementation for CacheControlResponseFilterFactory, which adds cache-control headers
 * to responses when endpoints are annotated with @CacheControlHeader.
 *
 * This is equivalent to the Jersey-based CacheControlResponseFilterFactory used in the backend monolith,
 * but designed for Misk services.
 */
internal class CacheControlInterceptor private constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val settingOverrideEdgeCachePolicy: SettingOverrideEdgeCachePolicy,
    private val cacheControlValue: String,
    private val edgeCacheOnly: Boolean,
    private val gate: CacheControlGate,
) : ApplicationInterceptor {
    override fun intercept(chain: Chain): Any {
        val result = chain.proceed(chain.args)

        val shouldBypassEdgeCache = settingOverrideEdgeCachePolicy.shouldBypassEdgeCache()

        // Do not cache client/server errors.
        val statusCode = when (result) {
            is Response<*> -> result.statusCode
            else -> chain.httpCall.statusCode
        }
        if (statusCode >= 400 && !shouldBypassEdgeCache) {
            return result
        }

        if (!gate.isEnabled()) {
            return result
        }

        if (shouldBypassEdgeCache) {
            val noStore = CacheControl.Builder().noStore().build().toString()
            chain.httpCall.setResponseHeader(HttpHeaders.CACHE_CONTROL, noStore)
            chain.httpCall.setResponseHeader(ExtraHttpHeaders.CLOUDFLARE_CDN_CACHE_CONTROL, noStore)
            return result
        }

        val userSession by lazy { sessionDataProvider.get() }
        val skipEdgeCache = userSession?.let { it.isEmployee || it.isImpersonatingOrDelegating } ?: false
        val setEdgeCacheHeaders = edgeCacheOnly && !skipEdgeCache

        val headerName = if (setEdgeCacheHeaders) {
            // cache this response in Cloudflare
            // https://developers.cloudflare.com/cache/about/cdn-cache-control/
            ExtraHttpHeaders.CLOUDFLARE_CDN_CACHE_CONTROL
        } else {
            HttpHeaders.CACHE_CONTROL
        }

        chain.httpCall.setResponseHeader(headerName, cacheControlValue)
        return result
    }

    /**
     * Factory for the above class
     */
    @Singleton
    internal class Factory @Inject constructor(
        private val sessionDataProvider: SessionDataProvider,
        private val settingOverrideEdgeCachePolicy: SettingOverrideEdgeCachePolicy,
        private val injector: Injector,
    ) : ApplicationInterceptor.Factory {
        override fun create(action: Action): ApplicationInterceptor? {
            val cacheControlAnnotation = action.function.findAnnotation<CacheControlHeader>()
                ?: action.functionAsJavaMethod?.declaringClass?.getAnnotation(CacheControlHeader::class.java)

            return cacheControlAnnotation?.let {
                    annotation ->
                CacheControlInterceptor(
                    sessionDataProvider,
                    settingOverrideEdgeCachePolicy,
                    annotation.toCacheControlValue(),
                    annotation.edgeCacheOnly,
                    annotation.gate.objectInstance ?: injector.getInstance(annotation.gate.java),
                )
            }
        }
    }
}
