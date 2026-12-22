package com.faire.misk.mcp

import com.faire.api.BadRequestException
import com.faire.api.ConflictException
import com.faire.api.ForbiddenException
import com.faire.api.GoneException
import com.faire.api.MultipleBadRequestsException
import com.faire.api.MultipleNotFoundException
import com.faire.api.NotFoundException
import com.faire.api.PreconditionFailedException
import com.faire.api.RequestEntityTooLarge
import com.faire.api.TooManyRequestsException
import com.faire.api.UnauthorizedException
import com.faire.api.UnprocessableEntity
import com.faire.api.UpgradeRequiredException
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.LoggingMdc
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.logging.tags
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.CancellationException
import misk.annotation.ExperimentalMiskApi
import misk.exceptions.ClientClosedRequestException
import misk.exceptions.WebActionException
import misk.mcp.StructuredMcpTool
import kotlin.reflect.KClass

/**
 * Base class for Faire MCP tools that advertise a typed `@Serializable` [Resp] `outputSchema` via [StructuredMcpTool].
 *
 * Bridges `misk-mcp`'s `suspend` [handle] contract onto synchronous [execute] on the Misk request thread, binds the
 * tool's [TagProductArea] and [LogMetadataKeys.MCP_TOOL] into [LoggingMdc] for the duration of each tool call,
 * enforces consistent MCP tool hints, surfaces caller-facing 4xx domain/action exceptions as `isError = true` tool
 * results, and masks unexpected internal exceptions behind an internal-error [ToolResult] pointing to server logs with
 * a log reference.
 *
 * @property readOnlyHint MCP `ToolAnnotations.readOnlyHint`: `true` when the tool does not modify its target domain.
 * @property destructiveHint MCP `ToolAnnotations.destructiveHint`: `true` when a mutating tool may perform destructive
 *   updates rather than additive-only ones; cannot be `true` when [readOnlyHint] is `true`.
 * @property idempotentHint MCP `ToolAnnotations.idempotentHint`: `true` when repeating an identical call has no
 *   additional effect beyond the first call (defaults to [readOnlyHint]).
 * @property openWorldHint MCP `ToolAnnotations.openWorldHint`: `true` when the tool reaches external systems or
 *   services outside the server's closed local store, or `false` when bounded to local state.
 */
@OptIn(ExperimentalMiskApi::class)
abstract class FaireMcpTool<Req : Any, Resp : Any>(
    final override val name: String,
    final override val description: String,
    final override val readOnlyHint: Boolean,
    final override val destructiveHint: Boolean = false,
    final override val idempotentHint: Boolean = readOnlyHint,
    final override val openWorldHint: Boolean = false,
) : StructuredMcpTool<Req, Resp>() {
    init {
        require(!(readOnlyHint && destructiveHint)) {
            "MCP tool '$name' cannot set both readOnlyHint=true and destructiveHint=true"
        }
    }

    private val productArea: ProductArea = resolveToolProductArea(this::class)

    protected val logger: Logger = Logger.getLogger(Logger.getClassName(this::class.java.name), productArea)

    private val loggingContext: Map<String, String> = productArea.tags + (LogMetadataKeys.MCP_TOOL to name)

    protected abstract fun execute(request: Req): ToolResult

    protected open fun handleException(request: Req, exception: Exception): ToolResult {
        return when (val classification = classifyForMcp(exception)) {
            is McpExceptionClassification.CallerError -> {
                logger.info("MCP tool rejected request", CustomLogDetails.metadata("toolName" to name))
                failure(classification.message)
            }

            McpExceptionClassification.InternalError -> {
                logger.error(exception, "MCP tool failed", CustomLogDetails.metadata("toolName" to name))
                failure(internalErrorMessage(name))
            }
        }
    }

    /**
     * Classifies [exception] into a [McpExceptionClassification.CallerError] whose message is safe to return in the
     * MCP [ToolResult], or [McpExceptionClassification.InternalError] to mask behind the generic server-logs fallback.
     *
     * Subclasses overriding [handleException] can call this to align metrics or side effects with [FaireMcpTool]'s
     * error boundary, or override it to surface tool-specific domain validation exceptions.
     */
    protected open fun classifyForMcp(exception: Throwable): McpExceptionClassification {
        return when (exception) {
            is BadRequestException,
            is MultipleBadRequestsException,
            is UnauthorizedException,
            is ForbiddenException,
            is NotFoundException,
            is MultipleNotFoundException,
            is ConflictException,
            is GoneException,
            is PreconditionFailedException,
            is RequestEntityTooLarge,
            is UnprocessableEntity,
            is UpgradeRequiredException,
            is TooManyRequestsException,
            -> {
                val callerMessage = exception.message?.takeIf { it.isNotBlank() }
                    ?: "The $name tool rejected the request (HTTP ${exception.statusCode})."
                McpExceptionClassification.CallerError(callerMessage)
            }

            is WebActionException ->
                if (exception.isClientError && exception !is ClientClosedRequestException) {
                    val callerMessage = exception.responseBody.takeIf { it.isNotBlank() }
                        ?: "The $name tool rejected the request (HTTP ${exception.code})."
                    McpExceptionClassification.CallerError(callerMessage)
                } else {
                    McpExceptionClassification.InternalError
                }

            else -> McpExceptionClassification.InternalError
        }
    }

    final override suspend fun handle(input: Req): ToolResult {
        return LoggingMdc.withLoggingContext(loggingContext) {
            try {
                execute(input)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleException(input, e)
            }
        }
    }

    protected fun failure(message: String): ToolResult = ToolResult(TextContent(message), isError = true)

    /**
     * Whether [handleException] surfaces a thrown failure's message to the MCP caller or masks it behind an
     * internal-error fallback.
     */
    protected sealed interface McpExceptionClassification {
        data class CallerError(val message: String) : McpExceptionClassification

        data object InternalError : McpExceptionClassification
    }

    companion object {
        internal val EXECUTE_METHOD_NAME: String = FaireMcpTool<*, *>::execute.name
    }
}

private const val MAX_LOG_REFERENCE_LENGTH = 128
private const val UNSET_DATADOG_TRACE_ID = "0"

private fun internalErrorMessage(toolName: String): String {
    val mdc = LoggingMdc.saveLoggingContext().contextMap.orEmpty()
    val references = buildList {
        add("${LogMetadataKeys.MCP_TOOL}=$toolName")
        mdc[LoggingMdc.OPERATION_ID_KEY]?.toSafeLogReferenceValue()?.let { operationId ->
            add("${LoggingMdc.OPERATION_ID_KEY}=$operationId")
        }
        mdc[LogMetadataKeys.REQUEST_ID]?.toSafeLogReferenceValue()?.let { requestId ->
            add("${LogMetadataKeys.REQUEST_ID}=$requestId")
        }
        mdc[LogMetadataKeys.DATADOG_TRACE_ID]
            ?.takeIf { traceId -> traceId != UNSET_DATADOG_TRACE_ID }
            ?.toSafeLogReferenceValue()
            ?.let { traceId -> add("${LogMetadataKeys.DATADOG_TRACE_ID}=$traceId") }
    }
    return "The $toolName tool failed with an unexpected internal error. " +
        "Check server logs for details (${references.joinToString(", ")})."
}

private fun String.toSafeLogReferenceValue(): String? {
    return takeIf { value ->
        value.isNotEmpty() &&
            value.length <= MAX_LOG_REFERENCE_LENGTH &&
            value.all { ch -> ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '.' || ch == ':' }
    }
}

private fun resolveToolProductArea(toolClass: KClass<*>): ProductArea {
    val annotatedArea = generateSequence<Class<*>>(toolClass.java) { it.superclass }
        .takeWhile { it != Any::class.java }
        .firstNotNullOfOrNull { it.getDeclaredAnnotation(TagProductArea::class.java)?.area }
    return requireNotNull(annotatedArea) {
        "MCP tool '${toolClass.simpleName}' must declare @TagProductArea"
    }
}
