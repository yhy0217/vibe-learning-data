package com.faire.seo.tasks.ai_content.discover_page

import com.faire.ai.bridge.models.GPTModel
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.LocaleKey
import com.faire.localization.getIsoTwoLetter
import com.faire.proto.ai_bridge.ChatCompletionRequest
import com.faire.seo.SeoKeywordService
import com.faire.seo.providers.DiscoverPageAiContent
import com.faire.seo.providers.DiscoverPageAiContentProvider
import com.faire.vendor.portkey.LlmResponseUtils
import com.faire.vendor.portkey.OpenAiStructuredOutputs
import com.faire.vendor.portkey.PortkeyClient
import com.faire.vendor.portkey.StructuredDescription
import com.faire.vendor.portkey.StructuredName
import com.google.gson.JsonParser
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SEO)

private const val APPLICATION_NAME = "gpt-discover-page-meta-description"
private val GPT_MODEL = GPTModel.GPT_4_OMNI_2024_08_06.modelName

@Singleton
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageMetaDescriptionJobHandler @Inject constructor(
    private val seoKeywordService: SeoKeywordService,
    private val discoverPageAiContentProvider: DiscoverPageAiContentProvider,
    private val portkeyClient: PortkeyClient,
) : JobHandler<DiscoverPageMetaDescriptionJob> {
    override fun handle(job: DiscoverPageMetaDescriptionJob): JobRun {
        val localeKey = LocaleKey(job.country, job.language)
        val existingContent = discoverPageAiContentProvider.loadContentFromDynamo(localeKey, job.query)
        if (!existingContent?.metaDescriptionAiText.isNullOrBlank()) {
            return JobRun.skip("Meta description already exists for ${job.query}.")
        }

        val userPrompt = DiscoverPageMetaDescriptionPromptBuilder.buildUserPrompt(
            query = job.query,
            language = job.language.getIsoTwoLetter(),
            relatedSearchQueries = seoKeywordService.getRelatedQueries(job.query, localeKey),
        )

        val response = try {
            portkeyClient.chatCompletion(
                messages = listOf(
                    ChatCompletionRequest.Message(
                        role = "system",
                        content = DiscoverPageMetaDescriptionPromptBuilder.buildSystemPrompt(job.query, job.country.iso3166alpha3.name),
                    ),
                    ChatCompletionRequest.Message(role = "user", content = userPrompt),
                ),
                model = GPT_MODEL,
                applicationName = APPLICATION_NAME,
                responseFormat = OpenAiStructuredOutputs.responseFormatFor(
                    LlmGeneratedDiscoverPageMetaDescription::class,
                ),
            )
        } catch (e: Exception) {
            logger.error(
                e,
                "Portkey structured output failed for discover page meta description.",
                metadata = mapOf("query" to job.query),
            )
            return JobRun.retry(e)
        }

        val rawContent = response.choices.firstOrNull()?.message?.content
        if (rawContent.isNullOrBlank()) {
            logger.warn(
                "Portkey returned no content for discover page meta description.",
                metadata = mapOf("query" to job.query),
            )
            return JobRun.done()
        }

        val metaDescription = try {
            JsonParser.parseString(LlmResponseUtils.stripJsonCodeFences(rawContent))
                .asJsonObject
                .get("metaDescription")
                ?.takeIf { !it.isJsonNull }
                ?.asString
                ?.trim()
                ?: ""
        } catch (e: Exception) {
            logger.error(
                e,
                "Failed to parse discover page meta description response.",
                metadata = mapOf("query" to job.query),
            )
            return JobRun.retry(e)
        }
        if (metaDescription.isEmpty()) {
            logger.warn(
                "Discarding generated discover page meta description.",
                metadata = mapOf("query" to job.query),
            )
            return JobRun.done()
        }

        val latestContent = discoverPageAiContentProvider.loadContentFromDynamo(localeKey, job.query)
        if (!latestContent?.metaDescriptionAiText.isNullOrBlank()) {
            return JobRun.skip("Meta description already exists for ${job.query}.")
        }

        val content = latestContent?.copy(metaDescriptionAiText = metaDescription)
            ?: DiscoverPageAiContent(gptModel = GPT_MODEL, metaDescriptionAiText = metaDescription)
        discoverPageAiContentProvider.putContent(localeKey, job.query, content)

        return JobRun.done()
    }
}

@StructuredName("llm_generated_discover_page_meta_description")
@StructuredDescription("The meta description generated for a discover page.")
internal data class LlmGeneratedDiscoverPageMetaDescription(
    @StructuredDescription("The meta description, under 155 characters.")
    val metaDescription: String,
)
