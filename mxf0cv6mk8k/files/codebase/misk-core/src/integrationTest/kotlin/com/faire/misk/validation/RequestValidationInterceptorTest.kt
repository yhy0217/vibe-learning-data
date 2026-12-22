package com.faire.misk.validation

import com.faire.api.ApiException
import com.faire.core.env.ServiceName
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.UserSession
import com.faire.core.wire.WireGsonFilterModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.validation.InputValidationRolloutSettings.INPUT_VALIDATION_MONITOR_ONLY
import com.faire.misk.validation.InputValidationRolloutSettings.INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.proto.data.UserRole
import com.faire.settings.SettingsMutator
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import com.faire.validation.annotations.DisableInputValidation
import com.faire.validation.annotations.EnableInputValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Post
import misk.web.RequestBody
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INPUT_SANITIZATION)
internal class RequestValidationInterceptorTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Inject
    private lateinit var validationExecutor: FakeValidationExecutor

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `validation is skipped when NONE is used`() {
        validationExecutor.throwValidationException = true
        assertThat(
            endpointInvoker.invoke(
                method = "POST",
                path = NO_VALIDATION_PATH,
                requestBody = "Test".toRequestBody(),
            ).body.string(),
        ).isEqualTo("Test")
        assertThat(TestWarningAppender.takeLastMessage()).isNull()
        validationExecutor.throwValidationException = false
        assertThat(
            endpointInvoker.invoke(
                method = "POST",
                path = NO_VALIDATION_PATH,
                requestBody = "Test".toRequestBody(),
            ).body.string(),
        ).isEqualTo("Test")
        assertThat(TestWarningAppender.takeLastMessage()).isNull()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `validation throws an exception when @EnableInputValidation is used`() {
        validationExecutor.throwValidationException = true
        assertThat(
            endpointInvoker.invoke(
                method = "POST",
                path = ENABLE_VALIDATION_PATH,
                requestBody = "Test".toRequestBody(),
            ).code,
        ).isEqualTo(400)

        validationExecutor.throwValidationException = false
        assertDoesNotThrow {
            assertThat(
                endpointInvoker.invoke(
                    method = "POST",
                    path = ENABLE_VALIDATION_PATH,
                    requestBody = "Test".toRequestBody(),
                ).body.string(),
            ).isEqualTo("Test")
        }
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `validation is skipped when @DisableInputValidation is used`() {
        validationExecutor.throwValidationException = true
        assertThat(
            endpointInvoker.invoke(
                method = "POST",
                path = DISABLE_VALIDATION_PATH,
                requestBody = "Test".toRequestBody(),
            ).body.string(),
        ).isEqualTo("Test")
        assertThat(TestWarningAppender.takeLastMessage()).isNull()
    }

    @Test
    @WithLogLevel(LogLevel.WARN)
    fun `validation throws an exception when ENFORCE is used`() {
        validationExecutor.throwValidationException = true
        assertThat(
            endpointInvoker.invoke(
                method = "POST",
                path = ENFORCE_VALIDATION_PATH,
                requestBody = "Test".toRequestBody(),
            ).code,
        ).isEqualTo(400)
        assertThat(TestWarningAppender.takeLastEntryContaining { it.message.contains("ValidationResultHandler") }).isNotNull()

        validationExecutor.throwValidationException = false
        assertDoesNotThrow {
            assertThat(
                endpointInvoker.invoke(
                    method = "POST",
                    path = ENFORCE_VALIDATION_PATH,
                    requestBody = "Test".toRequestBody(),
                ).body.string(),
            ).isEqualTo("Test")
            assertThat(TestWarningAppender.takeLastMessage()).isNull()
        }
    }

    @AfterEach
    fun restoreEnforcementDefaults() {
        settingsMutator.writeSingleValue(INPUT_VALIDATION_MONITOR_ONLY, false)
        settingsMutator.writeSingleValue(INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES, setOf())
    }

    @Test
    fun `validation does not reject when the service is in monitor mode`() {
        settingsMutator.writeSingleValue(INPUT_VALIDATION_MONITOR_ONLY, true)
        validationExecutor.throwValidationException = true

        assertRequestAccepted()
    }

    @Test
    fun `validation does not reject when the request message is in monitor mode`() {
        settingsMutator.writeSingleValue(
            INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES,
            setOf(REQUEST_BODY_TYPE_NAME),
        )
        validationExecutor.throwValidationException = true

        assertRequestAccepted()
    }

    @Test
    fun `validation still rejects a request message that is not in monitor mode`() {
        settingsMutator.writeSingleValue(
            INPUT_VALIDATION_MONITOR_ONLY_REQUEST_MESSAGES,
            setOf("SomeOtherRequest"),
        )
        validationExecutor.throwValidationException = true

        assertRequestRejected()
    }

    private fun assertRequestAccepted() {
        assertThat(postToEnableValidation().body.string()).isEqualTo("Test")
    }

    private fun assertRequestRejected() {
        assertThat(postToEnableValidation().code).isEqualTo(400)
    }

    private fun postToEnableValidation() = endpointInvoker.invoke(
        method = "POST",
        path = ENABLE_VALIDATION_PATH,
        requestBody = "Test".toRequestBody(),
    )

    private class TestModule : KAbstractModule() {
        override fun configure() {
            bind<ServiceName>().toInstance(ServiceName("test-service"))

            install(TestMiskCoreModule())

            install(WebActionModule.create<TestAction>())

            install(ValidationTestModule())

            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())

            install(object : WireGsonFilterModule() {})
        }

        @Singleton
        @TagProductArea(ProductArea.TEST)
        class TestAction @Inject constructor() : WebAction {
            @Post(NO_VALIDATION_PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            @DisableInputValidation
            fun noValidation(@RequestBody body: String): String {
                return body
            }

            @Post(ENFORCE_VALIDATION_PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            @EnableInputValidation
            fun enforceValidation(@RequestBody body: String): String {
                return body
            }

            @Post(ENABLE_VALIDATION_PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            @EnableInputValidation
            fun enableValidation(@RequestBody body: String): String {
                return body
            }

            @Post(DISABLE_VALIDATION_PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            @DisableInputValidation
            fun disableValidation(@RequestBody body: String): String {
                return body
            }
        }
    }
}

private const val NO_VALIDATION_PATH = "/no-validation"

private const val ENFORCE_VALIDATION_PATH = "/enforce-validation"

private const val ENABLE_VALIDATION_PATH = "/enable-validation"

private const val DISABLE_VALIDATION_PATH = "/disable-validation"

private const val REQUEST_BODY_TYPE_NAME = "String"
