package com.faire.misk.web.parity

import com.faire.api.ApiException
import com.faire.api.NotModifiedException
import com.faire.api.RuntimeTimeoutException
import com.faire.core.context.WriteModeHelper
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.inject.typeLiteral
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.RequestInformation
import com.faire.deadline.DeadlineProvider
import com.faire.localization.LocaleKey
import com.faire.misk.common.ApiErrorJsonSerializer
import com.faire.misk.concurrency.UrlConcurrencyLimitInterceptor
import com.faire.misk.load_shedding.LoadSheddingLatencyInterceptor
import com.faire.misk.logging.DarkReadsLoggingInterceptor
import com.faire.misk.logging.LocaleAnnotationLoggingInterceptor
import com.faire.misk.logging.RequestContextInterceptor
import com.faire.misk.logging.StatusCodes
import com.faire.misk.logging.TracingContextInterceptor
import com.faire.misk.tracing.TraceSamplingInterceptor
import com.faire.misk.web.DeadlineInterceptor
import com.faire.misk.web.HeaderValidatorInterceptor
import com.faire.misk.web.MiskWebExceptionSettings
import com.faire.misk.web.MiskWebExceptionSettings.ENABLE_JSON_API_ERROR_ON_MISK_HTTP_TIMEOUT_261103
import com.faire.misk.web.OverrideWriteModeInterceptor
import com.faire.misk.web.QuietExceptionInterceptor
import com.faire.misk.web.RateLimitInterceptor
import com.faire.misk.web.WebActionSeedDataTransformerModule
import com.faire.misk.web.exception.InterruptedIOExceptionMapper
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.misk.web.exception.NotModifiedExceptionMapper
import com.faire.misk.web.exception.RuntimeTimeoutExceptionMapper
import com.faire.misk.web.marshall.MarshallerResponseHolder
import com.faire.ratelimit.IpAddressBasedRateLimiterFactory
import com.faire.settings.FakeSettings
import com.faire.settings.Settings
import com.faire.webserver.HeaderValidatorUtils
import com.faire.webserver.concurrency.OperationConcurrencyLimiter
import com.faire.webserver.filters.DarkReadRequestAnnotationProcessor
import com.faire.webserver.load_shedding.LoadSheddingLatencyLimiter
import com.faire.webserver.tracers.RequestContextTracer
import com.faire.webserver.tracers.SamplingTracer
import com.faire.webserver.url_mapping.UrlBinding
import com.google.gson.Gson
import com.google.inject.AbstractModule
import com.google.inject.Guice
import com.google.inject.Injector
import com.google.inject.Key
import io.opentracing.Tracer
import misk.Action
import misk.scope.ActionScope
import misk.scope.ActionScoped
import misk.web.HttpCall
import misk.web.NetworkInterceptor
import misk.web.PathPattern
import misk.web.WebActionSeedDataTransformerFactory
import misk.web.exceptions.ExceptionHandlingInterceptor
import misk.web.exceptions.ExceptionMapperModule
import misk.web.jetty.MeasuredThreadPool
import java.io.InterruptedIOException
import javax.servlet.http.HttpServletRequest

object MiskHeaderValidatorTestFactory {
    fun actionScopeInjector(): Injector =
        Guice.createInjector(ActionScopedRequestInformationModule, WebActionSeedDataTransformerModule)

    fun <T> inWebActionScope(
        injector: Injector,
        path: PathPattern,
        action: Action,
        request: HttpServletRequest,
        call: HttpCall,
        downstream: () -> T,
    ): T {
        val factories = injector.getInstance(Key.get(typeLiteral<Set<WebActionSeedDataTransformerFactory>>()))
        val rawSeeds = mapOf<Key<*>, Any?>(
            Key.get(HttpServletRequest::class.java) to request,
            Key.get(HttpCall::class.java) to call,
        )
        val seeds = factories.mapNotNull { it.create(path, action) }.fold(rawSeeds) { data, transformer ->
            transformer.transform(data)
        }
        return injector.getInstance(ActionScope::class.java).create(seeds).inScope(downstream)
    }

    fun create(action: Action): NetworkInterceptor {
        return HeaderValidatorInterceptor.Factory(HeaderValidatorUtils()).create(action)
    }

    fun quietExceptions(action: Action): NetworkInterceptor = QuietExceptionInterceptor.Factory().create(action)

    fun darkReads(
        action: Action,
        requestInformation: ActionScopedOptional<RequestInformation>,
        processor: DarkReadRequestAnnotationProcessor,
    ): NetworkInterceptor = DarkReadsLoggingInterceptor.Factory(requestInformation, processor).create(action)

    fun overrideWriteMode(action: Action, helper: WriteModeHelper): NetworkInterceptor =
        OverrideWriteModeInterceptor.Factory(helper).create(action)

    fun localeAnnotation(action: Action, tracer: Tracer, locale: ActionScoped<LocaleKey>): NetworkInterceptor =
        LocaleAnnotationLoggingInterceptor.Factory { LocaleAnnotationLoggingInterceptor(tracer, locale) }.create(action)

    fun rateLimit(action: Action, factory: IpAddressBasedRateLimiterFactory): NetworkInterceptor? =
        RateLimitInterceptor.Factory(factory).create(action)

    fun traceSampling(
        action: Action,
        sampler: SamplingTracer,
        requestInformation: ActionScopedOptional<RequestInformation>,
    ): NetworkInterceptor = TraceSamplingInterceptor.Factory(sampler, requestInformation).create(action)

    fun loadSheddingLatency(
        action: Action,
        limiter: LoadSheddingLatencyLimiter,
        requestInformation: ActionScopedOptional<RequestInformation>,
    ): NetworkInterceptor? = LoadSheddingLatencyInterceptor.Factory(limiter, requestInformation).create(action)

    fun urlConcurrency(
        action: Action,
        binding: ActionScopedOptional<UrlBinding>,
        limiter: OperationConcurrencyLimiter,
        maxPoolSize: Int,
    ): NetworkInterceptor = UrlConcurrencyLimitInterceptor.Factory(
        FakeMeasuredThreadPool(maxPoolSize),
        binding,
        limiter,
    ).create(action)

    fun deadline(
        action: Action,
        binding: ActionScopedOptional<UrlBinding>,
        deadlineProvider: DeadlineProvider,
    ): NetworkInterceptor = DeadlineInterceptor.Factory(binding, deadlineProvider).create(action)

    fun requestContext(
        action: Action,
        binding: ActionScopedOptional<UrlBinding>,
        requestContextTracer: RequestContextTracer,
    ): NetworkInterceptor = RequestContextInterceptor.Factory(binding, requestContextTracer).create(action)

    fun tracingContext(
        action: Action,
        binding: ActionScopedOptional<UrlBinding>,
        tracer: Tracer,
        successForcing: Boolean,
        recordedFailure: Throwable?,
    ): NetworkInterceptor {
        val responseHolder = MarshallerResponseHolder(
            response = null,
            exceptionalStatusCodes = recordedFailure?.let { StatusCodes(http = 500, grpc = 2, unwrapped = it) },
        )
        val scopedResponse = object : ActionScoped<MarshallerResponseHolder> {
            override fun get(): MarshallerResponseHolder = responseHolder
            override fun getIfInScope(): MarshallerResponseHolder = responseHolder
        }
        return if (successForcing) {
            TracingContextInterceptor.SuccessForcingFactory(scopedResponse, binding, tracer).create(action)
        } else {
            TracingContextInterceptor.Factory(scopedResponse, binding, tracer).create(action)
        }
    }

    fun exceptionHandling(action: Action, jsonTimeouts: Boolean): NetworkInterceptor {
        val settings = FakeSettings.create(definitions = setOf(MiskWebExceptionSettings))
        settings.writeSingleValue(ENABLE_JSON_API_ERROR_ON_MISK_HTTP_TIMEOUT_261103, jsonTimeouts)
        val injector = Guice.createInjector(
            object : AbstractModule() {
                override fun configure() {
                    bind(Settings::class.java).toInstance(settings)
                    bind(ApiErrorJsonSerializer::class.java).toInstance(ApiErrorJsonSerializer(Gson()))
                    install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())
                    install(ExceptionMapperModule.create<InterruptedIOException, InterruptedIOExceptionMapper>())
                    install(ExceptionMapperModule.create<NotModifiedException, NotModifiedExceptionMapper>())
                    install(ExceptionMapperModule.create<RuntimeTimeoutException, RuntimeTimeoutExceptionMapper>())
                }
            },
        )
        return injector.getInstance(ExceptionHandlingInterceptor.Factory::class.java).create(action)
    }
}

private class FakeMeasuredThreadPool(private val maxThreads: Int) : MeasuredThreadPool {
    override fun maxPoolSize(): Int = maxThreads
    override fun poolSize(): Int = 0
    override fun activeCount(): Int = 0
    override fun queueSize(): Int = 0
}
