package com.faire.seo.tasks.ai_content.discover_page

import com.faire.address.Country
import com.faire.ai.bridge.models.GPTModel
import com.faire.common.SecureCsvWriter
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.core.vendor.amazon.s3.S3Buckets
import com.faire.core.vendor.amazon.s3.S3Client
import com.faire.localization.LocaleKey
import com.faire.localization.getIsoTwoLetter
import com.faire.proto.ai_bridge.ChatCompletionRequest
import com.faire.seo.SeoKeywordService
import com.faire.seo.SeoUrlUtilities
import com.faire.seo.tasks.ai_content.discover_page.metrics.DiscoverPageMetaDescriptionQueryMetric
import com.faire.seo.tasks.ai_content.discover_page.metrics.DiscoverPageMetaDescriptionQueryMetric.Labels
import com.faire.seo.tasks.ai_content.discover_page.metrics.DiscoverPageMetaDescriptionQueryMetric.Pipeline
import com.faire.seo.tasks.ai_content.discover_page.metrics.DiscoverPageMetaDescriptionQueryMetric.Result
import com.faire.tasks.Task
import com.faire.vendor.portkey.LlmResponseUtils
import com.faire.vendor.portkey.OpenAiStructuredOutputs
import com.faire.vendor.portkey.PortkeyClient
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.opencsv.CSVWriter
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.Buffer
import java.io.BufferedWriter
import java.io.OutputStreamWriter

private val logger = Logger.getLogger(ProductArea.SEO)

private const val APPLICATION_NAME = "gpt-discover-page-meta-description"
private val GPT_MODEL = GPTModel.GPT_4_OMNI_2024_08_06.modelName

private val gson = Gson()

@Singleton
@TagProductArea(ProductArea.SEO)
internal class DiscoverPageMetaDescriptionSampleExportTask @Inject constructor(
    private val seoKeywordService: SeoKeywordService,
    private val seoUrlUtilities: SeoUrlUtilities,
    private val portkeyClient: PortkeyClient,
    private val s3Client: S3Client,
    private val env: Env,
    private val clock: Clock,
) : Task {
    override fun doWork() {
        val queriesByLocale = DiscoverPageMetaDescriptionTask.LOCALES.associateWith { localeKey ->
            seoKeywordService.getInternalPopularKeywords(
                maxResults = MAX_SAMPLE_QUERIES,
                localeKey = localeKey,
            )
                .asSequence()
                .map { seoUrlUtilities.normalizeSearchTerm(it).lowercase() }
                .distinct()
                .toList()
        }
        val buffer = Buffer()
        BufferedWriter(OutputStreamWriter(buffer.outputStream())).use { writer ->
            SecureCsvWriter(CSVWriter(writer)).use { csvWriter ->
                val columns = SampleExportColumn.entries
                csvWriter.writeNext(columns.map { it.columnName }.toTypedArray())
                for ((localeKey, queries) in queriesByLocale) {
                    for (query in queries) {
                        val row = buildSampleRowAndLog(query, localeKey)
                        csvWriter.writeNext(
                            columns.map { column ->
                                column.value(query = query, locale = formatLocale(localeKey), row = row)
                            }.toTypedArray(),
                        )
                    }
                }
                csvWriter.flush()
            }
        }

        val objectKey = "${S3_KEY_PREFIX}discover-page-meta-description-sample-${clock.currentTimeMillis()}.csv"
        val bucketName = S3Buckets.getTempEngineeringBucket(env)
        s3Client.put(bucketName, objectKey, buffer.inputStream())
        logger.info(
            "Uploaded discover page meta description sample export.",
            metadata = mapOf(
                "bucket" to bucketName,
                "objectKey" to objectKey,
                "queryCount" to queriesByLocale.values.sumOf { it.size },
            ),
        )
    }

    private fun buildSampleRowAndLog(query: String, localeKey: LocaleKey): SampleExportRow {
        val row = buildSampleRow(query, localeKey)
        DiscoverPageMetaDescriptionQueryMetric.increment(
            Labels.PIPELINE withValue Pipeline.SAMPLE_EXPORT,
            Labels.RESULT withValue if (row.error.isEmpty()) Result.SUCCESS else Result.FAILURE,
            Labels.COUNTRY withValue (localeKey.country ?: Country.USA),
        )
        return row
    }

    private fun buildSampleRow(query: String, localeKey: LocaleKey): SampleExportRow {
        val country = localeKey.country ?: Country.USA
        val relatedSearchQueries = seoKeywordService.getRelatedQueries(query, localeKey)
        val systemPrompt = DiscoverPageMetaDescriptionPromptBuilder.buildSystemPrompt(query, country.iso3166alpha3.name)
        val userPrompt = DiscoverPageMetaDescriptionPromptBuilder.buildUserPrompt(
            query = query,
            language = localeKey.language.getIsoTwoLetter(),
            relatedSearchQueries = relatedSearchQueries,
        )
        val response = try {
            portkeyClient.chatCompletion(
                messages = listOf(
                    ChatCompletionRequest.Message(role = "system", content = systemPrompt),
                    ChatCompletionRequest.Message(role = "user", content = userPrompt),
                ),
                model = GPT_MODEL,
                applicationName = APPLICATION_NAME,
                responseFormat = OpenAiStructuredOutputs.responseFormatFor(
                    LlmGeneratedDiscoverPageMetaDescription::class,
                ),
            )
        } catch (e: Exception) {
            logger.warn(
                e,
                "Portkey structured output failed for discover page meta description sample export.",
                metadata = mapOf("query" to query),
            )
            return SampleExportRow(
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                relatedSearchQueries = relatedSearchQueries,
                generatedMetaDescription = "",
                error = e.message ?: e.javaClass.simpleName,
            )
        }

        val rawContent = response.choices.firstOrNull()?.message?.content
        if (rawContent.isNullOrBlank()) {
            return SampleExportRow(
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                relatedSearchQueries = relatedSearchQueries,
                generatedMetaDescription = "",
                error = "empty_model_response",
            )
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
            logger.warn(
                e,
                "Failed to parse discover page meta description sample export response.",
                metadata = mapOf("query" to query),
            )
            return SampleExportRow(
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                relatedSearchQueries = relatedSearchQueries,
                generatedMetaDescription = "",
                error = e.message ?: e.javaClass.simpleName,
            )
        }
        if (metaDescription.isEmpty()) {
            return SampleExportRow(
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                relatedSearchQueries = relatedSearchQueries,
                generatedMetaDescription = "",
                error = "empty_meta_description",
            )
        }

        return SampleExportRow(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            relatedSearchQueries = relatedSearchQueries,
            generatedMetaDescription = metaDescription,
            error = "",
        )
    }

    companion object {
        const val MAX_SAMPLE_QUERIES = 20
        const val S3_KEY_PREFIX = "nectiv/"
    }
}

private data class SampleExportRow(
    val systemPrompt: String,
    val userPrompt: String,
    val relatedSearchQueries: List<String>,
    val generatedMetaDescription: String,
    val error: String,
)

private fun formatLocale(localeKey: LocaleKey): String {
    val country = localeKey.country?.iso3166alpha3?.name ?: "USA"
    return "${localeKey.language.name}_$country"
}

private enum class SampleExportColumn(val columnName: String) {
    QUERY("query"),
    LOCALE("locale"),
    RELATED_SEARCH_QUERIES("related_search_queries"),
    SYSTEM_PROMPT("system_prompt"),
    USER_PROMPT("user_prompt"),
    GENERATED_META_DESCRIPTION("generated_meta_description"),
    ERROR("error"),
    ;

    fun value(query: String, locale: String, row: SampleExportRow): String {
        return when (this) {
            QUERY -> query
            LOCALE -> locale
            RELATED_SEARCH_QUERIES -> gson.toJson(row.relatedSearchQueries)
            SYSTEM_PROMPT -> row.systemPrompt
            USER_PROMPT -> row.userPrompt
            GENERATED_META_DESCRIPTION -> row.generatedMetaDescription
            ERROR -> row.error
        }
    }
}
