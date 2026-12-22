package com.faire.catalogs.localization.service

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.proto.ai_bridge.ChatCompletionRequest
import com.faire.proto.ai_bridge.ChatCompletionResponse
import com.faire.resilience.Resilience
import com.faire.settings.LocalizationSetting.GPT_RESPONSE_LENGTH_THRESHOLD_MULTIPLIER
import com.faire.settings.LocalizationSetting.GPT_TRANSLATION_MODEL_NAME
import com.faire.settings.LocalizationSetting.GPT_TRANSLATION_REASONING_EFFORT
import com.faire.settings.Settings
import com.faire.translations.GptTranslationHandler
import com.faire.translations.metrics.MachineTranslationCompletionTokenCounter
import com.faire.translations.metrics.MachineTranslationPromptTokenCounter
import com.faire.vendor.portkey.PortkeyClient
import com.faire.vendor.portkey.ReasoningEffort
import jakarta.inject.Inject
import jakarta.inject.Singleton

// Distinct from the unscoped "gpt-translation-handler" tag the translator service uses on Portkey
// (via translations.GptTranslationHandlerModule's PortkeyModule install). Scoping by service here
// lets the Portkey dashboards slice catalogs GPT-translation traffic apart from translator's.
private const val APPLICATION_NAME = "catalogs-gpt-translation-handler"
private const val MAX_ATTEMPTS = 3
private const val RETRY_WAIT_DURATION = 100L
private const val CHARS_PER_TOKEN = 4
private const val MAX_TOKENS = 16000
private const val MIN_MAX_TOKENS = 100L
private const val LARGE_RESPONSE_THRESHOLD = 1500
private const val GPT5_MODEL_PREFIX = "gpt-5"

/**
 * Catalogs-scoped [GptTranslationHandler] backed by Portkey. Preserves the same retry,
 * length-cap, and token-metrics behavior as the shared `RealGptTranslationHandler`
 * implementation in `core-translations`.
 *
 * This router exists so the migration in catalogs (which also drives
 * `MachineTranslatedFieldJobHandler`'s OVERRIDE-source English re-translation via
 * `MachineTranslationService`) can be staged independently of the description-recommendations
 * migration (already completed).
 */
@Singleton
internal class CatalogsGptTranslationHandler @Inject constructor(
    private val portkeyClient: PortkeyClient,
    private val settings: Settings,
    private val resilience: Resilience,
) : GptTranslationHandler {
    private val logger = Logger.getLogger(ProductArea.TRANSLATIONS)

    override fun translate(
        sourceLocale: LocaleKey,
        targetLocale: LocaleKey,
        text: String,
        requestingService: String,
    ): String {
        val messages = listOf(translationMessage(sourceLocale, targetLocale, text))
        val maxTokens = calculateMaxTokens(text)

        return resilience.retry(
            maxAttempts = MAX_ATTEMPTS,
            waitDuration = RETRY_WAIT_DURATION,
            retryExceptions = setOf(Exception::class.java),
            failAfterMaxAttempts = true,
        ).execute("gpt-translation") {
            val model = settings.get(GPT_TRANSLATION_MODEL_NAME)
            val reasoningEffort = if (modelSupportsReasoningEffort(model)) {
                settings.get(GPT_TRANSLATION_REASONING_EFFORT)
                    .takeIf { it.isNotEmpty() }
                    ?.let { value -> ReasoningEffort.entries.firstOrNull { it.value == value } }
            } else {
                null
            }
            val response = portkeyClient.chatCompletion(
                messages = messages,
                model = model,
                temperature = getTemperatureForModelName(model),
                maxTokens = maxTokens,
                reasoningEffort = reasoningEffort,
                // See APPLICATION_NAME comment: scoped per service so this slice stays distinct
                // from the translator service's Portkey traffic and from the catalogs-wide
                // PortkeyModule default ("catalogs").
                applicationName = APPLICATION_NAME,
            )
            recordChatCompletionTranslationMetrics(response)
            validateAndCapResponse(response.choices.firstOrNull()?.message?.content, text)
        }
    }

    override fun getMaxTokens(): Int = MAX_TOKENS

    private fun validateAndCapResponse(result: String?, sourceText: String): String {
        if (result == null) throw Exception("No content in response")
        // Treat an empty response to non-empty input as a transient failure so the retry can recover.
        if (sourceText.isNotEmpty() && result.isEmpty()) {
            throw Exception("Translation output is empty for non-empty source text (source length=${sourceText.length})")
        }
        val responseLengthThreshold = settings.get(GPT_RESPONSE_LENGTH_THRESHOLD_MULTIPLIER) * sourceText.length
        return if (result.length > LARGE_RESPONSE_THRESHOLD && result.length > responseLengthThreshold) {
            logger.warn(
                "Translation output too long (len=${result.length}, input=${sourceText.length}, " +
                    "sourceContent=$sourceText, output=$result)",
            )
            result.take(responseLengthThreshold)
        } else {
            result
        }
    }

    private fun calculateMaxTokens(text: String): Long {
        val multiplier = settings.get(GPT_RESPONSE_LENGTH_THRESHOLD_MULTIPLIER)
        val estimatedTokensFromChars = (text.length * multiplier) / CHARS_PER_TOKEN
        val calculatedTokens = minOf(estimatedTokensFromChars.toLong(), MAX_TOKENS.toLong())
        return maxOf(calculatedTokens, MIN_MAX_TOKENS)
    }

    private fun recordChatCompletionTranslationMetrics(response: ChatCompletionResponse) {
        val usageStats = response.usage ?: return
        val promptTokens = usageStats.promptTokens
        if (promptTokens != null) {
            MachineTranslationPromptTokenCounter.record(promptTokens)
        }
        val completionTokens = usageStats.completionTokens
        if (completionTokens != null) {
            MachineTranslationCompletionTokenCounter.record(completionTokens)
        }
    }

    private fun translationMessage(
        sourceLocale: LocaleKey,
        targetLocale: LocaleKey,
        text: String,
    ): ChatCompletionRequest.Message {
        return ChatCompletionRequest.Message(
            role = "user",
            content = """
                  Translate the following from ${sourceLocale.toLocaleId()} to ${targetLocale.toLocaleId()}.
                  Only show the translated result, nothing else.
    
                  $text
            """.trimIndent(),
        )
    }
}

private fun getTemperatureForModelName(model: String): Double {
    return if (model.startsWith(GPT5_MODEL_PREFIX)) 1.0 else 0.0
}

private fun modelSupportsReasoningEffort(model: String): Boolean {
    return model.startsWith(GPT5_MODEL_PREFIX) || model.startsWith("o")
}
