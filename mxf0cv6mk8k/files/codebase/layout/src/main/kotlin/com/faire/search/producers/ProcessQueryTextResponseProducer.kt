package com.faire.search.producers

import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
internal class ProcessQueryTextResponseProducer @Inject constructor(
    private val processQueryTextResponseCache: ProcessQueryTextResponseCache,
) : Producer {
    @Produces
    fun produces(
        @Query query: String,
        @DoQuerySpellCheck doQuerySpellCheck: Boolean,
        @RequestId requestId: String,
        referrerType: SearchRequestReferrerType?,
        inputType: SearchInputType?,
        @SkipQueryTranslation skipQueryTranslation: Boolean,
        @ProvidedProcessQueryTextResponse providedProcessQueryTextResponse: ProcessQueryTextResponse?,
    ): ProcessQueryTextResponse {
        return providedProcessQueryTextResponse ?: processQueryTextResponseCache.processQueryText(
            query = query,
            requestId = requestId,
            doQuerySpellCheck = doQuerySpellCheck,
            referrerType = referrerType,
            inputType = inputType,
            skipQueryTranslation = skipQueryTranslation,
        )
    }
}

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class DoQuerySpellCheck

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class SkipQueryTranslation

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
annotation class ProvidedProcessQueryTextResponse
