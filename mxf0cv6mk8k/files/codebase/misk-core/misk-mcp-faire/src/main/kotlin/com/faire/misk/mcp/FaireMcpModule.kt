package com.faire.misk.mcp

import com.faire.core.misk.inject.KAbstractModule
import misk.annotation.ExperimentalMiskApi
import misk.mcp.McpToolAuthorizer

/**
 * Installs Faire's MCP extensions on top of [misk.mcp.McpServerModule], multibinding
 * [RequiredCapabilitiesMcpToolAuthorizer.Factory] injector-wide so every tool extends [FaireMcpTool] and
 * `@RequiredCapabilities` is enforced across every [misk.mcp.MiskMcpServer] in the service.
 */
@OptIn(ExperimentalMiskApi::class)
object FaireMcpModule : KAbstractModule() {
    override fun configure() {
        multibind<McpToolAuthorizer.Factory>().to<RequiredCapabilitiesMcpToolAuthorizer.Factory>()
    }
}
