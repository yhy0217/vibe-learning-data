package com.faire.misk.settings

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.http.httpHeadersOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.TestSessionDataProvider
import com.faire.core.session.TestSessionDataProviderModule
import com.faire.core.session.TestSessionDataProviderType
import com.faire.core.session.UserSession
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.settings.EdgeSettingAssignmentRecordingInterceptor.Companion.HEADER_NAME
import com.faire.misk.settings.EdgeSettingAssignmentRecordingInterceptor.Companion.HEADER_VALUE_SEPARATOR
import com.faire.misk.settings.EdgeSettingAssignmentRecordingInterceptorTest.AssignmentRecordingTestSetting.SETTING_FOR_EDGE
import com.faire.misk.settings.EdgeSettingAssignmentRecordingInterceptorTest.AssignmentRecordingTestSetting.SETTING_FOR_EDGE_2
import com.faire.misk.settings.EdgeSettingAssignmentRecordingInterceptorTest.AssignmentRecordingTestSetting.SETTING_NOT_FOR_EDGE
import com.faire.proto.data.BasicUser
import com.faire.proto.data.UserRole
import com.faire.settings.FakeSettingAssignmentRecorder
import com.faire.settings.TestSetting
import com.faire.settings.definitions.ExperimentSetting
import com.faire.settings.definitions.SettingIdentifierType
import com.faire.settings.definitions.SettingsFrameworkMetadata.SerializeToClient.EDGE
import com.faire.settings.definitions.SettingsFrameworkMetadata.SettingValueVisibility.PRIVATE
import com.faire.settings.definitions.collections.ObjectSettingsCollectionDefinition
import com.faire.settings.definitions.registry.bindSettingsCollections
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.ApplicationInterceptor
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Get
import misk.web.WebActionModule
import misk.web.actions.WebAction
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PATH = "/call/endpoint"
private const val DEFAULT_BUCKET = "bucket1"

@MiskTest(startService = true)
@TagProductArea(ProductArea.WEBSERVER)
internal class EdgeSettingAssignmentRecordingInterceptorTest {

    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var settingAssignmentRecorder: FakeSettingAssignmentRecorder

    private val brandUser = BasicUser(brandToken = "b_1234", roles = listOf(UserRole.MAKER))
    private val retailerUser = BasicUser(retailerToken = "r_1234", roles = listOf(UserRole.RETAILER))

    private val testHeaders = httpHeadersOf(
        HEADER_NAME to "${SETTING_FOR_EDGE.name}$HEADER_VALUE_SEPARATOR$DEFAULT_BUCKET",
    )

    @Test
    fun `all valid assignments in the headers can be recorded`() {
        val headers = testHeaders.newBuilder()
            .add(HEADER_NAME, "${SETTING_FOR_EDGE_2.name}${HEADER_VALUE_SEPARATOR}bucket2")
            .build()
        sessionDataProvider.set(retailerUser)
        endpointInvoker.invoke(PATH, headers = headers)

        var assignments = settingAssignmentRecorder.getAssignments(SETTING_FOR_EDGE)
        assertThat(assignments).hasSize(1)
        assertThat(assignments.first().identifier).isEqualTo(retailerUser.retailerToken)
        assertThat(assignments.first().bucketName).isEqualTo("default-$DEFAULT_BUCKET")

        assignments = settingAssignmentRecorder.getAssignments(SETTING_FOR_EDGE_2)
        assertThat(assignments).hasSize(1)
        assertThat(assignments.first().identifier).isEqualTo(retailerUser.retailerToken)
        assertThat(assignments.first().bucketName).isEqualTo("default-bucket2")
    }

    @Test
    fun `assignments are not recorded if session data is invalid`() {
        sessionDataProvider.set(brandUser)
        endpointInvoker.invoke(PATH, headers = testHeaders)

        // The identifier type of SETTING_FOR_EDGE is RetailerToken,
        // so the brand user should not be recorded
        val assignments = settingAssignmentRecorder.getAssignments(SETTING_FOR_EDGE)
        assertThat(assignments).isEmpty()
    }

    @Test
    fun `assignments are not recorded if setting doesn't serialize for edge`() {
        val headerValue = SETTING_NOT_FOR_EDGE.name +
            "$HEADER_VALUE_SEPARATOR$DEFAULT_BUCKET"
        val headers = httpHeadersOf(HEADER_NAME to headerValue)

        sessionDataProvider.set(retailerUser)
        endpointInvoker.invoke(PATH, headers = headers)

        val assignments = settingAssignmentRecorder.getAssignments(SETTING_NOT_FOR_EDGE)
        assertThat(assignments).isEmpty()
    }

    @Test
    fun `assignments are not recorded for malformed headers`() {
        val malformedHeaders = httpHeadersOf(
            // no separator
            HEADER_NAME to "${SETTING_FOR_EDGE.name}$DEFAULT_BUCKET",
            // no bucket
            HEADER_NAME to "${SETTING_FOR_EDGE.name}$HEADER_VALUE_SEPARATOR",
        )

        sessionDataProvider.set(retailerUser)
        endpointInvoker.invoke(PATH, headers = malformedHeaders)

        val assignments = settingAssignmentRecorder.getAssignments(SETTING_FOR_EDGE)
        assertThat(assignments).isEmpty()
    }

    @TestSetting
    private object AssignmentRecordingTestSetting : ObjectSettingsCollectionDefinition(ProductArea.TEST) {
        val SETTING_FOR_EDGE: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
            identifierType = SettingIdentifierType.RetailerToken,
            docs = "To test settings not in watchlist won't be recorded",
            defaultValue = false,
            defaultTestValue = false,
            notifyAfter = "9999-12-31",
            exposeToPages = exposeToPages(PRIVATE, EDGE),
        )

        val SETTING_FOR_EDGE_2: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
            identifierType = SettingIdentifierType.RetailerToken,
            docs = "To test settings not in watchlist won't be recorded",
            defaultValue = false,
            defaultTestValue = false,
            notifyAfter = "9999-12-31",
            exposeToPages = exposeToPages(PRIVATE, EDGE),
        )

        val SETTING_NOT_FOR_EDGE: ExperimentSetting<Boolean, Token<RETAILER>> by experiment(
            identifierType = SettingIdentifierType.RetailerToken,
            docs = "To test settings not in watchlist won't be recorded",
            defaultValue = false,
            defaultTestValue = false,
            notifyAfter = "9999-12-31",
        )
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            binder().bindSettingsCollections(AssignmentRecordingTestSetting)

            install(
                Modules.override(TestMiskCoreModule()).with(
                    TestSessionDataProviderModule(type = TestSessionDataProviderType.GLOBAL),
                ),
            )

            multibind<ApplicationInterceptor.Factory>().to<EdgeSettingAssignmentRecordingInterceptor.Factory>()

            install(WebActionModule.create<TestAction>())
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Get(PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            fun call(): String = "Hello, world"
        }
    }
}
