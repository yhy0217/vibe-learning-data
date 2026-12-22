package com.faire.shipping.fulfillment.service.shipbob

import com.faire.ai.bridge.models.GPTModel
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.ai_bridge.ChatCompletionRequest
import com.faire.settings.FulfillmentSetting
import com.faire.settings.Settings
import com.faire.vendor.portkey.PortkeyClient
import com.faire.vendor.portkey.ReasoningEffort
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPBOB)

private const val SHIPBOB_CUSTOMS_DESCRIPTION_MAX_LENGTH = 125
private const val SHIPBOB_CUSTOMS_DESCRIPTION_SUMMARIZER_APPLICATION_NAME = "shipbob-customs-description-summarizer"
private val SHIPBOB_CUSTOMS_DESCRIPTION_SUMMARY_MODEL = GPTModel.GPT_5_6_LUNA.modelName
private val SHIPBOB_CUSTOMS_DESCRIPTION_SUMMARY_REASONING_EFFORT = ReasoningEffort.MEDIUM
private const val SHIPBOB_CUSTOMS_DESCRIPTION_SUMMARY_SYSTEM_PROMPT = """
    You are helping format customs item descriptions for shipping declarations.
    Rewrite the input into a factual, plain-English customs description.
    Constraints:
    - Maximum 125 characters including spaces.
    - No marketing language.
    - Keep core material/use details when possible.
    - Output only the rewritten description text.
"""

@Singleton
@TagProductArea(ProductArea.SHIPBOB)
internal class ShipbobCustomsDescriptionAiSummarizer @Inject constructor(
    private val settings: Settings,
    private val portkeyClient: PortkeyClient,
) {
    /**
     * ShipBob rejects customs descriptions longer than their undocumented limit.
     *
     * We preserve valid short descriptions as-is. For long descriptions, we optionally ask Portkey
     * to summarize to <=125 chars if enabled by setting. If summarization fails or still exceeds 125 chars,
     * we omit it to avoid ShipBob validation errors.
     */
    fun toShipbobCustomsDescription(
        brandToken: Token<BRAND>,
        productTokenId: String?,
        productName: String?,
        description: String?,
    ): String? {
        val nonNullDescription = description ?: return null
        if (nonNullDescription.length <= SHIPBOB_CUSTOMS_DESCRIPTION_MAX_LENGTH) {
            return nonNullDescription
        }
        if (!settings.get(brandToken, FulfillmentSetting.ENABLE_SHIPBOB_AI_CUSTOMS_DESCRIPTION_SUMMARIZATION_260402)) {
            return null
        }

        val summarizedDescription = summarizeCustomsDescription(
            brandToken = brandToken,
            productTokenId = productTokenId,
            productName = productName,
            description = nonNullDescription,
        )
        return summarizedDescription?.takeIf {
            it.isNotBlank() && it.length <= SHIPBOB_CUSTOMS_DESCRIPTION_MAX_LENGTH
        } ?: run {
            logger.warn(
                message = "Omitting ShipBob customs description because AI summary was blank or exceeded max length",
                metadata = mapOf<String, Any>(
                    "brandToken" to brandToken.id,
                    "productToken" to (productTokenId ?: "unknown"),
                    "productName" to (productName ?: "unknown"),
                    "descriptionLength" to nonNullDescription.length,
                    "summaryLength" to (summarizedDescription?.length ?: -1),
                ),
            )
            null
        }
    }

    private fun summarizeCustomsDescription(
        brandToken: Token<BRAND>,
        productTokenId: String?,
        productName: String?,
        description: String,
    ): String? {
        return try {
            val response = portkeyClient.chatCompletion(
                messages = listOf(
                    ChatCompletionRequest.Message(
                        role = "system",
                        content = SHIPBOB_CUSTOMS_DESCRIPTION_SUMMARY_SYSTEM_PROMPT,
                    ),
                    ChatCompletionRequest.Message(
                        role = "user",
                        content = description,
                    ),
                ),
                model = SHIPBOB_CUSTOMS_DESCRIPTION_SUMMARY_MODEL,
                reasoningEffort = SHIPBOB_CUSTOMS_DESCRIPTION_SUMMARY_REASONING_EFFORT,
                applicationName = SHIPBOB_CUSTOMS_DESCRIPTION_SUMMARIZER_APPLICATION_NAME,
            )
            response.choices.firstOrNull()?.message?.content?.trim()
        } catch (e: Exception) {
            logger.info(
                "Failed to summarize ShipBob customs description",
                mapOf<String, Any>(
                    "brandToken" to brandToken.id,
                    "productToken" to (productTokenId ?: "unknown"),
                    "productName" to (productName ?: "unknown"),
                    "descriptionLength" to description.length,
                    "error" to (e.message ?: "unknown"),
                ),
            )
            null
        }
    }
}
