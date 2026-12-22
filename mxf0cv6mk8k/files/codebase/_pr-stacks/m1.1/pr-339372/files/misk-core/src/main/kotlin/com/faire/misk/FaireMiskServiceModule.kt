package com.faire.misk

import com.faire.api_impressions.EndpointImpressionsModule
import com.faire.cluster.ClusterModule
import com.faire.cluster.TestClusterModule
import com.faire.cluster.leasing.LeaseModule
import com.faire.cluster.leasing.NoopLeaseModule
import com.faire.cluster.lock.GlobalLockLeaseManager
import com.faire.cluster.lock.redis.RedisGlobalLockModule
import com.faire.cluster.lock.redis.RefreshableRedisLockModule
import com.faire.common.SecureHashingModule
import com.faire.core.cache.CacheCoordinationKafkaModule
import com.faire.core.cache.DistributedCacheModule
import com.faire.core.cache.MultiRegionCacheModuleConfiguration
import com.faire.core.cache.MultiRegionCacheModuleConfiguration.CACHE_COORDINATION_CONSUMER
import com.faire.core.cache.MultiRegionCacheModuleConfiguration.CACHE_COORDINATION_PRODUCER
import com.faire.core.cache.MultiRegionCacheModuleConfiguration.DO_NOT_INSTALL
import com.faire.core.cache.MultiRegionDistributedCacheConsumerModule
import com.faire.core.cache.MultiRegionDistributedCacheProducerModule
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.refresh.WireCacheRefreshKafkaModule
import com.faire.core.env.AwsRegion
import com.faire.core.env.AwsRegionProviderModule
import com.faire.core.env.ContainerType
import com.faire.core.env.ContainerTypeModule
import com.faire.core.env.CoreConfigKey
import com.faire.core.env.EnvModule
import com.faire.core.env.KubernetesPodNameModule
import com.faire.core.env.ServiceName
import com.faire.core.env.SystemVars
import com.faire.core.event.DevelopmentEventsModule
import com.faire.core.event.EventEmptyMapBindingsModule
import com.faire.core.event.NamedEventBackfillFilterModule
import com.faire.core.event.RealEventBackfillClientFactoryModule
import com.faire.core.event.RealEventPublisherModule
import com.faire.core.event.e2e.E2EEventBusModule
import com.faire.core.event.e2e.E2EStartupModule
import com.faire.core.event.e2e.misk.MiskE2EEventsModule
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.http.OkHttpClientModule
import com.faire.core.inject.EmptySeedDataTransformerSetBinderModule
import com.faire.core.internationalization.CoreInternationalizationModule
import com.faire.core.jobqueue.JobLockerModule
import com.faire.core.jobqueue.JobQueueService
import com.faire.core.jobqueue.RealJobConsumerModule
import com.faire.core.jobqueue.RealJobPublisherModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsDevelopmentModule
import com.faire.core.jobqueue.amazonsqs.AmazonSqsModule
import com.faire.core.lifecycle.RunningServiceModule
import com.faire.core.localization.CoreLocalizationModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.lifecycle.ObservableMetricsModule
import com.faire.core.secret_config_vars.FakeSecretConfigVarsModule
import com.faire.core.secret_config_vars.RealSecretConfigVarsModule
import com.faire.core.session.mfa.MfaChallengeClientModule
import com.faire.core.vendor.amazon.s3.AmazonS3DevelopmentModule
import com.faire.core.vendor.amazon.s3.AmazonS3Module
import com.faire.core.vendor.amazon.sqs.SqsMessageQueuePublisherModule
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.events.EventRecordFactory
import com.faire.events.LatencyRecorderModule
import com.faire.events.RealEventRecordFactory
import com.faire.geoip.FakeGeoIpModule
import com.faire.geoip.GeoIpModule
import com.faire.kafka.KafkaEventsModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.metrics.datadog.DatadogMetricsModule
import com.faire.misk.authentication.FaireAuthModule
import com.faire.misk.authentication.RequiresMfaModule
import com.faire.misk.backfila.FaireMiskBackfilaModule
import com.faire.misk.common.FaireMiskServiceAdapterModule
import com.faire.misk.event.EventBackfillAction
import com.faire.misk.event.StartNamedEntityBackfillAction
import com.faire.misk.jobs.JobDlqManagementAction
import com.faire.misk.jobs.JobPublishAction
import com.faire.misk.sessions.MiskSessionsModule
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_ONLY_VIA_JWT
import com.faire.misk.settings.FaireMiskSettingsModule
import com.faire.misk.tasks.TasksAction
import com.faire.misk.timeturner.MiskTimeTurnerModule
import com.faire.misk.validation.ValidationModule
import com.faire.misk.web.FaireMiskCommonWebModule
import com.faire.misk.web.MiskActionScopedHttpActionResourceNameModule
import com.faire.misk.web.MiskActionScopedUrlBindingModule
import com.faire.misk.web.MiskFaireDirectBrandAliasProvider
import com.faire.money.ReplicatedConversionRateRetrieverModule
import com.faire.money.SandboxConversionRateRetrieverModule
import com.faire.monitors.HealthMonitorModule
import com.faire.owned_tokens.OwnedTokenModule
import com.faire.persistence.admin.PersistenceAdminModule
import com.faire.persistence.redis.DevelopmentRedisModule
import com.faire.persistence.redis.FakeRedisModule
import com.faire.persistence.redis.RealRedisModule
import com.faire.ratelimit.RateLimiterModule
import com.faire.settings.SettingsHashModuloModule
import com.faire.slack.SlackModule
import com.faire.tasks.TaskRunnerModule
import com.faire.tasks.TasksModule
import com.faire.tasks.monitor.TaskMonitorModule
import com.faire.tasks.persistence.NoopTaskPersistenceModule
import com.faire.tasks.persistence.TaskPersistenceModule
import com.faire.vendor.amazon.NoOpAmazonKinesisModule
import com.faire.vendor.amazon.dynamodb.AmazonDynamoDbModule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.datadog.DatadogApiModule
import com.faire.vendor.datadog.FakeDatadogApiModule
import com.faire.webserver.WebRequestAuditOrchestratorModule
import com.faire.webserver.subdomains.FaireDirectBrandAliasProvider
import com.google.inject.util.Modules
import misk.MiskRealServiceModule
import misk.audit.NoOpAuditClientModule
import misk.environment.DeploymentModule
import misk.metrics.backends.prometheus.PrometheusConfig
import misk.metrics.backends.prometheus.PrometheusMetricsServiceModule
import misk.web.WebActionModule
import misk.web.WebConfig
import wisp.deployment.Deployment

private const val DEFAULT_IDLE_TIMEOUT_MS = 30_000L
private const val DEFAULT_SHUTDOWN_IDLE_TIMEOUT_MS = 1_000L

/**
 * The base module that all misk services install at Faire.
 * Provides basics like web service, jobs, events.
 */
class FaireMiskServiceModule(
    /**
     * Do not override it. Pass in what you get from [createAppModule].
     */
    deploymentContext: DeploymentContext,
    private val webConfig: WebConfig,
    private val serviceName: String,
    /**
     * The mode that the sessions service will be installed in.
     *
     * *_VIA_SESSIONS will cause a GRPC lookup for every call that requires the use of the user session.
     *
     * *_VIA_JWT will use JWTs for most authentication, with occasional GRPC calls to sessions for refresh or issuing.
     * This will also avoid inter-region lookups for sessions in most cases, greatly improving performance.
     *
     * READ_ONLY_* modes will not allow the service to create new sessions.
     */
    private val sessionsMode: MiskSessionsModule.SessionsMode = READ_ONLY_VIA_JWT,
    /** Whether to install CoreLocalizationModule and bind the default LocaleKeyProviderDetails */
    private val installLocalizationModule: Boolean = true,
    /** Whether to dispatch events internally and immediately in development mode (default is the E2E event bus). */
    private val useLocalEventsForDevelopment: Boolean = false,
    private val installLatencyRecorder: Boolean = false,
    /** Set to false if you don't want to record endpoint impression kinesis events for HTTP requests */
    private val installEndpointImpressionRecorder: Boolean = true,
    /** Set it to false if you need your own, real [com.faire.localization.StringTranslator]. */
    private val installNoopStringTranslator: Boolean = true,
    /**
     * Whether to bind task persistence & Monitoring.
     * This will shift to being a default service component and the parameter can go away
     */
    private val installTaskPersistenceAndMonitoring: Boolean,
    /** Whether we need to support rate limiting using the database (i.e. the rate_limits table) */
    private val supportDatabaseRateLimiter: Boolean = false,
    /** Whether to include the KinesisEventRecordingInterceptor */
    private val includeKinesisEventPublishing: Boolean = true,
    /** Whether to install the conversion rate module */
    private val installConversionRateModule: Boolean = true,
    private val multiRegionCacheModuleConfiguration: MultiRegionCacheModuleConfiguration = DO_NOT_INSTALL,
    private val useTickedJobsInStagingAndProd: Boolean = false,
    /**
     * Whether to suppress errors on traces when the status code is >=500 but without uncaught exceptions.
     * This is useful for proxy-like services where forwarding an error response shouldn't be considered an error.
     */
    private val suppressErrorsOnTraces: Boolean = false,
    private val applyDefaultIdleTimeout: Boolean = true,
    /** Whether to install [SlackModule] in prod and staging. */
    private val installSlackModule: Boolean = true,
) : KAbstractModule() {
    private val deployment: Deployment = deploymentContext.deployment
    private val containerType: ContainerType = deploymentContext.containerType
    private val region: AwsRegion = deploymentContext.region

    override fun configure() {
        install(MiskRealServiceModule())
        install(DeploymentModule(deployment))
        install(ContainerTypeModule())
        install(EnvModule())
        install(HealthMonitorModule())
        install(FaireMiskServiceAdapterModule(serviceName, deployment))
        install(FaireExecutorsModule())
        install(DatadogMetricsModule)
        install(ObservableMetricsModule)
        install(MiskActionScopedUrlBindingModule)
        install(MiskActionScopedHttpActionResourceNameModule)
        install(ActionScopedDeadlineModule)
        install(WebRequestAuditOrchestratorModule)
        install(EmptySeedDataTransformerSetBinderModule)
        install(NoOpAuditClientModule())

        install(PersistenceAdminModule())
        val systemVars = SystemVars()
        val finalWebConfig = webConfig.copy(
            host = systemVars.getStringIgnoreDefault(CoreConfigKey.HOST) ?: webConfig.host,
            port = systemVars.getStringIgnoreDefault(CoreConfigKey.PORT)?.toInt() ?: webConfig.port,
            grpcGzip = systemVars.getBoolean(CoreConfigKey.GRPC_GZIP_ENABLED),
            idle_timeout = if (webConfig.idle_timeout == 0L && applyDefaultIdleTimeout) {
                DEFAULT_IDLE_TIMEOUT_MS
            } else {
                webConfig.idle_timeout
            },
            // TODO: Jetty 10 drops the shutdown idle timeout to 0 when idle_timeout is 0, which blocks graceful
            //  shutdown. Remove once on a Jetty 12.1 release with https://github.com/jetty/jetty.project/pull/14263
            override_shutdown_idle_timeout = webConfig.override_shutdown_idle_timeout ?: DEFAULT_SHUTDOWN_IDLE_TIMEOUT_MS,
        )

        install(AwsRegionProviderModule)
        install(KubernetesPodNameModule)

        install(
            FaireMiskCommonWebModule(
                containerType,
                finalWebConfig,
                installLatencyRecorder = installLatencyRecorder,
                installEndpointImpressionRecorder = installEndpointImpressionRecorder,
                suppressErrorsOnTraces = suppressErrorsOnTraces,
            ),
        )
        install(RateLimiterModule(supportDatabaseRateLimiter = supportDatabaseRateLimiter))

        if (installLatencyRecorder) {
            install(LatencyRecorderModule)
        }
        if (installEndpointImpressionRecorder) {
            install(EndpointImpressionsModule)
        }
        install(MiskSessionsModule(sessionsMode))
        install(FaireAuthModule())
        install(RequiresMfaModule())
        install(MfaChallengeClientModule)
        install(OwnedTokenModule)
        install(ValidationModule())
        install(BaseGsonTypeAdapterModule())

        if (deployment.isProdOrStaging() || containerType.isSandbox()) {
            // This is to publish `misk.*` metrics; the port number must match that in `faire_app` in platform-configs.
            install(PrometheusMetricsServiceModule(PrometheusConfig(http_port = 9090)))
        }

        if (deployment.isProdOrStaging()) {
            install(GeoIpModule)
            install(AmazonSqsModule)
            install(RealJobConsumerModule())
            install(SqsMessageQueuePublisherModule())
            install(RealJobPublisherModule(useRealTicketedJobs = useTickedJobsInStagingAndProd))
            install(AmazonS3Module)
            if (containerType.runJobs) {
                install(LeaseModule)
            } else {
                install(NoopLeaseModule)
            }
        } else {
            install(FakeGeoIpModule)
            install(AmazonSqsDevelopmentModule)
            install(AmazonS3DevelopmentModule)
            install(NoopLeaseModule)
        }

        install(RunningServiceModule<JobQueueService>())

        install(TasksModule(containerType))
        install(TaskRunnerModule)
        // TODO(Zhiping, FD-277556): Remove the primary region check once we know how to record task runs in EU.
        if (installTaskPersistenceAndMonitoring && region.isPrimaryRegion) {
            install(TaskPersistenceModule())
            install(TaskMonitorModule())
        } else {
            install(NoopTaskPersistenceModule())
        }

        if (deployment.isTest || deployment.isLocalDevelopment || containerType.isSandbox()) {
            install(FakeSecretConfigVarsModule)
        } else {
            install(SecureHashingModule())
            install(RealSecretConfigVarsModule(serviceName))
        }

        if (deployment.isTest || (deployment.isLocalDevelopment && useLocalEventsForDevelopment)) {
            install(DevelopmentEventsModule())
        } else if (deployment.isLocalDevelopment || containerType.isSandbox()) {
            install(E2EEventBusModule)
            install(MiskE2EEventsModule)
            install(EventEmptyMapBindingsModule)
        } else {
            install(KafkaEventsModule(containerType))
        }
        install(RealEventPublisherModule())
        install(NamedEventBackfillFilterModule)
        install(WebActionModule.create<EventBackfillAction>())
        install(WebActionModule.create<StartNamedEntityBackfillAction>())
        install(WebActionModule.create<TasksAction>())
        install(WebActionModule.create<JobDlqManagementAction>())
        install(WebActionModule.create<JobPublishAction>())

        if (deployment.isProdOrStaging()) {
            install(ClusterModule(containerType))
            install(RealRedisModule())
            install(RedisGlobalLockModule)
            if (installSlackModule) {
                install(SlackModule())
            }
        } else if (deployment.isTest) {
            install(TestClusterModule)
            install(FakeRedisModule)
            install(RunningServiceModule<GlobalLockLeaseManager>())
        } else {
            // in sandbox environments, run jobs and use redis cluster if it is configured
            install(ClusterModule(containerType))
            install(DevelopmentRedisModule)
        }

        when (multiRegionCacheModuleConfiguration) {
            DO_NOT_INSTALL -> {
                install(DistributedCacheModule)
            }

            CACHE_COORDINATION_PRODUCER -> {
                install(
                    Modules.override(DistributedCacheModule)
                        .with(MultiRegionDistributedCacheProducerModule(serviceName)),
                )
            }

            CACHE_COORDINATION_CONSUMER -> {
                install(DistributedCacheModule)
                install(MultiRegionDistributedCacheConsumerModule(serviceName))
            }
        }

        // Registers CacheCoordinationEvent with EventPublisher. Safe to install alongside any of the multiRegion
        // configurations above.
        install(CacheCoordinationKafkaModule(ServiceName(serviceName), region))
        install(WireCacheRefreshKafkaModule(ServiceName(serviceName)))

        install(OkHttpClientModule)

        install(FaireMiskBackfilaModule(deployment, containerType))
        install(RealEventBackfillClientFactoryModule)

        if (installConversionRateModule) {
            if (containerType.isSandbox()) {
                install(SandboxConversionRateRetrieverModule)
            } else {
                install(ReplicatedConversionRateRetrieverModule)
            }
        }

        if (deployment.isReal) {
            install(AmazonDynamoDbModule)
        } else {
            install(FakeAmazonDynamoDbModule())
        }

        if (deployment.isProdOrStaging()) {
            install(KinesisFirehosePublishingModule(includeEventInterceptor = includeKinesisEventPublishing))
        } else {
            install(NoOpAmazonKinesisModule)
        }

        install(
            FaireMiskSettingsModule(
                containerType = containerType,
            ),
        )
        install(SettingsHashModuloModule)
        if (installLocalizationModule) {
            install(CoreLocalizationModule)
            install(CoreInternationalizationModule)
        }

        if (installNoopStringTranslator) {
            install(NoopStringTranslatorModule)
        }

        bind<EventRecordFactory>().to<RealEventRecordFactory>()
        bind<FaireDirectBrandAliasProvider>().to<MiskFaireDirectBrandAliasProvider>()
        install(MiskTimeTurnerModule)

        if (deployment.isProdOrStaging()) {
            install(DatadogApiModule)
        } else {
            install(FakeDatadogApiModule)
        }

        if (containerType.isDevOrSandbox()) {
            install(E2EStartupModule)
        }

        install(RefreshableRedisLockModule)
        install(JobLockerModule)

        optionalBinder<WireAdapter>()
    }
}
