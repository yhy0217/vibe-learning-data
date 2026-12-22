package com.faire.misk.web

import com.faire.core.session.UserSession
import com.faire.webserver.CacheControlHeader
import com.faire.webserver.EntityTagCacheControlHeader
import com.faire.webserver.StaticContentNoCacheResolver
import com.google.common.net.HttpHeaders
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.ApplicationInterceptor
import misk.Chain
import misk.web.Response
import kotlin.reflect.full.findAnnotation

internal object StaticContentNoCacheInterceptor : ApplicationInterceptor {
    override fun intercept(chain: Chain): Any {
        val result = chain.proceed(chain.args)

        val returnedHeaders = (result as? Response<*>)?.headers
        val decodedLastPathSegment = chain.httpCall.url.pathSegments.last()
        val shouldAddNoCache = StaticContentNoCacheResolver.shouldAddNoCache(decodedLastPathSegment) { name ->
            returnedHeaders?.get(name) ?: chain.httpCall.responseHeaders[name]
        }
        if (shouldAddNoCache) {
            chain.httpCall.setResponseHeader(HttpHeaders.CACHE_CONTROL, StaticContentNoCacheResolver.NO_CACHE)
        }
        return result
    }

    @Singleton
    internal class Factory @Inject constructor() : ApplicationInterceptor.Factory {
        override fun create(action: Action): ApplicationInterceptor? {
            val declaringClass = action.functionAsJavaMethod?.declaringClass
            val applies = StaticContentNoCacheResolver.appliesToEndpoint(
                pathTemplate = action.pathPattern(),
                userSession = action.function.findAnnotation<UserSession>(),
                cacheControlHeader = action.function.findAnnotation<CacheControlHeader>()
                    ?: declaringClass?.getAnnotation(CacheControlHeader::class.java),
                entityTagCacheControlHeader = action.function.findAnnotation<EntityTagCacheControlHeader>()
                    ?: declaringClass?.getAnnotation(EntityTagCacheControlHeader::class.java),
            )
            return if (applies) StaticContentNoCacheInterceptor else null
        }
    }
}
