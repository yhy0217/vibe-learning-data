package com.faire.misk.logging

import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.webserver.logging.LocaleTracerSpanLogging.annotateLocaleInfo
import com.google.inject.Provider
import io.opentracing.Tracer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.Action
import misk.scope.ActionScoped
import misk.web.NetworkChain
import misk.web.NetworkInterceptor

@Singleton
internal class LocaleAnnotationLoggingInterceptor @Inject constructor(
    private val tracer: Tracer,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : NetworkInterceptor {

    override fun intercept(chain: NetworkChain) {
        tracer.annotateLocaleInfo(localeKeyProvider)

        chain.proceed(chain.httpCall)
    }

    @Singleton
    internal class Factory @Inject constructor(
        private val provider: Provider<LocaleAnnotationLoggingInterceptor>,
    ) : NetworkInterceptor.Factory {
        override fun create(action: Action): NetworkInterceptor = provider.get()
    }
}
