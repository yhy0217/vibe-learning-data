package com.faire.search.producers

import com.faire.common.RetailerToken
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.cache.serialization.serializers.ProtoSerializer
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.typeLiteral
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.core.session.RequestInformation
import com.faire.localization.LocaleAwareCacheKey
import com.faire.localization.LocaleKey
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.search.SearchQueryProcessingClient
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped
import java.time.Duration

private val CACHE_TTL: Duration = Duration.ofMinutes(30)

@Singleton
internal class ProcessQueryTextResponseCache @Inject constructor(
    redisOnlyCacheProvider: RedisOnlyCacheProvider,
    protoSerializerFactory: ProtoSerializer.Factory,
    private val searchClient: SearchQueryProcessingClient,
    private val retailerTokenProvider: ActionScopedOptional<RetailerToken>,
    private val requestInformationProvider: ActionScopedOptional<RequestInformation>,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) {
    private val cache = redisOnlyCacheProvider.getRedisCache<CacheKey, ProcessQueryTextResponse>(
        cacheName = "ProcessQueryTextResponseCache",
        expireMillis = CACHE_TTL.toMillis(),
        valueTypeLiteral = typeLiteral(),
        serializerFactory = protoSerializerFactory,
        productArea = ProductArea.SEARCH,
    )

    fun processQueryText(
        requestId: String,
        query: String,
        doQuerySpellCheck: Boolean?,
        referrerType: SearchRequestReferrerType?,
        inputType: SearchInputType?,
        skipQueryTranslation: Boolean = false,
        disableQueryRewrite: Boolean = false,
    ): ProcessQueryTextResponse {
        val fetch = {
            searchClient.processQueryText(
                requestId = requestId,
                query = query,
                doQuerySpellCheck = doQuerySpellCheck,
                referrerType = referrerType,
                inputType = inputType,
                skipQueryTranslation = skipQueryTranslation,
                disableQueryRewrite = disableQueryRewrite,
            )
        }
        val requestInformation = requestInformationProvider.getIfInScope()
        val retailerToken = retailerTokenProvider.getIfInScope()?.token
        if (requestInformation == null || requestInformation.isPerfDarkReads || retailerToken == null) {
            return fetch()
        }

        val key = CacheKey(
            query = query,
            doQuerySpellCheck = doQuerySpellCheck == true,
            skipQueryTranslation = skipQueryTranslation,
            disableQueryRewrite = disableQueryRewrite,
            retailerToken = retailerToken,
            localeKey = localeKeyProvider.get(),
        )
        val cached = cache.get(key).value
        if (cached != null) {
            return cached.copy(detectedInputType = inputType)
        }
        val response = fetch()
        cache.setAsync(key, response)
        return response
    }

    private data class CacheKey(
        val query: String,
        val doQuerySpellCheck: Boolean,
        val skipQueryTranslation: Boolean,
        val disableQueryRewrite: Boolean,
        val retailerToken: Token<RETAILER>,
        override val localeKey: LocaleKey,
    ) : LocaleAwareCacheKey
}
