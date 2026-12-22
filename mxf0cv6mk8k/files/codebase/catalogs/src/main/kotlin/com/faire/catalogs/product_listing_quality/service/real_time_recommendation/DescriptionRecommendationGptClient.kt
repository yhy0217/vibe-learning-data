package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.proto.ai_bridge.ChatCompletionRequest
import com.faire.proto.ai_bridge.ChatCompletionResponse
import com.faire.vendor.portkey.PortkeyClient
import com.faire.vendor.portkey.ReasoningEffort
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val APPLICATION_NAME = "listing-quality-description-recommendations"
private const val OPENAI_MODEL = "gpt-5-mini"
private const val TEMPERATURE = 1.0
private const val MAX_COMPLETION_TOKENS = 256L
private val REASONING_EFFORT = ReasoningEffort.MINIMAL

@Singleton
internal class DescriptionRecommendationGptClient @Inject constructor(
    private val portkeyClient: PortkeyClient,
) {
    fun createChatCompletion(
        messages: List<ChatCompletionRequest.Message>,
    ): ChatCompletionResponse {
        return portkeyClient.chatCompletion(
            messages = messages,
            model = OPENAI_MODEL,
            temperature = TEMPERATURE,
            maxCompletionTokens = MAX_COMPLETION_TOKENS,
            reasoningEffort = REASONING_EFFORT,
            applicationName = APPLICATION_NAME,
        )
    }
}
