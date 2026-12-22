package com.faire.misk.web

import com.faire.api.ApiException
import com.faire.api.IncorrectWriteModeException
import com.faire.api.NotModifiedException
import com.faire.api.RuntimeTimeoutException
import com.faire.api.SessionException
import com.faire.brand.valuesegments.BrandHvhpFlagProviderModule
import com.faire.core.context.ActionScopedRequestContextModule
import com.faire.core.env.ContainerType
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.InvalidMoneyException
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.mfa.MfaRequiredException
import com.faire.misk.concurrency.UrlConcurrencyLimitInterceptor
import com.faire.misk.extractors.PathParamUrlDecodedFeatureBinding
import com.faire.misk.extractors.RawRequestBodyExtractor
import com.faire.misk.lifecycle.MiskWebServerLifecycleModule
import com.faire.misk.load_shedding.LatencyPaddingInterceptor
import com.faire.misk.load_shedding.LoadSheddingLatencyInterceptor
import com.faire.misk.logging.DarkReadsLoggingInterceptor
import com.faire.misk.logging.EndpointImpressionRecordingInterceptor
import com.faire.misk.logging.LocaleAnnotationLoggingInterceptor
import com.faire.misk.logging.RequestContextInterceptor
import com.faire.misk.logging.RequestLatencyRecordingInterceptor
import com.faire.misk.logging.RequestLoggingInterceptor
import com.faire.misk.logging.RpcRequestHolderInterceptor
import com.faire.misk.logging.TracingContextInterceptor
import com.faire.misk.logging.UserSessionsLoggingContextInterceptor
import com.faire.misk.logging.WebRequestAuditingInterceptor
import com.faire.misk.sessions.MiskAuthenticationTokenSetterModule
import com.faire.misk.settings.EdgeSettingAssignmentRecordingInterceptor
import com.faire.misk.settings.EndpointSettingAccessInterceptor
import com.faire.misk.tracing.ApdexInterceptor
import com.faire.misk.tracing.HttpMetricsInterceptor
import com.faire.misk.tracing.RequestSizeInterceptor
import com.faire.misk.tracing.ResponseSizeInterceptor
import com.faire.misk.tracing.TraceSamplingInterceptor
import com.faire.misk.web.exception.EmptyResponseException
import com.faire.misk.web.exception.EmptyResponseExceptionMapper
import com.faire.misk.web.exception.IncorrectWriteModeExceptionMapper
import com.faire.misk.web.exception.InterruptedIOExceptionMapper
import com.faire.misk.web.exception.InvalidMoneyExceptionMapper
import com.faire.misk.web.exception.InvalidSettingsMementoExceptionMapper
import com.faire.misk.web.exception.MfaRequiredExceptionMapper
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.misk.web.exception.NotModifiedExceptionMapper
import com.faire.misk.web.exception.RuntimeTimeoutExceptionMapper
import com.faire.misk.web.exception.ServiceExceptionMapper
import com.faire.misk.web.exception.SessionExceptionMapper
import com.faire.misk.web.exception.TimeoutExceptionMapper
import com.faire.misk.web.marshall.CsvMarshallerModule
import com.faire.misk.web.marshall.CsvUnmarshallerModule
import com.faire.misk.web.marshall.GsonMarshallerModule
import com.faire.misk.web.marshall.GsonUnmarshallerModule
import com.faire.misk.web.marshall.TemplateMarshaller
import com.faire.scope.ActionLoggingMetadataModule
import com.faire.service.ServiceException
import com.faire.settings.InvalidSettingsMementoException
import com.faire.webserver.StaticResourceFrontendModule
import com.faire.webserver.WebRequestAuditOrchestratorModule
import com.faire.webserver.load_shedding.LoadSheddingModule
import com.faire.webserver.mustache.MustacheFactoryModule
import com.google.inject.util.Modules
import misk.ApplicationInterceptor
import misk.web.FeatureBinding
import misk.web.MiskWebModule
import misk.web.NetworkInterceptor
import misk.web.WebConfig
import misk.web.exceptions.ExceptionMapperModule
import misk.web.interceptors.BeforeContentEncoding
import misk.web.marshal.Marshaller
import java.io.InterruptedIOException
import java.util.concurrent.TimeoutException

/**
 * This module sets up common Faire-specific misk middleware and their dependencies:
 *
 * * [NetworkInterceptor] (similar to Jetty filters) & [ApplicationInterceptor] (similar to Jersey filters)
 * * [ExceptionMapperModule]
 * * [Marshaller] & [Unmarshaller]
 */
internal class FaireMiskCommonWebModule(
    private val containerType: ContainerType,
    private val webConfig: WebConfig,
    private val installLatencyRecorder: Boolean,
    private val installEndpointImpressionRecorder: Boolean,
    private val suppressErrorsOnTraces: Boolean,
) : KAbstractModule() {
    override fun configure() {
        // UserSessionsLoggingContextInterceptor injects BrandHvhpFlagProvider, so every service installing this
        // module needs a binding for it. This one is the no-op default, which a service overrides only when it has
        // an HVHP source to read.
        install(BrandHvhpFlagProviderModule)

        // The ordering of interceptors is critical! Prefer binding the interceptors directly here instead of in a module.
        // Cross reference `com.faire.core.WebServerServletFiltersModule`.

        if (containerType.serveFrontend) {
            // https://github.com/cashapp/misk/blob/45f3755d89ec9da8a2ee0564ec3165c87ee83879/misk/src/main/kotlin/misk/web/MiskWebModule.kt#L146
            // We want to modify the top-level `servlet.request`, before Misk's TracingInterceptor creates another span.
            if (suppressErrorsOnTraces) {
                multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class)
                    .to<TracingContextInterceptor.SuccessForcingFactory>()
            } else {
                multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class).to<TracingContextInterceptor.Factory>()
            }
            // Basic logging context
            multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class).to<RequestContextInterceptor.Factory>()
            // We want to measure the request size before decoding.
            multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class).to<RequestSizeInterceptor.Factory>()
            // Decompress zstd-encoded gRPC request bodies before Misk's content encoding step.
            multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class)
                .to<ZstdGrpcDecompressionInterceptor.Factory>()

            multibind<NetworkInterceptor.Factory>().to<HttpActionResourceNameInterceptor.Factory>()

            multibind<NetworkInterceptor.Factory>().to<DeadlineInterceptor.Factory>()
            // Load shed as early as possible.
            multibind<NetworkInterceptor.Factory>().to<LoadSheddingLatencyInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<UrlConcurrencyLimitInterceptor.Factory>()
            // Metrics:
            multibind<NetworkInterceptor.Factory>().to<HttpMetricsInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<ApdexInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<ResponseSizeInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<EndpointSettingAccessInterceptor.Factory>()
            // Add artificial latency (after request handling) for testing purposes (e.g. load shedding, deadline).
            multibind<NetworkInterceptor.Factory>().to<LatencyPaddingInterceptor.Factory>()
            // Actual logging (exceptions thrown by interceptors above won't be logged).
            multibind<NetworkInterceptor.Factory>().to<RequestLoggingInterceptor.Factory>()
            // Catch exceptions from below, and swallow quiet exceptions to hide them from logging and metrics.
            multibind<NetworkInterceptor.Factory>().to<QuietExceptionInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<HeaderValidatorInterceptor.Factory>() // May reject requests.
            // Injectable request/response auditing
            // This must be installed _after_ `RequestLoggingInterceptor` to make sure `ActionLoggingMetadata` is logged.
            multibind<NetworkInterceptor.Factory>().to<WebRequestAuditingInterceptor.Factory>()
            if (installLatencyRecorder) {
                multibind<NetworkInterceptor.Factory>().to<RequestLatencyRecordingInterceptor.Factory>()
            }
            if (installEndpointImpressionRecorder) {
                multibind<NetworkInterceptor.Factory>().to<EndpointImpressionRecordingInterceptor.Factory>()
            }
            multibind<NetworkInterceptor.Factory>().to<TraceSamplingInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<AWSRegionInterceptor.Factory>()
            // Logging/tracing context annotations
            multibind<NetworkInterceptor.Factory>().to<UserSessionsLoggingContextInterceptor.Factory>() // Also triggers auth!
            multibind<NetworkInterceptor.Factory>().to<LocaleAnnotationLoggingInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<DarkReadsLoggingInterceptor.Factory>()
            multibind<NetworkInterceptor.Factory>().to<OverrideWriteModeInterceptor.Factory>()
            // This is relatively expensive as it may need sessions and DB access.
            // (In monolith it's a Jersey filter that runs after all Jetty filters.)
            multibind<NetworkInterceptor.Factory>().to<RateLimitInterceptor.Factory>()
            // Add cache-control headers to responses based on @CacheControlHeader annotation
            multibind<ApplicationInterceptor.Factory>().to<CacheControlInterceptor.Factory>()
            // Add ETag + cache-control headers (and 304 handling) based on @EntityTagCacheControlHeader annotation
            multibind<ApplicationInterceptor.Factory>().to<EntityTagCacheControlInterceptor.Factory>()
            // Add no-cache to logged-in endpoints without the annotations above on URLs Cloudflare caches by extension
            multibind<ApplicationInterceptor.Factory>().to<StaticContentNoCacheInterceptor.Factory>()
        }

        install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())
        install(ExceptionMapperModule.create<EmptyResponseException, EmptyResponseExceptionMapper>())
        install(ExceptionMapperModule.create<TimeoutException, TimeoutExceptionMapper>())
        install(ExceptionMapperModule.create<RuntimeTimeoutException, RuntimeTimeoutExceptionMapper>())
        install(ExceptionMapperModule.create<InterruptedIOException, InterruptedIOExceptionMapper>())
        install(ExceptionMapperModule.create<ServiceException, ServiceExceptionMapper>())
        install(ExceptionMapperModule.create<NotModifiedException, NotModifiedExceptionMapper>())
        install(ExceptionMapperModule.create<InvalidSettingsMementoException, InvalidSettingsMementoExceptionMapper>())
        install(ExceptionMapperModule.create<MfaRequiredException, MfaRequiredExceptionMapper>())
        install(ExceptionMapperModule.create<SessionException, SessionExceptionMapper>())
        install(ExceptionMapperModule.create<IncorrectWriteModeException, IncorrectWriteModeExceptionMapper>())
        install(ExceptionMapperModule.create<InvalidMoneyException, InvalidMoneyExceptionMapper>())

        // IMPORTANT: `UserSessionAuthorizationInterceptor`, a network interceptor responsible for rejecting unauthorized
        // requests would run here (installed in `FaireAuthModule` after this module).

        multibind<ApplicationInterceptor.Factory>().to<RpcRequestHolderInterceptor.Factory>()
        if (containerType.serveFrontend) {
            // Record setting assignments from the request headers (intentionally excluding unauthorized requests).
            multibind<ApplicationInterceptor.Factory>().to<EdgeSettingAssignmentRecordingInterceptor.Factory>()
        }
        // Set product areas on spans and logs (intentionally excluding network interceptors).
        multibind<ApplicationInterceptor.Factory>().to<ProductAreaInterceptor.Factory>()

        multibind<FeatureBinding.Factory>().to<RawRequestBodyExtractor.Factory>()
        multibind<FeatureBinding.Factory>().to<PathParamUrlDecodedFeatureBinding.Factory>()

        // Bind these before installing the MiskWeb module to let our gson instance handle json requests and responses.
        install(GsonMarshallerModule)
        multibind<Marshaller.Factory>().to<TemplateMarshaller.Factory>()
        install(GsonUnmarshallerModule)
        install(CsvMarshallerModule)
        install(CsvUnmarshallerModule)
        install(MiskCommonWireFilterModule())

        // Override misk's StatisticsHandler binding so we can install a RejectedExecutionAwareErrorHandler
        // on the Jetty Server (see FaireMiskJettyErrorHandlerModule). This makes thread-pool rejections
        // that happen before servlet handling render as a retryable 503 instead of a generic 500.
        install(Modules.override(MiskWebModule(webConfig)).with(FaireMiskJettyErrorHandlerModule))
        install(MiskWebServerLifecycleModule())

        install(MustacheFactoryModule)
        install(WebActionSeedDataTransformerModule)
        install(ActionScopedRequestContextModule)
        install(ActionScopedRequestInformationModule)
        install(MiskAuthenticationTokenSetterModule)

        if (containerType.serveFrontend) {
            install(ActionLoggingMetadataModule)
            install(LoadSheddingModule)
            install(StaticResourceFrontendModule)
            install(WebRequestAuditOrchestratorModule)
        }
    }
}
