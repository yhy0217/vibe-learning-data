package com.faire.misk.common

import com.faire.api_impressions.EndpointImpressionsModule
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.cluster.TestClusterModule
import com.faire.cluster.lock.RefreshableGlobalLock
import com.faire.cluster.lock.redis.RefreshableRedisLockModule
import com.faire.common.TestRandomsModule
import com.faire.common.test.ForTests
import com.faire.core.cache.CacheCoordinationEventTestPublisherModule
import com.faire.core.cache.MultiRegionCacheModuleConfiguration
import com.faire.core.cache.MultiRegionCacheModuleConfiguration.CACHE_COORDINATION_CONSUMER
import com.faire.core.cache.MultiRegionCacheModuleConfiguration.CACHE_COORDINATION_PRODUCER
import com.faire.core.cache.MultiRegionCacheModuleConfiguration.DO_NOT_INSTALL
import com.faire.core.cache.MultiRegionDistributedCacheConsumerModule
import com.faire.core.cache.MultiRegionDistributedCacheProducerModule
import com.faire.core.cache.TestDistributedCacheModule
import com.faire.core.cache.refresh.WireCacheRefreshKafkaModule
import com.faire.core.env.ContainerType
import com.faire.core.env.FakeContainerTypeModule
import com.faire.core.env.FakeEnvModule
import com.faire.core.env.ServiceName
import com.faire.core.env.TestAwsRegionModule
import com.faire.core.event.RealEventPublisherModule
import com.faire.core.event.TestEventsModule
import com.faire.core.executors.FaireExecutors
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.executors.TestFaireExecutors
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.gson.GsonModule
import com.faire.core.inject.EmptySeedDataTransformerSetBinderModule
import com.faire.core.jobqueue.FakeJobLockerModule
import com.faire.core.jobqueue.JobLockerModule
import com.faire.core.jobqueue.TestJobPublisherModule
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.TestMetricsModule
import com.faire.core.secret_config_vars.FakeSecretConfigVarsModule
import com.faire.core.session.SessionData
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.session.WriteModeAdjudicatorModule
import com.faire.core.session.jwt.TestSessionsJwtModule
import com.faire.core.time.TestClockModule
import com.faire.core.vendor.amazon.s3.TestAmazonS3Module
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.encryption.EncryptionModule
import com.faire.events.EventRecordFactory
import com.faire.events.LatencyRecorderModule
import com.faire.events.RealEventRecordFactory
import com.faire.geoip.FakeGeoIpModule
import com.faire.localization.NoopStringTranslatorModule
import com.faire.metrics.DeprecatedTestMetricsModule
import com.faire.misk.gson.MiskResponseDeserializer
import com.faire.misk.jobs.RunJobsSetter
import com.faire.misk.logging.MiskQueryParamRedactorModule
import com.faire.misk.logging.TestLoggingMonitorModule
import com.faire.misk.sessions.MiskSessionsModule
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_WRITE_MINIMAL
import com.faire.misk.sessions.TestActionScopedSessionDataProvider
import com.faire.misk.web.FaireMiskCommonWebModule
import com.faire.misk.web.MiskActionScopedHttpActionResourceNameModule
import com.faire.misk.web.MiskActionScopedUrlBindingModule
import com.faire.misk.web.MiskFaireDirectBrandAliasProvider
import com.faire.misk.web.marshall.MarshallerResponseHolderModule
import com.faire.persistence.QuerySniperModule
import com.faire.persistence.QueryTimeoutsConfig
import com.faire.persistence.TestNoopRefreshableGlobalLock
import com.faire.persistence.Timeouts
import com.faire.persistence.redis.FakeRedisModule
import com.faire.ratelimit.TestRateLimiterModule
import com.faire.settings.SettingsMementoModule
import com.faire.settings.TestSettingsModule
import com.faire.settings.audience.TestCoreAudienceProfileLookupModule
import com.faire.tasks.TaskEmptyMapBindingsModule
import com.faire.tasks.persistence.NoopTaskPersistenceModule
import com.faire.tracer.TestTracerModule
import com.faire.vendor.amazon.TestAmazonKinesisModule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import com.faire.vendor.datadog.FakeDatadogApiModule
import com.faire.webserver.TestActionScopedUrlBindingModule
import com.faire.webserver.subdomains.FaireDirectBrandAliasProvider
import com.google.inject.TypeLiteral
import com.google.inject.util.Modules
import misk.MiskTestingServiceModule
import misk.concurrent.FakeSleeperModule
import misk.environment.DeploymentModule
import misk.logging.LogCollectorModule
import misk.scope.ActionScopedProviderModule
import misk.web.Response
import misk.web.WebConfig
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import wisp.deployment.TESTING
import java.util.Optional

class BaseFaireMiskTestModule(
    private val serviceName: String,
    private val webConfig: WebConfig,
    /** Whether to install a job publisher which runs jobs in separate threads */
    private val installExecutorJobPublisher: Boolean = false,
    private val installJobPublisher: Boolean = true,
    private val installSettings: Boolean = false,
    private val installAudienceLocaleDependencies: Boolean = true,
    private val installAudienceCityResponseDependencies: Boolean = true,
    private val installLatencyRecorder: Boolean = false,
    private val installEndpointImpressionRecorder: Boolean = true,
    private val installRealUrlBinding: Boolean = true,
    private val installNoopStringTranslator: Boolean = true,
    private val testSessionDataProviderType: TestSessionDataProviderType = TestSessionDataProviderType.THREAD_LOCAL,
    private val awsRegion: String? = null,
    private val multiRegionCacheModuleConfiguration: MultiRegionCacheModuleConfiguration = DO_NOT_INSTALL,
    private val containerType: ContainerType = ContainerType.DEVELOPMENT,
    private val bindForTestsAutoCloser: Boolean = true,
    private val useRealJobLocker: Boolean = true,
) : KAbstractModule() {
    override fun configure() {
        if (bindForTestsAutoCloser) {
            // Before the TestErrorLogWatcher in case closing these things cause errors.
            multibind<AfterEachCallback>().to<ForTestsAutoCloser>()
        }
        // Misk provided stuff.
        install(LogCollectorModule())
        install(MiskTestingServiceModule())
        install(FakeSleeperModule())

        // Our stuff.
        install(DeprecatedTestMetricsModule())
        install(TestMetricsModule)
        install(TestClockModule())
        install(TestRandomsModule())
        install(DeploymentModule(TESTING))
        install(FakeEnvModule)
        install(FakeSecretConfigVarsModule)
        install(FakeContainerTypeModule(containerType))
        install(TestTracerModule)
        install(MarshallerResponseHolderModule)
        install(BaseGsonTypeAdapterModule())
        install(FakeGeoIpModule)
        install(FakeDatadogApiModule)
        install(TestSessionDataProviderModule(testSessionDataProviderType))
        install(TestRateLimiterModule())

        install(ReusedInjectorResetModule)

        // TODO(Zhiping): Misk needs to have a positive idle timeout; otherwise, the underlying connection
        //  won't be closed gracefully and causes timeout exception. We override the shutdown idle timeout
        //  to bypass this issue until it is fixed in jetty.
        //  https://github.com/cashapp/misk/issues/2606
        //  https://github.com/eclipse/jetty.project/issues/9019
        val webConfigWithNonZeroIdleTimeout = if (webConfig.idle_timeout == 0L) {
            webConfig.copy(override_shutdown_idle_timeout = 10)
        } else {
            webConfig
        }

        install(TestAwsRegionModule(awsRegion))

        install(
            FaireMiskCommonWebModule(
                containerType,
                webConfigWithNonZeroIdleTimeout,
                installLatencyRecorder = installLatencyRecorder,
                installEndpointImpressionRecorder = installEndpointImpressionRecorder,
                suppressErrorsOnTraces = false,
            ),
        )

        if (installLatencyRecorder) {
            install(LatencyRecorderModule)
        }
        if (installEndpointImpressionRecorder) {
            install(EndpointImpressionsModule)
        }

        install(EmptySeedDataTransformerSetBinderModule)
        install(FaireExecutorsModule())
        install(
            QuerySniperModule(
                QueryTimeoutsConfig(
                    Timeouts(null, null),
                    Timeouts(null, null),
                ),
            ),
        )
        install(RealEventPublisherModule())
        install(
            Modules.override(TestEventsModule()).with(
                object : KAbstractModule() {
                    override fun configure() {
                        bind<ServiceName>().toInstance(ServiceName(serviceName))
                    }
                },
            ),
        )
        bindSet<AutoCloseable>(ForTests::class.java) {
            to<FaireExecutors>()
            to<TestFaireExecutors>()
        }

        if (testSessionDataProviderType == TestSessionDataProviderType.TEST_JWT) {
            install(MiskSessionsModule(READ_WRITE_MINIMAL))

            install(TestSessionsJwtModule())
        } else if (testSessionDataProviderType != TestSessionDataProviderType.ACTION_SCOPE) {
            install(
                object : ActionScopedProviderModule() {
                    override fun configureProviders() {
                        bindProvider(
                            object : TypeLiteral<Optional<SessionData>>() {},
                            TestActionScopedSessionDataProvider::class,
                        )
                    }
                },
            )
        } else {
            install(
                object : ActionScopedProviderModule() {
                    override fun configureProviders() {
                        bindConstant(
                            object : TypeLiteral<Optional<SessionData>>() {},
                            Optional.empty(),
                        )
                    }
                },
            )
        }
        install(WriteModeAdjudicatorModule)

        install(FakeFaireBackfilaModule)
        install(EncryptionModule)
        install(TestAmazonKinesisModule)
        install(TestAmazonS3Module)

        if (installJobPublisher) {
            install(TestJobPublisherModule(installExecutorJobPublisher))
            multibind<BeforeEachCallback>().to<RunJobsSetter>()
        }

        install(TaskEmptyMapBindingsModule)
        install(NoopTaskPersistenceModule())

        multibind<BeforeEachCallback>().to<ResetTestClock>()
        install(TestLoggingMonitorModule())

        install(TestClusterModule)
        install(FakeRedisModule)

        when (multiRegionCacheModuleConfiguration) {
            DO_NOT_INSTALL -> {
                install(TestDistributedCacheModule)
                install(CacheCoordinationEventTestPublisherModule(ServiceName(serviceName)))
            }

            CACHE_COORDINATION_PRODUCER -> {
                install(
                    Modules.override(TestDistributedCacheModule)
                        .with(MultiRegionDistributedCacheProducerModule(serviceName)),
                )
                install(CacheCoordinationEventTestPublisherModule(ServiceName(serviceName)))
            }

            CACHE_COORDINATION_CONSUMER -> {
                install(TestDistributedCacheModule)
                install(MultiRegionDistributedCacheConsumerModule(serviceName))
                install(CacheCoordinationEventTestPublisherModule(ServiceName(serviceName)))
            }
        }
        install(WireCacheRefreshKafkaModule(ServiceName(serviceName)))

        if (installSettings) {
            install(
                TestSettingsModule(
                    autoRegisterSettings = true,
                    includeUrlBinding = false, // We'll handle this ourselves later based on `installRealUrlBinding`.
                ),
            )
            install(
                TestCoreAudienceProfileLookupModule(
                    installLocaleDependencies = installAudienceLocaleDependencies,
                    installCityResponseDependencies = installAudienceCityResponseDependencies,
                ),
            )
            install(SettingsMementoModule)
            install(FakeAmazonDynamoDbModule())
        }

        if (installNoopStringTranslator) {
            install(NoopStringTranslatorModule)
        }

        if (installRealUrlBinding) {
            install(MiskActionScopedUrlBindingModule)
        } else {
            install(TestActionScopedUrlBindingModule)
            install(MiskQueryParamRedactorModule)
        }

        install(MiskActionScopedHttpActionResourceNameModule)

        install(ActionScopedDeadlineModule)

        bind<EventRecordFactory>().to<RealEventRecordFactory>()
        bind<FaireDirectBrandAliasProvider>().to<MiskFaireDirectBrandAliasProvider>()

        if (installExecutorJobPublisher) {
            install(RefreshableRedisLockModule)
        } else {
            bind<RefreshableGlobalLock>().to<TestNoopRefreshableGlobalLock>()
        }
        if (useRealJobLocker) {
            install(JobLockerModule)
        } else {
            install(FakeJobLockerModule)
        }

        install(
            object : GsonModule() {
                override fun configureGson() {
                    addTypeAdapter<Response<*>>().toInstance(MiskResponseDeserializer)
                }
            },
        )
    }
}
