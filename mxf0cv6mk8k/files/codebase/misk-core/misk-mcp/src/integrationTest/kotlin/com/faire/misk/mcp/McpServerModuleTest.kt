package com.faire.misk.mcp

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import io.modelcontextprotocol.kotlin.sdk.types.JSONRPCMessage
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton
import kotlinx.coroutines.channels.SendChannel
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import misk.MiskCaller
import misk.MiskTestingServiceModule
import misk.annotation.ExperimentalMiskApi
import misk.mcp.McpPromptModule
import misk.mcp.McpServerModule
import misk.mcp.McpTool
import misk.mcp.McpToolEmptyInput
import misk.mcp.McpToolModule
import misk.mcp.StructuredMcpTool
import misk.mcp.action.McpPost
import misk.mcp.action.McpStreamManager
import misk.mcp.action.handleMessage
import misk.mcp.config.McpConfig
import misk.mcp.config.McpIconConfig
import misk.mcp.config.McpServerConfig
import misk.scope.ActionScoped
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.Authenticated
import misk.security.authz.MiskCallerAuthenticator
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.HttpCall
import misk.web.RequestBody
import misk.web.WebActionModule
import misk.web.WebServerTestingModule
import misk.web.actions.WebAction
import misk.web.jetty.JettyService
import misk.web.sse.ServerSentEvent
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@OptIn(ExperimentalMiskApi::class)
@MiskTest(startService = true)
@TagProductArea(ProductArea.AWS_INFRA)
internal class McpServerModuleTest {
    @MiskTestModule
    private val module = TestModule()

    @Inject
    private lateinit var jetty: JettyService

    @Test
    fun `initialize advertises tool and prompt capabilities`() {
        val result = rpc(
            """
            {"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {
              "protocolVersion": "2025-06-18", "capabilities": {}, "clientInfo": {"name": "test", "version": "1"}
            }}
            """.trimIndent(),
        )

        val serverInfo = result.getValue("serverInfo").jsonObject
        assertThat(serverInfo.getValue("name").jsonPrimitive.content).isEqualTo(SERVER_NAME)
        assertThat(serverInfo.keys).doesNotContain("icons")
        assertThat(result.getValue("capabilities").jsonObject.keys).contains("tools", "prompts")
    }

    @Test
    fun `initialize returns configured server icons`() {
        val result = rpc(
            """
            {"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {
              "protocolVersion": "2025-11-25", "capabilities": {}, "clientInfo": {"name": "test", "version": "1"}
            }}
            """.trimIndent(),
            path = "/icons/mcp",
        )

        val serverInfo = result.getValue("serverInfo").jsonObject
        assertThat(serverInfo.getValue("name").jsonPrimitive.content).isEqualTo(ICON_SERVER_NAME)
        assertThat(serverInfo.getValue("icons").jsonArray).containsExactly(
            buildJsonObject {
                put("src", "https://example.com/icon-light.png")
                put("mimeType", "image/png")
                putJsonArray("sizes") {
                    add("48x48")
                    add("96x96")
                }
                put("theme", "light")
            },
            buildJsonObject {
                put("src", "https://example.com/icon-dark.svg")
                put("mimeType", "image/svg+xml")
                putJsonArray("sizes") { add("any") }
                put("theme", "dark")
            },
        )
    }

    @Test
    fun `tools list exposes input and output schemas`() {
        val echo = listTools().getValue(ECHO_TOOL_NAME)

        assertThat(echo.getValue("inputSchema").jsonObject.getValue("properties").jsonObject.keys).containsExactly("text")
        assertThat(echo.getValue("outputSchema").jsonObject.getValue("properties").jsonObject.keys)
            .containsExactly("echoed")
    }

    @Test
    fun `tool title defaults to its name`() {
        val annotations = listTools().getValue(ECHO_TOOL_NAME).getValue("annotations").jsonObject

        assertThat(annotations.getValue("title").jsonPrimitive.content).isEqualTo(ECHO_TOOL_NAME)
    }

    @Test
    fun `tools call returns structured content`() {
        val result = rpc(
            """
            {"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": "$ECHO_TOOL_NAME", "arguments": {"text": "hi"}}}
            """.trimIndent(),
        )

        assertThat(result.getValue("structuredContent").jsonObject.getValue("echoed").jsonPrimitive.content)
            .isEqualTo("echo:hi")
    }

    @Test
    fun `tools call without arguments runs a no-input tool`() {
        val result = rpc("""{"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": "$PING_TOOL_NAME"}}""")

        assertThat(result["isError"]?.jsonPrimitive?.content).isNotEqualTo("true")
        assertThat(result.singleTextContent()).isEqualTo("pong")
    }

    @Test
    fun `tools call enforces Authenticated and AccessAnnotationEntry while tools list lists every tool`() {
        assertThat(listTools().keys).containsExactlyInAnyOrder(
            ECHO_TOOL_NAME,
            PING_TOOL_NAME,
            ADMIN_TOOL_NAME,
            AUTHENTICATED_TOOL_NAME,
            CUSTOM_ACCESS_TOOL_NAME,
        )

        val deniedCall = rpc(
            """{"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": "$ADMIN_TOOL_NAME"}}""",
        )
        assertThat(deniedCall.getValue("isError").jsonPrimitive.content).isEqualTo("true")
        assertThat(deniedCall.singleTextContent())
            .isEqualTo("Not authorized to call tool $ADMIN_TOOL_NAME")

        val deniedCustomCall = rpc(
            """{"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": "$CUSTOM_ACCESS_TOOL_NAME"}}""",
            capabilitiesHeader = ADMIN_CAPABILITY,
        )
        assertThat(deniedCustomCall.singleTextContent()).isEqualTo("Not authorized to call tool $CUSTOM_ACCESS_TOOL_NAME")

        val allowedCall = rpc(
            """
            {"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": "$ADMIN_TOOL_NAME", "arguments": {"target": "prod"}}}
            """.trimIndent(),
            capabilitiesHeader = ADMIN_CAPABILITY,
        )
        assertThat(allowedCall["isError"]?.jsonPrimitive?.content).isNotEqualTo("true")
        assertThat(allowedCall.singleTextContent()).isEqualTo("locked:prod")

        val allowedCustomCall = rpc(
            """{"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": "$CUSTOM_ACCESS_TOOL_NAME"}}""",
            capabilitiesHeader = CUSTOM_ACCESS_CAPABILITY,
        )
        assertThat(allowedCustomCall["isError"]?.jsonPrimitive?.content).isNotEqualTo("true")
        assertThat(allowedCustomCall.singleTextContent()).isEqualTo("custom-access-ok")
    }

    @Test
    fun `prompts list exposes prompt arguments`() {
        val prompt = rpc("""{"jsonrpc": "2.0", "id": 1, "method": "prompts/list", "params": {}}""")
            .getValue("prompts").jsonArray.single().jsonObject

        assertThat(prompt.getValue("name").jsonPrimitive.content).isEqualTo(FakeGreetPrompt.NAME)
        assertThat(prompt.getValue("arguments").jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content })
            .containsExactly(FakeGreetPrompt.WHO_ARGUMENT)
    }

    @Test
    fun `prompts get renders the prompt`() {
        val result = rpc(
            """
            {"jsonrpc": "2.0", "id": 1, "method": "prompts/get", "params": {"name": "${FakeGreetPrompt.NAME}", "arguments": {"${FakeGreetPrompt.WHO_ARGUMENT}": "misk"}}}
            """.trimIndent(),
        )

        val message = result.getValue("messages").jsonArray.single().jsonObject
        assertThat(message.getValue("content").jsonObject.getValue("text").jsonPrimitive.content).isEqualTo("hello misk")
    }

    private fun JsonObject.singleTextContent(): String {
        return getValue("content").jsonArray.single().jsonObject.getValue("text").jsonPrimitive.content
    }

    private fun listTools(capabilitiesHeader: String? = null): Map<String, JsonObject> {
        return rpc(
            """{"jsonrpc": "2.0", "id": 1, "method": "tools/list", "params": {}}""",
            capabilitiesHeader = capabilitiesHeader,
        )
            .getValue("tools").jsonArray
            .map { it.jsonObject }
            .associateBy { it.getValue("name").jsonPrimitive.content }
    }

    private fun rpc(
        body: String,
        path: String = "/mcp",
        capabilitiesHeader: String? = null,
    ): JsonObject {
        val requestBuilder = Request.Builder()
            .url(jetty.httpServerUrl.resolve(path)!!)
            .header("Accept", "application/json, text/event-stream")
            .post(body.toRequestBody("application/json".toMediaType()))
        if (capabilitiesHeader != null) {
            requestBuilder.header(CAPABILITIES_HEADER, capabilitiesHeader)
        }
        val sse = OkHttpClient().newCall(requestBuilder.build()).execute().use { it.body.string() }
        val data = sse.lineSequence().single { it.startsWith("data:") }.removePrefix("data:").trim()
        return Json.parseToJsonElement(data).jsonObject.getValue("result").jsonObject
    }

    private class TestModule : KAbstractModule() {
        override fun configure() {
            val config = McpConfig(
                mapOf(
                    SERVER_NAME to McpServerConfig(version = "1.0.0"),
                    ICON_SERVER_NAME to McpServerConfig(
                        version = "1.0.0",
                        icons = listOf(
                            McpIconConfig(
                                src = "https://example.com/icon-light.png",
                                mime_type = "image/png",
                                sizes = listOf("48x48", "96x96"),
                                theme = "light",
                            ),
                            McpIconConfig(
                                src = "https://example.com/icon-dark.svg",
                                mime_type = "image/svg+xml",
                                sizes = listOf("any"),
                                theme = "dark",
                            ),
                        ),
                    ),
                ),
            )
            install(McpServerModule.create(SERVER_NAME, config))
            install(McpServerModule.create(ICON_SERVER_NAME, config, groupAnnotation = IconTestServer::class))
            install(WebServerTestingModule())
            install(MiskTestingServiceModule())
            multibind<MiskCallerAuthenticator>().to<HeaderCapabilitiesAuthenticator>()
            multibind<AccessAnnotationEntry>().toInstance(
                AccessAnnotationEntry<TestCustomToolAccess>(capabilities = listOf(CUSTOM_ACCESS_CAPABILITY)),
            )
            install(McpToolModule.create<EchoTool>())
            install(McpToolModule.create<PingTool>())
            install(McpToolModule.create<AdminTool>())
            install(McpToolModule.create<AuthenticatedTool>())
            install(McpToolModule.create<CustomAccessTool>())
            install(McpPromptModule.create<FakeGreetPrompt>())
            install(WebActionModule.create<TestMcpAction>())
            install(WebActionModule.createWithPrefix<IconTestMcpAction>("/icons/"))
        }
    }

    @Singleton
    class HeaderCapabilitiesAuthenticator @Inject internal constructor(
        private val currentHttpCall: ActionScoped<HttpCall>,
    ) : MiskCallerAuthenticator {
        override fun getAuthenticatedCaller(): MiskCaller? {
            val header = currentHttpCall.get().requestHeaders[CAPABILITIES_HEADER] ?: return null
            val capabilities = header.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            return MiskCaller(user = "test-user", capabilities = capabilities)
        }
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    annotation class IconTestServer

    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.FUNCTION)
    annotation class TestCustomToolAccess

    @Serializable
    data class EchoInput(val text: String)

    @Serializable
    data class EchoOutput(val echoed: String)

    @Serializable
    data class AdminInput(val target: String)

    @Singleton
    class EchoTool @Inject internal constructor() : StructuredMcpTool<EchoInput, EchoOutput>() {
        override val name = ECHO_TOOL_NAME
        override val description = "Echoes the input"

        override suspend fun handle(input: EchoInput): ToolResult = ToolResult(EchoOutput(echoed = "echo:${input.text}"))
    }

    @Singleton
    class PingTool @Inject internal constructor() : McpToolEmptyInput() {
        override val name = PING_TOOL_NAME
        override val description = "Replies pong"

        override suspend fun handle(): ToolResult = ToolResult(TextContent("pong"))
    }

    @Singleton
    class AdminTool @Inject internal constructor() : McpTool<AdminInput>() {
        override val name = ADMIN_TOOL_NAME
        override val description = "Requires mcp-admin capability"

        @Authenticated(capabilities = [ADMIN_CAPABILITY])
        override suspend fun handle(input: AdminInput): ToolResult {
            return ToolResult(TextContent("locked:${input.target}"))
        }
    }

    @Singleton
    class AuthenticatedTool @Inject internal constructor() : McpToolEmptyInput() {
        override val name = AUTHENTICATED_TOOL_NAME
        override val description = "Uses Misk @Authenticated(capabilities = [mcp-admin])"

        @Authenticated(capabilities = [ADMIN_CAPABILITY])
        override suspend fun handle(): ToolResult = ToolResult(TextContent("authenticated-ok"))
    }

    @Singleton
    class CustomAccessTool @Inject internal constructor() : McpToolEmptyInput() {
        override val name = CUSTOM_ACCESS_TOOL_NAME
        override val description = "Uses custom AccessAnnotationEntry"

        @TestCustomToolAccess
        override suspend fun handle(): ToolResult = ToolResult(TextContent("custom-access-ok"))
    }

    @Singleton
    class TestMcpAction @Inject internal constructor(private val mcpStreamManager: McpStreamManager) : WebAction {
        @McpPost
        suspend fun handle(@RequestBody message: JSONRPCMessage, sendChannel: SendChannel<ServerSentEvent>) {
            mcpStreamManager.withSseChannel(sendChannel) { handleMessage(message) }
        }
    }

    @Singleton
    class IconTestMcpAction @Inject internal constructor(
        @param:IconTestServer private val mcpStreamManager: McpStreamManager,
    ) : WebAction {
        @McpPost
        suspend fun handle(@RequestBody message: JSONRPCMessage, sendChannel: SendChannel<ServerSentEvent>) {
            mcpStreamManager.withSseChannel(sendChannel) { handleMessage(message) }
        }
    }
}

private const val SERVER_NAME = "test"
private const val ICON_SERVER_NAME = "mcp-server-icon-test-server"
private const val ECHO_TOOL_NAME = "echo"
private const val PING_TOOL_NAME = "ping"
private const val ADMIN_TOOL_NAME = "admin_action"
private const val AUTHENTICATED_TOOL_NAME = "authenticated_action"
private const val CUSTOM_ACCESS_TOOL_NAME = "custom_access_action"
private const val ADMIN_CAPABILITY = "mcp-admin"
private const val CUSTOM_ACCESS_CAPABILITY = "mcp-custom-operator"
private const val CAPABILITIES_HEADER = "X-Test-Capabilities"
