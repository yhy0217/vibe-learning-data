package com.faire.misk.validation

import com.faire.api.ApiException
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.UserSession
import com.faire.core.wire.WireGsonFilterModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.owned_tokens.SimpleFakeOwnedTokenHandlerServiceModule
import com.faire.proto.data.UserRole
import com.faire.validation.annotations.DisableInputValidation
import com.faire.validation.annotations.EnableInputValidation
import faire.validation.TestNestedMessageWithValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.Post
import misk.web.RequestBody
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Integration test that validates the input validation framework is properly integrated
 * with the Misk framework and working correctly.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.VALIDATION)
internal class ValidationFrameworkIntegrationTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `validation is skipped when NONE mode is used - even with invalid data`() {
        val invalidMessage = createInvalidMessage()
        val protoBytes = invalidMessage.encode()

        val response = endpointInvoker.invoke(
            method = "POST",
            path = NO_VALIDATION_PATH,
            requestBody = protoBytes.toRequestBody("application/x-protobuf".toMediaType()),
        )

        // Should succeed despite invalid data when validation is NONE
        assertThat(response.code).isEqualTo(200)
    }

    @Test
    fun `validation passes for valid data in ENFORCE mode`() {
        val validMessage = createValidMessage()
        val protoBytes = validMessage.encode()

        val response = endpointInvoker.invoke(
            method = "POST",
            path = ENFORCE_VALIDATION_PATH,
            requestBody = protoBytes.toRequestBody("application/x-protobuf".toMediaType()),
        )

        // Should succeed with valid data
        assertThat(response.code).isEqualTo(200)
    }

    @Test
    fun `validation framework detects validation errors and returns 400 in ENFORCE mode`() {
        // Simple invalid message - just needs to trigger validation to prove framework integration
        val invalidMessage = TestNestedMessageWithValidation(
            title = null, // Required field missing - simple test case
            description = "Valid description that meets all requirements for framework testing",
            primaryContact = TestNestedMessageWithValidation.NestedContact(
                name = "John Doe",
                email = "john@example.com",
            ),
        )
        val protoBytes = invalidMessage.encode()

        val response = endpointInvoker.invoke(
            method = "POST",
            path = ENFORCE_VALIDATION_PATH,
            requestBody = protoBytes.toRequestBody("application/x-protobuf".toMediaType()),
        )

        // Framework should catch validation error and return 400
        assertThat(response.code).isEqualTo(400)
    }

    @Test
    fun `validation framework returns translated error messages in HTTP responses`() {
        val invalidMessage = TestNestedMessageWithValidation(
            title = null, // Required field missing - will trigger validation.field.required
            description = "Valid description for translation testing",
            primaryContact = TestNestedMessageWithValidation.NestedContact(
                name = "John Doe",
                email = "john@example.com",
            ),
        )
        val protoBytes = invalidMessage.encode()

        val response = endpointInvoker.invoke(
            method = "POST",
            path = ENFORCE_VALIDATION_PATH,
            requestBody = protoBytes.toRequestBody("application/x-protobuf".toMediaType()),
        )

        // Should return 400 with translated error message
        assertThat(response.code).isEqualTo(400)

        val responseBody = response.body.string()
        assertThat(responseBody).isNotNull()

        // Verify the response contains actual translated text, not just localization keys
        // This ensures the full translation pipeline works end-to-end
        assertThat(responseBody)
            .contains("Field is required") // Real English translation of validation.field.required
            .doesNotContain("validation.field.required") // Should not contain raw localization keys
            .contains("TestNestedMessageWithValidation") // Should contain the message name for context
    }

    @Test
    fun `validation framework uses translation framework and does not expose raw localization keys`() {
        val invalidMessage = TestNestedMessageWithValidation(
            title = null, // Required field missing - will trigger validation.field.required
            description = "Valid description for translation testing",
            primaryContact = TestNestedMessageWithValidation.NestedContact(
                name = "Test User",
                email = "test@example.com",
            ),
        )
        val protoBytes = invalidMessage.encode()

        val response = endpointInvoker.invoke(
            method = "POST",
            path = ENFORCE_VALIDATION_PATH,
            requestBody = protoBytes.toRequestBody("application/x-protobuf".toMediaType()),
        )

        // Should return 400 with translated error message
        assertThat(response.code).isEqualTo(400)

        val responseBody = response.body.string()
        assertThat(responseBody).isNotNull()

        // Verify the response contains actual translated text (English in test environment)
        // and does not expose raw localization keys
        assertThat(responseBody)
            .contains("Field is required") // Translated text (English in test environment)
            .contains("Validation failed") // Translated text for validation.failed
            .doesNotContain("validation.field.required") // Should not contain raw localization keys
            .doesNotContain("validation.failed") // Should not contain raw localization keys
            .contains("TestNestedMessageWithValidation") // Should contain the message name for context
    }

    private fun createValidMessage(): TestNestedMessageWithValidation {
        // Minimal valid message that satisfies validation requirements
        return TestNestedMessageWithValidation(
            title = "Valid Title",
            description = "This is a valid description that meets the minimum length requirements for testing the validation framework integration.",
            primaryContact = TestNestedMessageWithValidation.NestedContact(
                name = "John Doe",
                email = "john@example.com",
            ),
        )
    }

    private fun createInvalidMessage(): TestNestedMessageWithValidation {
        // Simple invalid message - minimal case to trigger validation
        return TestNestedMessageWithValidation(
            title = null, // Required field missing - enough to test framework integration
            description = "Valid description for framework testing",
            primaryContact = TestNestedMessageWithValidation.NestedContact(
                name = "John Doe",
                email = "john@example.com",
            ),
        )
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            install(TestMiskCoreModule())

            install(WebActionModule.create<ValidationTestAction>())

            install(ValidationModule())

            install(StringTranslatorModule)

            install(SimpleFakeOwnedTokenHandlerServiceModule())

            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())

            install(object : WireGsonFilterModule() {})
        }

        @Singleton
        @TagProductArea(ProductArea.VALIDATION)
        class ValidationTestAction @Inject constructor() : WebAction {
            @Post(NO_VALIDATION_PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            @DisableInputValidation
            fun noValidation(
                @Suppress("UNUSED_PARAMETER") @RequestBody message: TestNestedMessageWithValidation,
            ): String {
                return "success"
            }

            @Post(ENFORCE_VALIDATION_PATH)
            @UserSession(allowedRoles = [UserRole.ALL])
            @EnableInputValidation
            fun enforceValidation(
                @Suppress("UNUSED_PARAMETER") @RequestBody message: TestNestedMessageWithValidation,
            ): String {
                return "success"
            }
        }
    }
}

private const val NO_VALIDATION_PATH = "/validation-test/no-validation"
private const val ENFORCE_VALIDATION_PATH = "/validation-test/enforce-validation"
