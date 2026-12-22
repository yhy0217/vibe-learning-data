package com.faire.misk.validation

import com.faire.api.ApiException
import com.faire.core.env.ServiceName
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.UserSession
import com.faire.core.wire.WireGsonFilterModule
import com.faire.misk.TestEndpointInvoker
import com.faire.misk.TestMiskCoreModule
import com.faire.misk.core.test.GetGrpcTestResponse
import com.faire.misk.core.test.GrpcTestValidationServiceClient
import com.faire.misk.core.test.TestValidationServiceTestRpcValidationEnforceBlockingServer
import com.faire.misk.core.test.TestValidationServiceTestRpcValidationNoneBlockingServer
import com.faire.misk.web.exception.MiskApiExceptionMapper
import com.faire.owned_tokens.SimpleFakeOwnedTokenHandlerServiceModule
import com.faire.proto.data.UserRole
import com.faire.validation.annotations.DisableInputValidation
import com.faire.validation.annotations.EnableInputValidation
import com.squareup.wire.GrpcException
import faire.validation.TestNestedMessageWithValidation
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebActionModule
import misk.web.actions.WebAction
import misk.web.exceptions.ExceptionMapperModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/**
 * Integration test that proves RPC calls work with the validation framework.
 * This tests the enhancement made to RequestValidationInterceptor to support gRPC dispatch mechanisms.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.INPUT_SANITIZATION)
internal class RpcValidationIntegrationTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var endpointInvoker: TestEndpointInvoker

    @Test
    fun `RPC validation is skipped when NONE mode is used, even with invalid data`() {
        val client = GrpcTestValidationServiceClient(endpointInvoker.buildGrpcClient())
        val response = client.TestRpcValidationNone().executeBlocking(createInvalidMessage())

        assertThat(response).isEqualTo(createSuccessResponse("NONE"))
    }

    @Test
    fun `RPC validation passes for valid data in ENFORCE mode`() {
        val client = GrpcTestValidationServiceClient(endpointInvoker.buildGrpcClient())
        val response = client.TestRpcValidationEnforce().executeBlocking(createValidMessage())

        assertThat(response).isEqualTo(createSuccessResponse("ENFORCE"))
    }

    @Test
    fun `RPC validation framework detects validation errors and throws BadRequestException in ENFORCE mode`() {
        val client = GrpcTestValidationServiceClient(endpointInvoker.buildGrpcClient())
        val call = client.TestRpcValidationEnforce()

        val exception = assertThrows<GrpcException> {
            call.executeBlocking(createInvalidMessage())
        }

        assertThat(exception.message).contains("grpc-status=3")
        assertThat(exception.message).contains("Bad Request")
    }

    @Test
    fun `RPC validation works with empty message objects`() {
        val client = GrpcTestValidationServiceClient(endpointInvoker.buildGrpcClient())

        val emptyMessage = TestNestedMessageWithValidation(
            title = null,
            description = null,
            primaryContact = null,
        )

        val call = client.TestRpcValidationEnforce()
        val exception = assertThrows<GrpcException> {
            call.executeBlocking(emptyMessage)
        }

        assertThat(exception.message).contains("grpc-status=3")
        assertThat(exception.message).contains("Bad Request")
    }

    private fun createValidMessage(): TestNestedMessageWithValidation {
        return TestNestedMessageWithValidation(
            title = "Valid Title",
            description = "This is a valid description that meets the minimum length requirements.",
            primaryContact = TestNestedMessageWithValidation.NestedContact(
                name = "John Doe",
                email = "john@example.com",
            ),
        )
    }

    private fun createInvalidMessage(): TestNestedMessageWithValidation {
        return TestNestedMessageWithValidation(
            title = null,
            description = "Valid description for testing",
            primaryContact = TestNestedMessageWithValidation.NestedContact(
                name = "John Doe",
                email = "john@example.com",
            ),
        )
    }

    private fun createSuccessResponse(mode: String): GetGrpcTestResponse {
        return GetGrpcTestResponse(
            id = 200L,
            name = "RPC validation $mode test passed",
            active = true,
        )
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            bind<ServiceName>().toInstance(ServiceName("rpc-test"))

            install(TestMiskCoreModule())

            install(WebActionModule.create<TestRpcValidationAction>())

            // Install the real validation module (not the fake one)
            install(ValidationModule())

            install(StringTranslatorModule)

            install(SimpleFakeOwnedTokenHandlerServiceModule())

            install(ExceptionMapperModule.create<ApiException, MiskApiExceptionMapper>())

            install(object : WireGsonFilterModule() {})
        }

        @Singleton
        @TagProductArea(ProductArea.INPUT_SANITIZATION)
        class TestRpcValidationAction @Inject constructor() :
            WebAction,
            TestValidationServiceTestRpcValidationNoneBlockingServer,
            TestValidationServiceTestRpcValidationEnforceBlockingServer {

            @UserSession(allowedRoles = [UserRole.ALL])
            @DisableInputValidation
            override fun TestRpcValidationNone(request: TestNestedMessageWithValidation): GetGrpcTestResponse {
                return GetGrpcTestResponse(
                    id = 200L,
                    name = "RPC validation NONE test passed",
                    active = true,
                )
            }

            @UserSession(allowedRoles = [UserRole.ALL])
            @EnableInputValidation
            override fun TestRpcValidationEnforce(request: TestNestedMessageWithValidation): GetGrpcTestResponse {
                return GetGrpcTestResponse(
                    id = 200L,
                    name = "RPC validation ENFORCE test passed",
                    active = true,
                )
            }
        }
    }
}
