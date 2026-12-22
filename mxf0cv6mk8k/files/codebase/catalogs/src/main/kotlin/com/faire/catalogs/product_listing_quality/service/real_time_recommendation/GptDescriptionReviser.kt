package com.faire.catalogs.product_listing_quality.service.real_time_recommendation

import com.faire.common.fromJson
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.ai_bridge.ChatCompletionRequest
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.text.ParseException

private val logger = Logger.getLogger(ProductArea.PRODUCT_LISTING_QUALITY)

// Greedy .* ensures the closing " is matched as late as possible (i.e. the last " before \s*}),
// which correctly handles unescaped quotes inside the value.
private val MALFORMED_JSON_REGEX = Regex(
    """"regenerated_ai_recommended_content"\s*:\s*"(.*)"\s*\}\s*$""",
    RegexOption.DOT_MATCHES_ALL,
)

// Patterns within an extracted description that suggest our heuristic captured too much — e.g. it
// accidentally spans multiple JSON fields. Err on the side of returning null in these cases.
private val SUSPICIOUS_DESCRIPTION_PATTERNS = listOf(
    Regex(""""[\w]+"\s*:"""), // looks like a JSON field key, e.g. "someField":
    Regex("""",\s*\n"""), // looks like end-of-field separator, e.g. ",\n
)

/**
 * Calls OpenAI's GPT to validate whether potential hallucinations are supported by the original product information.
 */
@Singleton
class GptDescriptionReviser @Inject internal constructor(
    private val descriptionRecommendationGptClient: DescriptionRecommendationGptClient,
    private val gson: Gson,
) {
    /**
     * Validates whether potential hallucinations are genuine.
     * Returns the list of those keywords that are deemed to be true hallucinations.
     */
    fun reviseDescription(
        systemPrompt: String,
        assistantPrompt: String,
        userPrompt: String,
    ): String {
        val messages = listOf(
            ChatCompletionRequest.Message(role = "system", content = systemPrompt),
            ChatCompletionRequest.Message(role = "assistant", content = assistantPrompt),
            ChatCompletionRequest.Message(role = "user", content = userPrompt),
        )

        val grpResponse = descriptionRecommendationGptClient.createChatCompletion(messages = messages)
        val aiResponse = grpResponse.choices.firstOrNull()?.message?.content
            ?: throw ParseException("Could not extract answer from GPT response: $grpResponse", 0)
        val revisedRecommendation = try {
            gson.fromJson<ExpectedOutputFormat>(aiResponse).getRecommendation()
        } catch (_: JsonSyntaxException) {
            // Faire's Job Handler assumes JsonSyntaxException are due to invalid job definitions, so we change the type here
            val fallback = tryExtractRecommendationFromMalformedJson(aiResponse)
                ?: throw ParseException("GPT response did not match the expected JSON: $aiResponse", 0)
            logger.warn(
                message = "Recovered recommendation from malformed GPT JSON response",
                metadata = mapOf("gpt_response" to aiResponse),
            )
            fallback
        }
        logger.info(
            message = "Revised the description recommendation",
            metadata = mapOf(
                "gpt_input_prompts" to mapOf(
                    "system" to systemPrompt,
                    "assistant" to assistantPrompt,
                    "user" to userPrompt,
                ),
                "gpt_response" to aiResponse,
                "gpt_revised_description" to revisedRecommendation,
            ),
        )
        return revisedRecommendation
    }

    // As of 2024/03/17, the prompts ask GPT to format it's response in a single-line JSON format with five fields:
    // - hallucination_removed
    // - hallucination_words
    // - missing_options_identified
    // - missing_options
    // - regenerated_ai_recommended_content.
    // https://github.com/Faire/datascience/blob/f4a242463e0a37097c4d9664c5d26069692cd3f6/sagemaker-models/models/listing_quality_realtime_desc_recs_auto_regenerate/config.py
    // I'm not fully happy needing this to parse the response, as it relies on implicit knowledge and depends both on
    // (A) our SageMaker model that generates the prompts AND
    // (B) the GPT model following format instructions - LLM are usually good at that, but there's no guarantee.
    // But we do need to parse the response.
    private data class ExpectedOutputFormat(
        // Gson can deserialize a subset of fields, skipping unknown ones.
        // We intentionally only mention the one field we need here, as that allows the prompts to evolve without needing
        // to change this code. As long as the "regenerated_ai_recommended_content" contains the revised recommendation.
        val regeneratedAiRecommendedContent: String,
    ) {
        fun getRecommendation(): String {
            return regeneratedAiRecommendedContent
        }
    }

    // GPT sometimes returns JSON with unescaped double-quote characters inside string values (e.g., 35.5" for inches),
    // causing standard JSON parsing to fail. Since regenerated_ai_recommended_content is always the last field in the
    // JSON response, the last " before the closing } reliably marks the end of its value — even when the value itself
    // contains unescaped quotes.
    private fun tryExtractRecommendationFromMalformedJson(aiResponse: String): String? {
        val extracted = MALFORMED_JSON_REGEX.find(aiResponse)?.groupValues?.get(1) ?: return null
        if (SUSPICIOUS_DESCRIPTION_PATTERNS.any { it.containsMatchIn(extracted) }) return null
        return extracted
    }
}
