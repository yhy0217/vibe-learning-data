package com.faire.misk.settings

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.session.UserSession
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.settings.TestSettingCollection.TEST_SETTING
import com.faire.misk.web.BlockingInterceptor
import com.faire.proto.data.UserRole
import com.faire.settings.TestSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.definitions.registry.bindSettingsCollections
import com.faire.webserver.RecordSettingAccess
import com.faire.webserver.metrics.RecordedSettingAccessMetric
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.NetworkInterceptor
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.interceptors.BeforeContentEncoding
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SETTINGS)
internal class EndpointSettingAccessInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @BeforeEach
    fun setup() {
        sessionDataProvider.setRetailerUser()
    }

    @Test
    fun `annotated endpoints record metrics`() {
        callEndpoint("/api/recording")

        assertThatMetric(RecordedSettingAccessMetric).withLabelsFrom(ProductArea.TEST).withLabels(
            RecordedSettingAccessMetric.Labels.RESOURCE_NAME withValue "get_/api/recording",
            RecordedSettingAccessMetric.Labels.SETTING_NAME withValue TEST_SETTING.name,
            RecordedSettingAccessMetric.Labels.BUCKET_NAME withValue "default",
            RecordedSettingAccessMetric.Labels.IS_VALID withValue true,
        ).hasCountOf(1)
    }

    @Test
    fun `non-annotated endpoints do not record metrics`() {
        callEndpoint("/api/non-recording")

        assertThatMetric(RecordedSettingAccessMetric)
            .withAnyLabels()
            .recordedNoMetrics()
    }

    private fun callEndpoint(path: String) {
        endpointInvoker.invoke(path)
        BlockingInterceptor.INSTANCE.waitForCompletion()
    }
}

@TestSetting
private object TestSettingCollection : ObjectSettingsCollectionDefinition(ProductArea.TEST) {
    val TEST_SETTING: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
        identifierType = SettingIdentifierType.RetailerToken,
        docs = "docs",
        defaultValue = false,
        defaultTestValue = true,
        notifyAfter = "9876-12-12",
    )
}

private class TestModule : KAbstractModule() {
    override fun configure() {
        binder().bindSettingsCollections(TestSettingCollection)

        install(
            Modules.override(TestMiskCoreModule()).with(
                TestSessionDataProviderModule(type = TestSessionDataProviderType.GLOBAL),
            ),
        )

        multibind<NetworkInterceptor.Factory>(BeforeContentEncoding::class).to<BlockingInterceptor.Factory>()
        multibind<NetworkInterceptor.Factory>().to<EndpointSettingAccessInterceptor.Factory>()

        install(WebActionModule.create<TestAction>())
    }

    @Singleton
    @TagProductArea(ProductArea.TEST)
    class TestAction @Inject constructor() : WebAction {
        @Get("/api/recording")
        @UserSession(allowedRoles = [UserRole.ALL])
        @RecordSettingAccess("TEST_SETTING")
        fun recordingEndpoint(): String = "You did it!"

        @Get("/api/non-recording")
        @UserSession(allowedRoles = [UserRole.ALL])
        fun nonRecordingEndpoint(): String = "You did it!"
    }
}
