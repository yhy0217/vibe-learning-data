package com.faire.misk

import com.faire.api.IncorrectWriteModeException
import com.faire.api.SessionException
import com.faire.brand.valuesegments.BrandHvhpFlagProviderModule
import com.faire.capabilities.TestCapabilitiesRegistryModule
import com.faire.common.TestRandomsModule
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.context.ActionScopedRequestContextModule
import com.faire.core.env.ContainerTypeModule
import com.faire.core.env.FakeEnv
import com.faire.core.env.FakeEnvModule
import com.faire.core.env.TestAwsRegionModule
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.gson.BaseGsonTypeAdapterModule
import com.faire.core.inject.EmptySeedDataTransformerSetBinderModule
import com.faire.core.lifecycle.InitializingServiceModule
import com.faire.core.localization.NoopLocalizationModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.TestMetricsModule
import com.faire.core.secret_config_vars.FakeSecretConfigVars
import com.faire.core.session.ActionScopedOptionalCityResponseModule
import com.faire.core.session.ActionScopedRequestInformationModule
import com.faire.core.session.CoreUserLocationModule
import com.faire.core.session.jwt.TestSessionsJwtModule
import com.faire.core.session.mfa.FakeMfaChallengeClient
import com.faire.core.session.mfa.MfaChallengeClient
import com.faire.core.time.TestClockModule
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.encryption.EncryptionModule
import com.faire.events.EventAuditKinesisRecorder
import com.faire.events.EventRecordFactory
import com.faire.events.EventRecordKinesisRecorderModule
import com.faire.events.LatencyRecorderModule
import com.faire.events.RealEventRecordFactory
import com.faire.geoip.FakeGeoIpModule
import com.faire.metrics.DeprecatedTestMetricsModule
import com.faire.misk.authentication.FaireAuthModule
import com.faire.misk.authentication.RequiresMfaModule
import com.faire.misk.common.ForTestsAutoCloser
import com.faire.misk.logging.FaireMiskLogMetadataEnhancer
import com.faire.misk.logging.TestLoggingMonitorModule
import com.faire.misk.sessions.MiskAuthenticationTokenSetterModule
import com.faire.misk.sessions.MiskSessionsModule
import com.faire.misk.sessions.MiskSessionsModule.SessionsMode.READ_WRITE_VIA_SESSIONS
import com.faire.misk.web.MiskActionScopedHttpActionResourceNameModule
import com.faire.misk.web.MiskActionScopedUrlBindingModule
import com.faire.misk.web.MiskFaireDirectBrandAliasProvider
import com.faire.misk.web.ProductAreaInterceptor
import com.faire.misk.web.WebActionSeedDataTransformerModule
import com.faire.misk.web.exception.EmptyResponseException
import com.faire.misk.web.exception.EmptyResponseExceptionMapper
import com.faire.misk.web.exception.IncorrectWriteModeExceptionMapper
import com.faire.misk.web.exception.InvalidSettingsMementoExceptionMapper
import com.faire.misk.web.exception.SessionExceptionMapper
import com.faire.misk.web.marshall.MarshallerResponseHolderModule
import com.faire.persistence.FakeTransactor
import com.faire.persistence.Transactor
import com.faire.secret_config_vars.SecretConfigVars
import com.faire.sessions.FakeSessionsClientModule
import com.faire.settings.FakeAudienceProfileLookupModule
import com.faire.settings.InvalidSettingsMementoException
import com.faire.settings.RealSettingsMementoFactory
import com.faire.settings.SettingsMementoFactory
import com.faire.settings.TestSettingsModule
import com.faire.settings.audience.TestAudienceProfileDynamoModule
import com.faire.settings.audience.TestAudienceProfileLookupCacheModule
import com.faire.tracer.TestTracerModule
import com.faire.vendor.amazon.TestAmazonKinesisModule
import com.faire.webserver.subdomains.FaireDirectBrandAliasProvider
import com.google.inject.Module
import com.google.inject.util.Modules
import misk.ApplicationInterceptor
import misk.MiskTestingServiceModule
import misk.testing.MockTracingBackendModule
import misk.web.WebConfig
import misk.web.WebServerTestingModule
import misk.web.exceptions.ExceptionMapperModule
import org.junit.jupiter.api.extension.AfterEachCallback

@TagProductArea(ProductArea.WEBSERVER)
class TestMiskCoreModule(
    private val autoRegisterSettings: Boolean = false,
    private val sessionsMode: MiskSessionsModule.SessionsMode = READ_WRITE_VIA_SESSIONS,
    private val webConfig: WebConfig = WebServerTestingModule.TESTING_WEB_CONFIG,
    private val useConcurrentMockTracer: Boolean = false,
) : KAbstractModule() {
    override fun configure() {
        install(WebServerTestingModule(webConfig))
        install(LatencyRecorderModule)
        install(MiskTestingServiceModule())
        install(MiskAuthenticationTokenSetterModule)
        install(FaireExecutorsModule())
        install(TestLoggingMonitorModule(FaireMiskLogMetadataEnhancer()))
        install(TestAwsRegionModule())
        install(ContainerTypeModule())

        install(FaireAuthModule())
        install(RequiresMfaModule())
        bind<MfaChallengeClient>().to<FakeMfaChallengeClient>()
        install(EncryptionModule)

        bind<SecretConfigVars>().to<FakeSecretConfigVars>()

        install(object : KAbstractModule() {
            override fun configure() {
                multibind<ApplicationInterceptor.Factory>().to<KinesisEventRecordingInterceptor.Factory>()
                multibind<ApplicationInterceptor.Factory>().to<ProductAreaInterceptor.Factory>()
            }
        })

        install(ExceptionMapperModule.create<EmptyResponseException, EmptyResponseExceptionMapper>())
        install(ExceptionMapperModule.create<InvalidSettingsMementoException, InvalidSettingsMementoExceptionMapper>())
        install(ExceptionMapperModule.create<SessionException, SessionExceptionMapper>())
        install(ExceptionMapperModule.create<IncorrectWriteModeException, IncorrectWriteModeExceptionMapper>())

        install(ActionScopedRequestInformationModule)
        install(ActionScopedDeadlineModule)
        install(WebActionSeedDataTransformerModule)

        install(
            object : Module by Modules.override(MiskSessionsModule(sessionsMode))
                .with(
                    object : KAbstractModule() {
                        override fun configure() {
                            install(FakeSessionsClientModule())
                            install(TestSessionsJwtModule())
                            install(TestCapabilitiesRegistryModule)
                        }
                    },
                ) {},
        )

        install(EventRecordKinesisRecorderModule)
        install(InitializingServiceModule<EventAuditKinesisRecorder>())

        install(TestClockModule())
        install(TestRandomsModule())

        install(TestAmazonKinesisModule)

        install(EmptySeedDataTransformerSetBinderModule)
        install(ActionScopedRequestInformationModule)

        install(ExceptionMapperModule.create<EmptyResponseException, EmptyResponseExceptionMapper>())

        install(FakeGeoIpModule)

        install(FakeEnvModule)
        bind<FakeEnv>().toInstance(FakeEnv())

        install(NoopLocalizationModule())

        // These are needed because GeoIpModule needs a CaffeineProvider.
        install(FakeCaffeineProviderModule(installWriteModeAdjudicator = false))
        if (useConcurrentMockTracer) {
            install(MockTracingBackendModule())
        } else {
            install(TestTracerModule)
        }
        install(BaseGsonTypeAdapterModule())
        install(MarshallerResponseHolderModule)

        bind<Transactor>().toInstance(FakeTransactor)

        bind<EventRecordFactory>().to<RealEventRecordFactory>()
        bind<FaireDirectBrandAliasProvider>().to<MiskFaireDirectBrandAliasProvider>()

        install(DeprecatedTestMetricsModule())
        install(TestMetricsModule)
        install(BrandHvhpFlagProviderModule)

        install(ActionScopedRequestContextModule)
        // These are needed by the SettingsMementoContext bound in ActionScopedRequestContextModule.
        bind<SettingsMementoFactory>().to<RealSettingsMementoFactory>()
        install(
            TestSettingsModule(
                includeSessionDataProvider = false,
                autoRegisterSettings = autoRegisterSettings,
                includeUrlBinding = false,
            ),
        )

        install(FakeAudienceProfileLookupModule)

        install(MiskActionScopedUrlBindingModule)
        install(MiskActionScopedHttpActionResourceNameModule)

        install(CoreUserLocationModule)
        install(TestAudienceProfileLookupCacheModule)
        install(TestAudienceProfileDynamoModule)
        install(ActionScopedOptionalCityResponseModule)

        // Binding this callback allows tests to hook into it for generic clean up, to prevent leaking state between tests
        multibind<AfterEachCallback>().to<ForTestsAutoCloser>()
    }
}
