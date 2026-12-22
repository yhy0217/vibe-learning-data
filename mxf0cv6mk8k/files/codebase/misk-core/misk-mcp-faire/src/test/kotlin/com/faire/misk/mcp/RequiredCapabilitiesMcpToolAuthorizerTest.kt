@file:OptIn(ExperimentalMiskApi::class)

package com.faire.misk.mcp

import com.faire.api.hasRootCauseInstanceOf
import com.faire.api.isInstanceOf
import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Guice
import com.google.inject.ProvisionException
import io.modelcontextprotocol.kotlin.sdk.shared.AbstractTransport
import io.modelcontextprotocol.kotlin.sdk.shared.TransportSendOptions
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCError
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCResponse
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsResult
import io.modelcontextprotocol.kotlin.sdk.types.McpJson
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.prometheus.client.CollectorRegistry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import misk.MiskCaller
import misk.annotation.ExperimentalMiskApi
import misk.inject.keyOf
import misk.mcp.EmptyInput
import misk.mcp.McpServerModule
import misk.mcp.McpTool
import misk.mcp.McpToolAuthorizer
import misk.mcp.McpToolEmptyInput
import misk.mcp.McpToolModule
import misk.mcp.MiskMcpServer
import misk.mcp.config.McpConfig
import misk.mcp.config.McpServerConfig
import misk.metrics.v2.Metrics
import misk.scope.ActionScoped
import misk.web.HttpCall
import org.assertj.core.api.AbstractThrowableAssert
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.util.stream.Stream
import kotlin.reflect.KClass
import kotlin.reflect.KFunction

private const val SERVER_NAME = "faire-mcp-test"
private const val SERVER_VERSION = "1.0.0"

@TagProductArea(ProductArea.AWS_INFRA)
internal class RequiredCapabilitiesMcpToolAuthorizerTest {
    @Serializable
    data class SampleRequest(val query: String)

    @Serializable
    data class SampleResponse(val answer: String)

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    class UnrestrictedReadTool : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "unrestricted_read",
        description = "Read tool with no per-tool capabilities.",
        readOnlyHint = true,
    ) {
        override fun execute(request: SampleRequest): ToolResult = ToolResult(SampleResponse(answer = request.query))
    }

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    abstract class BaseReleaseReadTool(
        name: String,
        description: String,
    ) : FaireMcpTool<SampleRequest, SampleResponse>(
        name = name,
        description = description,
        readOnlyHint = true,
    ) {
        @RequiredCapabilities([CapabilityEnum.VIEW_RELEASE_TOOL])
        override fun execute(request: SampleRequest): ToolResult {
            return ToolResult(SampleResponse(answer = "read:${request.query}"))
        }
    }

    class RestrictedReadTool : BaseReleaseReadTool(
        name = "restricted_read",
        description = "Read tool requiring VIEW_RELEASE_TOOL.",
    ) {
        fun execute(dryRun: Boolean): ToolResult = ToolResult(SampleResponse(answer = "helper:$dryRun"))

        protected fun String.execute(request: SampleRequest): ToolResult {
            return ToolResult(SampleResponse(answer = "$this:${request.query}"))
        }
    }

    class ElevatedReadTool : BaseReleaseReadTool(
        name = "elevated_read",
        description = "Read tool unioning VIEW_RELEASE_TOOL floor with OPERATE_RELEASE_TOOL.",
    ) {
        @RequiredCapabilities([CapabilityEnum.OPERATE_RELEASE_TOOL])
        override fun execute(request: SampleRequest): ToolResult {
            return ToolResult(SampleResponse(answer = "elevated:${request.query}"))
        }
    }

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    abstract class GenericBaseTool<Req : Any>(
        name: String,
        description: String,
    ) : FaireMcpTool<Req, SampleResponse>(
        name = name,
        description = description,
        readOnlyHint = true,
    ) {
        @RequiredCapabilities([CapabilityEnum.VIEW_RELEASE_TOOL])
        override fun execute(request: Req): ToolResult = ToolResult(SampleResponse(answer = "generic:$request"))
    }

    class InheritedGenericTool : GenericBaseTool<SampleRequest>(
        name = "inherited_generic",
        description = "Inherits annotated generic execute(Req) without overriding.",
    )

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    abstract class GenericBaseWithExtraOverloadTool<Req : Any, Extra : CharSequence>(
        name: String,
        description: String,
    ) : FaireMcpTool<Req, SampleResponse>(
        name = name,
        description = description,
        readOnlyHint = true,
    ) {
        @RequiredCapabilities([CapabilityEnum.VIEW_RELEASE_TOOL])
        override fun execute(request: Req): ToolResult = ToolResult(SampleResponse(answer = "multi-generic:$request"))

        fun execute(extra: Extra): ToolResult = ToolResult(SampleResponse(answer = "helper:$extra"))
    }

    class InheritedMultiGenericTool : GenericBaseWithExtraOverloadTool<SampleRequest, String>(
        name = "inherited_multi_generic",
        description = "Inherits generic execute(Req) alongside an unrelated generic execute(Extra) helper.",
    )

    class ReannotatedGenericTool : GenericBaseTool<SampleRequest>(
        name = "reannotated_generic",
        description = "Overrides generic execute(Req) and unions capabilities.",
    ) {
        @RequiredCapabilities([CapabilityEnum.OPERATE_RELEASE_TOOL])
        override fun execute(request: SampleRequest): ToolResult {
            return ToolResult(SampleResponse(answer = "generic-elevated:${request.query}"))
        }
    }

    @TagProductArea(ProductArea.BRAND_MCP)
    class EmptyInputTool : FaireMcpTool<EmptyInput, SampleResponse>(
        name = "empty_input_read",
        description = "Empty-input FaireMcpTool gated on VIEW_BRAND_PROFILE.",
        readOnlyHint = true,
    ) {
        @RequiredCapabilities([CapabilityEnum.VIEW_BRAND_PROFILE])
        override fun execute(request: EmptyInput): ToolResult = ToolResult(SampleResponse(answer = "empty-ok"))
    }

    @TagProductArea(ProductArea.BRAND_MCP)
    class MultiCapabilityWriteTool : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "write_multi",
        description = "Write tool requiring both CONNECT_BRAND_MCP_WRITE and OPERATE_RELEASE_TOOL.",
        readOnlyHint = false,
        destructiveHint = true,
    ) {
        @RequiredCapabilities([CapabilityEnum.CONNECT_BRAND_MCP_WRITE, CapabilityEnum.OPERATE_RELEASE_TOOL])
        override fun execute(request: SampleRequest): ToolResult {
            return ToolResult(SampleResponse(answer = "wrote:${request.query}"))
        }
    }

    class RawMcpTool : McpToolEmptyInput() {
        override val name = "raw_tool"
        override val description = "Direct McpToolEmptyInput not extending FaireMcpTool."
        override val readOnlyHint = true

        override suspend fun handle(): ToolResult = ToolResult(TextContent("raw"))
    }

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    class UnannotatedWriteFaireTool : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "unannotated_write",
        description = "Write FaireMcpTool missing RequiredCapabilities on execute().",
        readOnlyHint = false,
    ) {
        override fun execute(request: SampleRequest): ToolResult = ToolResult(SampleResponse(answer = request.query))
    }

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    class EmptyCapabilitiesFaireTool : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "empty_caps",
        description = "Declares an empty @RequiredCapabilities([]) array on execute().",
        readOnlyHint = true,
    ) {
        @RequiredCapabilities([])
        override fun execute(request: SampleRequest): ToolResult = ToolResult(SampleResponse(answer = request.query))
    }

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    @RequiredCapabilities([CapabilityEnum.VIEW_RELEASE_TOOL])
    class ClassAnnotatedFaireTool : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "class_annotated",
        description = "Misplaces @RequiredCapabilities on the tool class.",
        readOnlyHint = true,
    ) {
        override fun execute(request: SampleRequest): ToolResult = ToolResult(SampleResponse(answer = request.query))
    }

    @RequiredCapabilities([CapabilityEnum.VIEW_RELEASE_TOOL])
    interface CapabilityMarkerInterface

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    class InterfaceAnnotatedFaireTool :
        FaireMcpTool<SampleRequest, SampleResponse>(
            name = "interface_annotated",
            description = "Implements an interface annotated with @RequiredCapabilities.",
            readOnlyHint = true,
        ),
        CapabilityMarkerInterface {
        override fun execute(request: SampleRequest): ToolResult = ToolResult(SampleResponse(answer = request.query))
    }

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    class MisplacedHandleExceptionFaireTool : FaireMcpTool<SampleRequest, SampleResponse>(
        name = "misplaced_handle_exception_caps",
        description = "Annotates handleException() instead of execute().",
        readOnlyHint = true,
    ) {
        override fun execute(request: SampleRequest): ToolResult = ToolResult(SampleResponse(answer = request.query))

        @RequiredCapabilities([CapabilityEnum.VIEW_RELEASE_TOOL])
        override fun handleException(request: SampleRequest, exception: Exception): ToolResult {
            return super.handleException(request, exception)
        }
    }

    class DroppedExecuteOverrideFaireTool : BaseReleaseReadTool(
        name = "dropped_execute_override",
        description = "Overrides execute() without re-declaring or extending RequiredCapabilities.",
    ) {
        override fun execute(request: SampleRequest): ToolResult = ToolResult(SampleResponse(answer = request.query))
    }

    class DroppedGenericExecuteOverrideFaireTool : GenericBaseTool<SampleRequest>(
        name = "dropped_generic_override",
        description = "Overrides generic execute(Req) without @RequiredCapabilities.",
    ) {
        override fun execute(request: SampleRequest): ToolResult = ToolResult(SampleResponse(answer = request.query))
    }

    class WrongExecuteOverloadFaireTool : BaseReleaseReadTool(
        name = "wrong_execute_overload",
        description = "Annotates an unrelated public 1-arg execute(Boolean) overload instead of execute(SampleRequest).",
    ) {
        @RequiredCapabilities([CapabilityEnum.OPERATE_RELEASE_TOOL])
        fun execute(dryRun: Boolean): ToolResult = ToolResult(SampleResponse(answer = dryRun.toString()))
    }

    @TagProductArea(ProductArea.RELEASE_TOOL_MCP)
    abstract class AnnotatedSingleArgExtraGenericOverloadBaseTool<Req : Any, Extra : CharSequence>(
        name: String,
        description: String,
    ) : FaireMcpTool<Req, SampleResponse>(
        name = name,
        description = description,
        readOnlyHint = true,
    ) {
        @RequiredCapabilities([CapabilityEnum.VIEW_RELEASE_TOOL])
        override fun execute(request: Req): ToolResult = ToolResult(SampleResponse(answer = "ok:$request"))

        @RequiredCapabilities([CapabilityEnum.OPERATE_RELEASE_TOOL])
        fun execute(extra: Extra): ToolResult = ToolResult(SampleResponse(answer = "bad:$extra"))
    }

    class WrongGenericExecuteOverloadFaireTool : AnnotatedSingleArgExtraGenericOverloadBaseTool<SampleRequest, String>(
        name = "wrong_generic_execute_overload",
        description = "Annotates an unrelated 1-arg generic execute(Extra) overload instead of execute(Req).",
    )

    class WrongExtensionExecuteOverloadFaireTool : BaseReleaseReadTool(
        name = "wrong_extension_execute_overload",
        description = "Annotates a member extension String.execute(SampleRequest) helper instead of execute(Req).",
    ) {
        @RequiredCapabilities([CapabilityEnum.OPERATE_RELEASE_TOOL])
        protected fun String.execute(request: SampleRequest): ToolResult {
            return ToolResult(SampleResponse(answer = "$this:${request.query}"))
        }
    }

    data class InvalidToolCase(
        val toolClass: KClass<out McpTool<*>>,
        val expectedMessage: String,
        val assertRootCauseType: (AbstractThrowableAssert<*, *>) -> AbstractThrowableAssert<*, *>,
    ) {
        override fun toString(): String = toolClass.simpleName ?: toolClass.toString()
    }

    @Test
    fun `tools list includes every tool while tools call enforces all RequiredCapabilities via FaireMcpModule`() {
        runBlocking<Unit> {
            val allTools = listOf(
                UnrestrictedReadTool::class,
                RestrictedReadTool::class,
                ElevatedReadTool::class,
                InheritedGenericTool::class,
                InheritedMultiGenericTool::class,
                ReannotatedGenericTool::class,
                EmptyInputTool::class,
                MultiCapabilityWriteTool::class,
            )

            val unauthenticatedServer = createServer(allTools, caller = null)
            assertThat(unauthenticatedServer.listToolNames()).containsExactlyInAnyOrder(
                "unrestricted_read",
                "restricted_read",
                "elevated_read",
                "inherited_generic",
                "inherited_multi_generic",
                "reannotated_generic",
                "empty_input_read",
                "write_multi",
            )
            assertThat(unauthenticatedServer.callStructuredAnswer("unrestricted_read", """{"query":"ping"}"""))
                .isEqualTo("ping")
            assertThat(unauthenticatedServer.callDenial("restricted_read", """{"query":"ping"}"""))
                .isEqualTo("Not authorized to call tool restricted_read")
            assertThat(unauthenticatedServer.callDenial("inherited_multi_generic", """{"query":"ping"}"""))
                .isEqualTo("Not authorized to call tool inherited_multi_generic")
            assertThat(unauthenticatedServer.callDenial("empty_input_read"))
                .isEqualTo("Not authorized to call tool empty_input_read")

            val viewerOnlyServer = createServer(allTools, caller = callerWith(listOf(CapabilityEnum.VIEW_RELEASE_TOOL)))
            assertThat(viewerOnlyServer.callStructuredAnswer("restricted_read", """{"query":"ok"}"""))
                .isEqualTo("read:ok")
            assertThat(viewerOnlyServer.callStructuredAnswer("inherited_generic", """{"query":"ok"}"""))
                .isEqualTo("generic:SampleRequest(query=ok)")
            assertThat(viewerOnlyServer.callStructuredAnswer("inherited_multi_generic", """{"query":"ok"}"""))
                .isEqualTo("multi-generic:SampleRequest(query=ok)")
            assertThat(viewerOnlyServer.callDenial("elevated_read", """{"query":"nope"}"""))
                .isEqualTo("Not authorized to call tool elevated_read")
            assertThat(viewerOnlyServer.callDenial("reannotated_generic", """{"query":"nope"}"""))
                .isEqualTo("Not authorized to call tool reannotated_generic")

            val operatorWithoutFloorServer = createServer(
                allTools,
                caller = callerWith(listOf(CapabilityEnum.OPERATE_RELEASE_TOOL)),
            )
            assertThat(operatorWithoutFloorServer.callDenial("elevated_read", """{"query":"nope"}"""))
                .isEqualTo("Not authorized to call tool elevated_read")
            assertThat(operatorWithoutFloorServer.callDenial("reannotated_generic", """{"query":"nope"}"""))
                .isEqualTo("Not authorized to call tool reannotated_generic")
            assertThat(operatorWithoutFloorServer.callDenial("write_multi", """{"query":"nope"}"""))
                .isEqualTo("Not authorized to call tool write_multi")

            val fullServer = createServer(
                allTools,
                caller = callerWith(
                    listOf(
                        CapabilityEnum.VIEW_RELEASE_TOOL,
                        CapabilityEnum.OPERATE_RELEASE_TOOL,
                        CapabilityEnum.CONNECT_BRAND_MCP_WRITE,
                        CapabilityEnum.VIEW_BRAND_PROFILE,
                    ),
                ),
            )
            assertThat(fullServer.callStructuredAnswer("elevated_read", """{"query":"ship"}"""))
                .isEqualTo("elevated:ship")
            assertThat(fullServer.callStructuredAnswer("reannotated_generic", """{"query":"ship"}"""))
                .isEqualTo("generic-elevated:ship")
            assertThat(fullServer.callStructuredAnswer("write_multi", """{"query":"ship"}"""))
                .isEqualTo("wrote:ship")
            assertThat(fullServer.callStructuredAnswer("empty_input_read"))
                .isEqualTo("empty-ok")
        }
    }

    @Test
    fun `unauthorized calls reject before decoding malformed arguments and record Unauthorized metric`() {
        runBlocking<Unit> {
            val registry = CollectorRegistry()
            val server = createServer(
                listOf(MultiCapabilityWriteTool::class),
                caller = callerWith(listOf(CapabilityEnum.CONNECT_BRAND_MCP_WRITE)),
                registry = registry,
            )

            assertThat(server.callDenial("write_multi", """{"query": 42}"""))
                .isEqualTo("Not authorized to call tool write_multi")
            assertThat(
                registry.getSampleValue(
                    "mcp_tool_handler_latency_count",
                    arrayOf("server_name", "server_version", "tool_name", "tool_outcome"),
                    arrayOf(SERVER_NAME, SERVER_VERSION, "write_multi", "Unauthorized"),
                ),
            ).isEqualTo(1.0)
        }
    }

    @Test
    fun `composes FaireMcpModule with additional McpToolAuthorizer factories and denies when any returns DENY`() {
        runBlocking<Unit> {
            val denyFactory = object : McpToolAuthorizer.Factory {
                override fun create(tool: McpTool<*>, handle: KFunction<*>): McpToolAuthorizer {
                    return object : McpToolAuthorizer {
                        override fun authorize(caller: MiskCaller?): McpToolAuthorizer.Decision {
                            return McpToolAuthorizer.Decision.DENY
                        }
                    }
                }
            }
            val allowFactory = object : McpToolAuthorizer.Factory {
                override fun create(tool: McpTool<*>, handle: KFunction<*>): McpToolAuthorizer {
                    return object : McpToolAuthorizer {
                        override fun authorize(caller: MiskCaller?): McpToolAuthorizer.Decision {
                            return McpToolAuthorizer.Decision.ALLOW
                        }
                    }
                }
            }

            val capabilitiesAllowedButCustomDenied = createServer(
                listOf(RestrictedReadTool::class),
                caller = callerWith(listOf(CapabilityEnum.VIEW_RELEASE_TOOL)),
                extraAuthorizerFactories = listOf(denyFactory),
            )
            assertThat(capabilitiesAllowedButCustomDenied.callDenial("restricted_read", """{"query":"ok"}"""))
                .isEqualTo("Not authorized to call tool restricted_read")

            val customAllowedButCapabilitiesDenied = createServer(
                listOf(RestrictedReadTool::class),
                caller = callerWith(listOf()),
                extraAuthorizerFactories = listOf(allowFactory),
            )
            assertThat(customAllowedButCapabilitiesDenied.callDenial("restricted_read", """{"query":"ok"}"""))
                .isEqualTo("Not authorized to call tool restricted_read")
        }
    }

    @ParameterizedTest
    @MethodSource("invalidToolCases")
    fun `server creation fails fast on non-FaireMcpTool or unannotated write or misplaced or dropped capabilities`(
        testCase: InvalidToolCase,
    ) {
        val thrown = assertThatThrownBy { createServer(listOf(testCase.toolClass), caller = null) }
            .isInstanceOf<ProvisionException>()
        testCase.assertRootCauseType(thrown)
            .hasRootCauseMessage(testCase.expectedMessage)
    }

    private fun callerWith(capabilities: List<CapabilityEnum>): MiskCaller {
        return MiskCaller(user = "alice", capabilities = capabilities.mapToSet { it.name })
    }

    private fun createServer(
        tools: List<KClass<out McpTool<*>>>,
        caller: MiskCaller?,
        registry: CollectorRegistry = CollectorRegistry(),
        extraAuthorizerFactories: List<McpToolAuthorizer.Factory> = listOf(),
    ): MiskMcpServer {
        val config = McpConfig(mapOf(SERVER_NAME to McpServerConfig(version = SERVER_VERSION)))
        val injector = Guice.createInjector(
            object : KAbstractModule() {
                override fun configure() {
                    install(McpServerModule.create(SERVER_NAME, config))
                    install(FaireMcpModule)
                    for (factory in extraAuthorizerFactories) {
                        multibind<McpToolAuthorizer.Factory>().toInstance(factory)
                    }
                    bind<Metrics>().toInstance(Metrics.factory(registry))
                    bind(keyOf<ActionScoped<MiskCaller?>>()).toInstance(ActionScoped.of(caller))
                    bind(keyOf<ActionScoped<HttpCall>>()).toInstance(
                        object : ActionScoped<HttpCall> {
                            override fun get(): HttpCall = error("HttpCall must not be resolved in unit test")
                        },
                    )
                    for (tool in tools) {
                        install(McpToolModule.create(tool, groupAnnotationClass = null))
                    }
                }
            },
        )
        return injector.getInstance(MiskMcpServer::class.java)
    }

    companion object {
        @JvmStatic
        fun invalidToolCases(): Stream<InvalidToolCase> = Stream.of(
            InvalidToolCase(
                toolClass = RawMcpTool::class,
                expectedMessage =
                "MCP tool 'raw_tool' (${RawMcpTool::class.qualifiedName}) must extend FaireMcpTool",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalArgumentException>() },
            ),
            InvalidToolCase(
                toolClass = UnannotatedWriteFaireTool::class,
                expectedMessage = "Non-read-only MCP tool 'unannotated_write' must declare @RequiredCapabilities on execute()",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalArgumentException>() },
            ),
            InvalidToolCase(
                toolClass = EmptyCapabilitiesFaireTool::class,
                expectedMessage = "@RequiredCapabilities on EmptyCapabilitiesFaireTool.execute() must declare at least one capability",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalStateException>() },
            ),
            InvalidToolCase(
                toolClass = ClassAnnotatedFaireTool::class,
                expectedMessage = "@RequiredCapabilities on ClassAnnotatedFaireTool must be placed on execute(), not on the class",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalStateException>() },
            ),
            InvalidToolCase(
                toolClass = InterfaceAnnotatedFaireTool::class,
                expectedMessage = "@RequiredCapabilities on CapabilityMarkerInterface must be placed on execute(), not on the class",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalStateException>() },
            ),
            InvalidToolCase(
                toolClass = MisplacedHandleExceptionFaireTool::class,
                expectedMessage =
                "@RequiredCapabilities on MisplacedHandleExceptionFaireTool.handleException() must be placed on execute()",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalStateException>() },
            ),
            InvalidToolCase(
                toolClass = DroppedExecuteOverrideFaireTool::class,
                expectedMessage =
                "DroppedExecuteOverrideFaireTool.execute() drops @RequiredCapabilities from BaseReleaseReadTool",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalStateException>() },
            ),
            InvalidToolCase(
                toolClass = DroppedGenericExecuteOverrideFaireTool::class,
                expectedMessage =
                "DroppedGenericExecuteOverrideFaireTool.execute() drops @RequiredCapabilities from GenericBaseTool",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalStateException>() },
            ),
            InvalidToolCase(
                toolClass = WrongExecuteOverloadFaireTool::class,
                expectedMessage =
                "@RequiredCapabilities on WrongExecuteOverloadFaireTool.execute() must be placed on execute()",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalStateException>() },
            ),
            InvalidToolCase(
                toolClass = WrongGenericExecuteOverloadFaireTool::class,
                expectedMessage =
                "@RequiredCapabilities on AnnotatedSingleArgExtraGenericOverloadBaseTool.execute() must be placed on execute()",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalStateException>() },
            ),
            InvalidToolCase(
                toolClass = WrongExtensionExecuteOverloadFaireTool::class,
                expectedMessage =
                "@RequiredCapabilities on WrongExtensionExecuteOverloadFaireTool.execute() must be placed on execute()",
                assertRootCauseType = { it.hasRootCauseInstanceOf<IllegalStateException>() },
            ),
        )
    }
}

private suspend fun MiskMcpServer.listToolNames(): List<String> {
    val response = exchange("""{"jsonrpc":"2.0","id":1,"method":"tools/list"}""") as JSONRPCResponse
    return (response.result as ListToolsResult).tools.map { it.name }
}

private suspend fun MiskMcpServer.callTool(name: String, arguments: String = "{}"): CallToolResult {
    val request =
        """{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"$name","arguments":$arguments}}"""
    return (exchange(request) as JSONRPCResponse).result as CallToolResult
}

private suspend fun MiskMcpServer.callStructuredAnswer(name: String, arguments: String = "{}"): String {
    val result = callTool(name, arguments)
    assertThat(result.isError).describedAs(result.toString()).isFalse()
    val structured = result.structuredContent as JsonObject
    return structured.getValue("answer").jsonPrimitive.content
}

private suspend fun MiskMcpServer.callDenial(name: String, arguments: String = "{}"): String {
    val result = callTool(name, arguments)
    assertThat(result.isError).describedAs(result.toString()).isTrue()
    return (result.content.single() as TextContent).text
}

private suspend fun MiskMcpServer.exchange(request: String): JSONRPCMessage {
    val transport = InMemoryTransport()
    val session = createSession(transport)
    try {
        return transport.receive(McpJson.decodeFromString<JSONRPCMessage>(request))
    } finally {
        session.close()
    }
}

private class InMemoryTransport : AbstractTransport() {
    private val responses = mutableListOf<JSONRPCMessage>()

    override suspend fun start() = Unit

    override suspend fun send(message: JSONRPCMessage, options: TransportSendOptions?) {
        responses += message
    }

    override suspend fun close() {
        invokeOnCloseCallback()
    }

    suspend fun receive(request: JSONRPCMessage): JSONRPCMessage {
        _onMessage(request)
        return responses.single { it is JSONRPCResponse || it is JSONRPCError }
    }
}
