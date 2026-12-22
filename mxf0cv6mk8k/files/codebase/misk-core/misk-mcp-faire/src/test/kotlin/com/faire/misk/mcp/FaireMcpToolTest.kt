package com.faire.misk.mcp

import com.faire.api.ApiException
import com.faire.api.isIllegalArgumentException
import com.faire.api.isInstanceOf
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.StaticProductAreaTagProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.addCommonMetadata
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.tags
import com.faire.proto.data.ApiError
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import misk.annotation.ExperimentalMiskApi
import misk.exceptions.BadGatewayException
import misk.exceptions.BadRequestException
import misk.exceptions.ClientClosedRequestException
import misk.exceptions.NotFoundException
import misk.exceptions.UnprocessableEntityException
import misk.exceptions.WebActionException
import misk.mcp.McpTool
import misk.mcp.StructuredMcpTool
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import org.slf4j.MDC

private const val SENSITIVE_MESSAGE = "Duplicate entry for key 'secrets.token'"

@OptIn(ExperimentalMiskApi::class)
@TagProductArea(ProductArea.AWS_INFRA)
internal class FaireMcpToolTest {
    @Serializable
    private data class SampleRequest(val query: String)

    @Serializable
    private data class SampleResponse(val answer: String)

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    private open class ReadStructuredTool(
        private val toThrow: Exception? = null,
    ) : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "read_structured",
        description = "Reads structured data.",
        readOnlyHint = true,
    ) {
        override fun execute(request: SampleRequest): ToolResult {
            if (toThrow != null) throw toThrow
            return ToolResult(SampleResponse(answer = request.query))
        }
    }

    private class SubclassReadStructuredTool(
        private val capturedMdcSnapshots: MutableList<Map<String, Any>> = mutableListOf(),
    ) : ReadStructuredTool() {
        override fun execute(request: SampleRequest): ToolResult {
            capturedMdcSnapshots.add(captureLogMetadata())
            return ToolResult(SampleResponse(answer = "subclass:${request.query}"))
        }
    }

    @TagProductArea(ProductArea.BRAND_MCP)
    private class WriteStructuredTool(
        private val events: MutableList<String>,
        private val toThrow: Exception? = null,
        private val capturedMdcSnapshots: MutableList<Map<String, Any>> = mutableListOf(),
    ) : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "write_structured",
        description = "Performs a guarded write.",
        readOnlyHint = false,
        destructiveHint = true,
        openWorldHint = true,
    ) {
        override fun execute(request: SampleRequest): ToolResult {
            events.add("execute:${request.query}")
            capturedMdcSnapshots.add(captureLogMetadata())
            if (toThrow != null) throw toThrow
            return ToolResult(SampleResponse(answer = "wrote:${request.query}"))
        }

        override fun handleException(request: SampleRequest, exception: Exception): ToolResult {
            capturedMdcSnapshots.add(captureLogMetadata())
            return if (exception is IllegalArgumentException) {
                failure("validation:${exception.message}")
            } else {
                super.handleException(request, exception)
            }
        }
    }

    private class DomainValidationException(message: String) : RuntimeException(message)

    @TagProductArea(ProductArea.BRAND_MCP)
    private class CustomClassifiedWriteTool(
        private val outcomes: MutableList<String>,
        private val toThrow: Exception,
    ) : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "custom_classified_write",
        description = "Classifies custom validation errors and records outcomes.",
        readOnlyHint = false,
        destructiveHint = false,
    ) {
        override fun execute(request: SampleRequest): ToolResult = throw toThrow

        override fun classifyForMcp(exception: Throwable): McpExceptionClassification {
            if (exception is DomainValidationException) {
                return McpExceptionClassification.CallerError("domain:${exception.message}")
            }
            return super.classifyForMcp(exception)
        }

        override fun handleException(request: SampleRequest, exception: Exception): ToolResult {
            val outcome = when (classifyForMcp(exception)) {
                is McpExceptionClassification.CallerError -> "caller_error"
                McpExceptionClassification.InternalError -> "internal_error"
            }
            outcomes.add(outcome)
            return super.handleException(request, exception)
        }
    }

    private class MissingProductAreaTool : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "missing_product_area",
        description = "Missing product area.",
        readOnlyHint = true,
    ) {
        override fun execute(request: SampleRequest): ToolResult = ToolResult(SampleResponse(answer = request.query))
    }

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    private class ContradictoryHintsTool : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "contradictory_hints",
        description = "Read-only and destructive.",
        readOnlyHint = true,
        destructiveHint = true,
    ) {
        override fun execute(request: SampleRequest): ToolResult = ToolResult(SampleResponse(answer = request.query))
    }

    @Test
    fun `structured read tool defaults idempotentHint to true and resolves schemas`() {
        val tool = ReadStructuredTool()

        with(tool) {
            assertThat(readOnlyHint).isTrue()
            assertThat(destructiveHint).isFalse()
            assertThat(idempotentHint).isTrue()
            assertThat(openWorldHint).isFalse()
        }

        val result = runBlocking { tool.handle(SampleRequest(query = "hello")) }
        assertThat((result as StructuredMcpTool.StructuredToolResult<*>).result)
            .isEqualTo(SampleResponse(answer = "hello"))
    }

    @Test
    fun `subclass inherits TagProductArea from superclass`() {
        val capturedSnapshots = mutableListOf<Map<String, Any>>()
        val subclassTool = SubclassReadStructuredTool(capturedMdcSnapshots = capturedSnapshots)

        val result = runBlocking { subclassTool.handle(SampleRequest(query = "hello")) }
        assertThat((result as StructuredMcpTool.StructuredToolResult<*>).result)
            .isEqualTo(SampleResponse(answer = "subclass:hello"))
        assertThat(capturedSnapshots).singleElement().satisfies(
            { metadata ->
                assertThat(metadata[LogMetadataKeys.PRODUCT_AREA]).isEqualTo("release-tool-mcp")
                assertThat(metadata[LogMetadataKeys.MCP_TOOL]).isEqualTo("read_structured")
            },
        )
    }

    @Test
    fun `write tool defaults idempotentHint to false and runs handleException hook`() {
        val events = mutableListOf<String>()
        val tool = WriteStructuredTool(events = events)

        with(tool) {
            assertThat(readOnlyHint).isFalse()
            assertThat(destructiveHint).isTrue()
            assertThat(idempotentHint).isFalse()
            assertThat(openWorldHint).isTrue()
        }

        val success = runBlocking { tool.handle(SampleRequest(query = "item-1")) }
        assertThat(success.isError).isFalse()
        assertThat(events).containsExactly("execute:item-1")

        val validationError = runBlocking {
            WriteStructuredTool(events = mutableListOf(), toThrow = IllegalArgumentException("bad sku"))
                .handle(SampleRequest(query = "item-2"))
        }
        assertThat(validationError.isError).isTrue()
        assertThat(validationError.singleText()).isEqualTo("validation:bad sku")
    }

    @Test
    fun `handle binds TagProductArea and mcp_tool into MDC and restores outer action context afterwards`() {
        LoggingMdc.withLoggingContext(ProductArea.RELEASE_TOOL.tags) {
            val capturedSnapshots = mutableListOf<Map<String, Any>>()
            val failingTool = WriteStructuredTool(
                events = mutableListOf(),
                toThrow = IllegalStateException(SENSITIVE_MESSAGE),
                capturedMdcSnapshots = capturedSnapshots,
            )

            val result = runBlocking { failingTool.handle(SampleRequest(query = "mdc-check")) }
            assertThat(result.isError).isTrue()

            assertThat(capturedSnapshots).hasSize(2).allSatisfy { metadata ->
                assertThat(metadata[LogMetadataKeys.PRODUCT_AREA]).isEqualTo("brand-mcp")
                assertThat(metadata[LogMetadataKeys.MCP_TOOL]).isEqualTo("write_structured")
            }

            assertThat(MDC.get(LogMetadataKeys.PRODUCT_AREA)).isEqualTo("release-tool")
            assertThat(MDC.get(LogMetadataKeys.MCP_TOOL)).isNull()
        }
    }

    @Test
    fun `default exception handler masks internal details with log reference while rethrowing CancellationException`() {
        val masked = runBlocking {
            WriteStructuredTool(events = mutableListOf(), toThrow = IllegalStateException(SENSITIVE_MESSAGE))
                .handle(SampleRequest(query = "item-3"))
        }

        assertThat(masked.isError).isTrue()
        assertThat(masked.singleText())
            .isEqualTo(
                "The write_structured tool failed with an unexpected internal error. " +
                    "Check server logs for details (mcp_tool=write_structured).",
            )

        LoggingMdc.withLoggingContext(
            mapOf(
                LoggingMdc.OPERATION_ID_KEY to "9d2f3f41b5",
                LogMetadataKeys.REQUEST_ID to "req-42",
                LogMetadataKeys.DATADOG_TRACE_ID to "4815162342",
            ),
        ) {
            val maskedWithMdc = runBlocking {
                WriteStructuredTool(events = mutableListOf(), toThrow = IllegalStateException(SENSITIVE_MESSAGE))
                    .handle(SampleRequest(query = "item-3-mdc"))
            }
            assertThat(maskedWithMdc.singleText())
                .isEqualTo(
                    "The write_structured tool failed with an unexpected internal error. " +
                        "Check server logs for details " +
                        "(mcp_tool=write_structured, op=9d2f3f41b5, http.request_id=req-42, dd.trace_id=4815162342).",
                )
        }

        LoggingMdc.withLoggingContext(
            mapOf(
                LoggingMdc.OPERATION_ID_KEY to "9d2f3f41b5",
                LogMetadataKeys.REQUEST_ID to "unsafe\nvalue",
                LogMetadataKeys.DATADOG_TRACE_ID to "0",
            ),
        ) {
            val maskedSanitized = runBlocking {
                WriteStructuredTool(events = mutableListOf(), toThrow = IllegalStateException(SENSITIVE_MESSAGE))
                    .handle(SampleRequest(query = "item-3-sanitized"))
            }
            assertThat(maskedSanitized.singleText())
                .isEqualTo(
                    "The write_structured tool failed with an unexpected internal error. " +
                        "Check server logs for details (mcp_tool=write_structured, op=9d2f3f41b5).",
                )
        }

        LoggingMdc.withLoggingContext(ProductArea.RELEASE_TOOL.tags) {
            assertThatThrownBy {
                runBlocking {
                    WriteStructuredTool(events = mutableListOf(), toThrow = CancellationException(SENSITIVE_MESSAGE))
                        .handle(SampleRequest(query = "item-4"))
                }
            }.isInstanceOf<CancellationException>()

            assertThat(MDC.get(LogMetadataKeys.PRODUCT_AREA)).isEqualTo("release-tool")
            assertThat(MDC.get(LogMetadataKeys.MCP_TOOL)).isNull()
        }
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("callerVisibleExceptions")
    fun `default exception handler surfaces caller-facing 4xx exceptions without logging throwable`(
        exception: Exception,
        expectedMessage: String,
    ) {
        TestInfoAppender.reset()
        TestErrorAppender.reset()
        Logger.addExternalLoggerFactory(TestInfoAppender.getFactory())
        Logger.addExternalLoggerFactory(TestErrorAppender.getFactory())

        assertThat(handleExceptionText(exception)).isEqualTo(expectedMessage)

        val logEntry = TestInfoAppender.takeLastEntryContaining { it.message == "MCP tool rejected request" }
        assertThat(logEntry).isNotNull()
        assertThat(logEntry!!.throwable).isNull()
        assertThat(logEntry.metadata).containsEntry("custom_log_details.toolName", "read_structured")
        assertThat(TestErrorAppender.takeLastEntryContaining { it.message == "MCP tool failed" }).isNull()
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("maskedExceptions")
    fun `default exception handler masks 5xx and upstream exceptions with log reference`(exception: Exception) {
        TestErrorAppender.reset()
        Logger.addExternalLoggerFactory(TestErrorAppender.getFactory())

        assertThat(handleExceptionText(exception))
            .isEqualTo(
                "The read_structured tool failed with an unexpected internal error. " +
                    "Check server logs for details (mcp_tool=read_structured).",
            )

        val logEntry = TestErrorAppender.takeLastEntryContaining { it.message == "MCP tool failed" }
        assertThat(logEntry).isNotNull()
        assertThat(logEntry!!.throwable).isSameAs(exception)
    }

    @Test
    fun `fails fast on contradictory hints or missing TagProductArea`() {
        assertThatThrownBy { ContradictoryHintsTool() }
            .isIllegalArgumentException(
                "MCP tool 'contradictory_hints' cannot set both readOnlyHint=true and destructiveHint=true",
            )

        assertThatThrownBy { MissingProductAreaTool() }
            .isIllegalArgumentException(
                "MCP tool 'MissingProductAreaTool' must declare @TagProductArea",
            )
    }

    @Test
    fun `subclasses can call and override classifyForMcp to inspect or extend exception classification`() {
        val outcomes = mutableListOf<String>()

        val apiCallerError = runBlocking {
            CustomClassifiedWriteTool(outcomes = outcomes, toThrow = ApiException.badRequest("bad input"))
                .handle(SampleRequest(query = "q1"))
        }
        val customCallerError = runBlocking {
            CustomClassifiedWriteTool(outcomes = outcomes, toThrow = DomainValidationException("missing sku"))
                .handle(SampleRequest(query = "q2"))
        }
        val internalError = runBlocking {
            CustomClassifiedWriteTool(outcomes = outcomes, toThrow = IllegalStateException(SENSITIVE_MESSAGE))
                .handle(SampleRequest(query = "q3"))
        }

        assertThat(outcomes).containsExactly("caller_error", "caller_error", "internal_error")
        assertThat(apiCallerError.singleText()).isEqualTo("bad input")
        assertThat(customCallerError.singleText()).isEqualTo("domain:missing sku")
        assertThat(internalError.singleText())
            .isEqualTo(
                "The custom_classified_write tool failed with an unexpected internal error. " +
                    "Check server logs for details (mcp_tool=custom_classified_write).",
            )
    }

    private fun handleExceptionText(exception: Exception): String {
        val result = runBlocking { ReadStructuredTool(toThrow = exception).handle(SampleRequest(query = "q")) }
        assertThat(result.isError).isTrue()
        return result.singleText()
    }

    private fun McpTool.ToolResult.singleText(): String {
        return ((this as McpTool.PromptToolResult).result.single() as TextContent).text
    }

    companion object {
        @JvmStatic
        fun callerVisibleExceptions(): List<Arguments> = listOf(
            Arguments.of(
                ApiException.notFound(message = "Project 'unknown' was not found."),
                "Project 'unknown' was not found.",
            ),
            Arguments.of(ApiException.badRequest("Invalid filter value."), "Invalid filter value."),
            Arguments.of(
                ApiException.unprocessableEntity("Commit history is unavailable."),
                "Commit history is unavailable.",
            ),
            Arguments.of(ApiException.conflict("Subscription already exists."), "Subscription already exists."),
            Arguments.of(ApiException.unauthorized("Authenticated caller required."), "Authenticated caller required."),
            Arguments.of(
                ApiException.upgradeRequired("Update the CLI to continue."),
                "Update the CLI to continue.",
            ),
            Arguments.of(NotFoundException("Release run r_123 does not exist."), "Release run r_123 does not exist."),
            Arguments.of(BadRequestException("At least one trigger is required."), "At least one trigger is required."),
            Arguments.of(UnprocessableEntityException("Unsupported environment."), "Unsupported environment."),
            Arguments.of(
                WebActionException(
                    code = 400,
                    responseBody = "Caller-safe response body.",
                    message = SENSITIVE_MESSAGE,
                ),
                "Caller-safe response body.",
            ),
            Arguments.of(ApiException.notFound(), "The read_structured tool rejected the request (HTTP 404)."),
            Arguments.of(ApiException.badRequest("   "), "The read_structured tool rejected the request (HTTP 400)."),
            Arguments.of(NotFoundException(), "The read_structured tool rejected the request (HTTP 404)."),
            Arguments.of(
                WebActionException(
                    code = 400,
                    responseBody = "   ",
                    message = SENSITIVE_MESSAGE,
                ),
                "The read_structured tool rejected the request (HTTP 400).",
            ),
        )

        @JvmStatic
        fun maskedExceptions(): List<Exception> = listOf(
            ApiException.serverError(SENSITIVE_MESSAGE),
            ApiException.serviceUnavailable(SENSITIVE_MESSAGE),
            ApiException.externalException(statusCode = 404, message = SENSITIVE_MESSAGE),
            ApiException.internalServiceException(ApiError(statusCode = 404, message = SENSITIVE_MESSAGE)),
            BadGatewayException(SENSITIVE_MESSAGE),
            ClientClosedRequestException(SENSITIVE_MESSAGE),
        )
    }
}

private fun captureLogMetadata(): Map<String, Any> {
    val metadata = mutableMapOf<String, Any>()
    addCommonMetadata(
        metadata = metadata,
        source = "DownstreamService",
        productArea = StaticProductAreaTagProvider.of(ProductArea.RELEASE_TOOL),
    )
    return metadata
}
