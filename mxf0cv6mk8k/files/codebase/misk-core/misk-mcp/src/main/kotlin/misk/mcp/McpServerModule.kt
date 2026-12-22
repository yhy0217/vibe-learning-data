/*
 * Copyright (C) Square, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Modified copy of misk-mcp 2026.05.30.235949-9f75c59; see misk-core/misk-mcp/README.md.
 */

package misk.mcp

import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.Provider
import jakarta.inject.Inject
import kotlinx.coroutines.channels.SendChannel
import misk.MiskCaller
import misk.annotation.ExperimentalMiskApi
import misk.inject.BindingQualifier
import misk.inject.KInstallOnceModule
import misk.inject.keyOf
import misk.inject.qualifier
import misk.inject.setOfType
import misk.inject.toKey
import misk.mcp.action.McpStreamManager
import misk.mcp.config.McpConfig
import misk.mcp.internal.AccessAnnotationMcpToolAuthorizer
import misk.mcp.internal.McpJsonRpcMessageUnmarshaller
import misk.mcp.internal.McpToolAuthorizers
import misk.mcp.internal.MiskStreamableHttpServerTransport
import misk.scope.ActionScoped
import misk.security.authz.AccessAnnotationEntry
import misk.security.authz.ExcludeFromAllowAnyService
import misk.web.HttpCall
import misk.web.marshal.Unmarshaller
import misk.web.sse.ServerSentEvent
import kotlin.reflect.KClass

@ExperimentalMiskApi
class McpServerModule
private constructor(
    private val name: String,
    private val version: String?,
    private val config: McpConfig,
    private val instructionsProvider: Provider<String>?,
    private val qualifier: BindingQualifier?,
) : KAbstractModule() {
    override fun configure() {
        install(CommonModule())
        newMultibinder<McpPrompt>(qualifier)
        newMultibinder<McpResource>(qualifier)
        newMultibinder<McpTool<*>>(qualifier)

        val serverConfig =
            config[name]
                ?: throw IllegalArgumentException("No MCP server configuration found for [name=$name] in [config=$config]")

        val promptsProvider = binder().getProvider(setOfType<McpPrompt>().toKey(qualifier))
        val resourcesProvider = binder().getProvider(setOfType<McpResource>().toKey(qualifier))
        val toolsProvider = binder().getProvider(setOfType<McpTool<*>>().toKey(qualifier))
        val mcpMetricsProvider = binder().getProvider(McpMetrics::class.java)
        val callerProvider = binder().getProvider(keyOf<ActionScoped<MiskCaller?>>())
        val toolAuthorizerFactoriesProvider = binder().getProvider(setOfType<McpToolAuthorizer.Factory>().toKey())
        val toolAuthorizers by lazy {
            McpToolAuthorizers.create(toolsProvider.get(), toolAuthorizerFactoriesProvider.get())
        }

        val streamableHttpServerTransportFactoryKey = keyOf<MiskStreamableHttpServerTransport.Factory>(qualifier)
        bind(streamableHttpServerTransportFactoryKey)
            .toProvider(
                object : Provider<MiskStreamableHttpServerTransport.Factory> {
                    @Inject lateinit var httpCall: ActionScoped<HttpCall>

                    override fun get() =
                        object : MiskStreamableHttpServerTransport.Factory {
                            override fun create(sendChannel: SendChannel<ServerSentEvent>) =
                                MiskStreamableHttpServerTransport(call = httpCall.get(), sendChannel = sendChannel)
                        }
                },
            )
        val streamableHttpServerTransportFactoryProvider = binder().getProvider(streamableHttpServerTransportFactoryKey)

        val serverKey = keyOf<MiskMcpServer>(qualifier)
        bind(serverKey).toProvider {
            MiskMcpServer(
                name = name,
                version = version ?: serverConfig.version,
                config = serverConfig,
                tools = toolsProvider.get().toSet(),
                resources = resourcesProvider.get().toSet(),
                prompts = promptsProvider.get().toSet(),
                instructionsProvider = instructionsProvider,
                mcpMetrics = mcpMetricsProvider.get(),
                caller = callerProvider.get(),
                toolAuthorizers = toolAuthorizers,
            )
        }
        val mcpServerProvider = getProvider(serverKey)

        bind(keyOf<McpStreamManager>(qualifier))
            .toProvider(
                Provider {
                    McpStreamManager(streamableHttpServerTransportFactoryProvider.get(), mcpServer = mcpServerProvider.get())
                },
            )
    }

    companion object {
        fun create(
            name: String,
            config: McpConfig,
            instructionsProvider: Provider<String>? = null,
            groupAnnotation: KClass<out Annotation>? = null,
            version: String? = null,
        ) = McpServerModule(name, version, config, instructionsProvider, groupAnnotation?.qualifier)
    }

    private class CommonModule : KInstallOnceModule() {
        override fun configure() {
            multibind<Unmarshaller.Factory>().to<McpJsonRpcMessageUnmarshaller.Factory>()
            multibind<McpToolAuthorizer.Factory>().to<AccessAnnotationMcpToolAuthorizer.Factory>()
            newMultibinder<AccessAnnotationEntry>()
            newMultibinder<String>(ExcludeFromAllowAnyService::class)
        }
    }
}
