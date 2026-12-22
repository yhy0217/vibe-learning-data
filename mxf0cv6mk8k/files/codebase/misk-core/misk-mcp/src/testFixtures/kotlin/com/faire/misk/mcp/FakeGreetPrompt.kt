package com.faire.misk.mcp

import io.modelcontextprotocol.kotlin.sdk.types.GetPromptRequest
import io.modelcontextprotocol.kotlin.sdk.types.GetPromptResult
import io.modelcontextprotocol.kotlin.sdk.types.PromptArgument
import io.modelcontextprotocol.kotlin.sdk.types.PromptMessage
import io.modelcontextprotocol.kotlin.sdk.types.Role
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.annotation.ExperimentalMiskApi
import misk.mcp.McpPrompt

@OptIn(ExperimentalMiskApi::class)
@Singleton
class FakeGreetPrompt @Inject internal constructor() : McpPrompt {
    override val name = NAME
    override val description = "Greets someone"
    override val arguments = listOf(PromptArgument(name = WHO_ARGUMENT, description = "Who to greet", required = true))

    override suspend fun handler(request: GetPromptRequest): GetPromptResult {
        return GetPromptResult(
            description = description,
            messages = listOf(
                PromptMessage(role = Role.User, content = TextContent("hello ${request.arguments?.get(WHO_ARGUMENT)}")),
            ),
        )
    }

    companion object {
        const val NAME = "greet"
        const val WHO_ARGUMENT = "who"
    }
}
