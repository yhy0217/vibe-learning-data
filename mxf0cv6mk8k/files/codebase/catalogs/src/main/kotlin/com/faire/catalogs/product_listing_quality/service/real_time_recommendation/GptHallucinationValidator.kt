package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.ai_bridge.ChatCompletionRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.text.ParseException

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

/**
 * Calls OpenAI's GPT to validate whether potential hallucinations are supported by the original product information.
 */
@Singleton
class GptHallucinationValidator @Inject internal constructor(
    private val descriptionRecommendationGptClient: DescriptionRecommendationGptClient,
) {
    /**
     * Validates whether potential hallucinations are genuine.
     * Returns the list of those keywords that are deemed to be true hallucinations.
     */
    fun validateHallucinations(
        hallucinationPrompts: List<SageMakerHallucinationValidationPromptGenerator.HallucinationPrompts>,
    ): List<String> {
        return hallucinationPrompts
            .asSequence()
            .filter { isKeywordATrueHallucination(it) }
            .map { it.keyword }
            .toList()
    }

    private fun isKeywordATrueHallucination(
        prompts: SageMakerHallucinationValidationPromptGenerator.HallucinationPrompts,
    ): Boolean {
        val messages = listOf(
            ChatCompletionRequest.Message(role = "system", content = prompts.systemPrompt),
            ChatCompletionRequest.Message(role = "user", content = prompts.userPrompt),
        )

        val gptResponse = descriptionRecommendationGptClient.createChatCompletion(messages = messages)
        val aiResponse = gptResponse.choices.firstOrNull()?.message?.content
            ?: throw ParseException("Could not extract answer from GPT response: $gptResponse", 0)
        return when {
            // (1) We ask GPT to return a yes or no answer, but it might not be exactly "yes" or "no",
            //     e.g. it might use proper capitalization and punctuation and return "No."
            //     I hope that a case-insensitive prefix match is enough and GPT does not get creative.
            // (2) The question asked is "Does the product information support the keyword."
            //     Thus, if the answer is "yes", the product information DOES support the keyword and
            //     it is NOT a true hallucination. So we invert the answer.
            aiResponse.startsWith("yes", ignoreCase = true) -> false
            aiResponse.startsWith("no", ignoreCase = true) -> true
            else -> {
                // We ask GPT to return a yes or no answer, throw if it's something else.
                logger.error(
                    message = "Unexpected response from GPT when validating a hallucination: $aiResponse",
                    metadata = mapOf("gpt_input" to prompts),
                )
                throw ParseException("Unexpected response from GPT: $aiResponse", 0)
            }
        }
    }
}
