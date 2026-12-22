package com.faire.seo.tasks.ai_content.discover_page

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.seo.tasks.ai_content.discover_page.DiscoverPageMetaDescriptionPromptBuilder.buildSystemPrompt
import com.faire.seo.tasks.ai_content.discover_page.DiscoverPageMetaDescriptionPromptBuilder.buildUserPrompt
import com.faire.seo.tasks.ai_content.discover_page.DiscoverPageMetaDescriptionPromptBuilder.defaultFallbackMetaDescription
import com.google.gson.Gson
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val gson = Gson()

@TagProductArea(ProductArea.SEO)
internal class DiscoverPageMetaDescriptionPromptBuilderTest {
    @Test
    fun `user prompt carries the query, language and related searches`() {
        val userPrompt = buildUserPrompt(
            query = "candle",
            language = "en",
            relatedSearchQueries = listOf("soy candle", "candle holder"),
        )

        with(userPrompt) {
            assertThat(this).contains("""query: "candle"""")
            assertThat(this).contains("language: en")
            assertThat(this).contains("""related_search_queries: ["soy candle","candle holder"]""")
            assertThat(this).doesNotContain("country:")
        }
    }

    @Test
    fun `user prompt json-encodes query with special characters`() {
        val userPrompt = buildUserPrompt(
            query = """6" candles""",
            language = "en",
            relatedSearchQueries = listOf(),
        )

        assertThat(userPrompt).contains("""query: "6\" candles"""")
    }

    @Test
    fun `user prompt json-encodes related searches with special characters`() {
        val userPrompt = buildUserPrompt(
            query = "candle",
            language = "en",
            relatedSearchQueries = listOf("""6" candles"""),
        )

        assertThat(userPrompt).contains("""related_search_queries: ["6\" candles"]""")
    }

    @Test
    fun `user prompt renders an empty related search list as an empty array`() {
        val userPrompt = buildUserPrompt(
            query = "candle",
            language = "en",
            relatedSearchQueries = listOf(),
        )

        assertThat(userPrompt).contains("related_search_queries: []")
    }

    @Test
    fun `system prompt json-encodes fallback meta description with special characters`() {
        val query = """6" candles"""
        val systemPrompt = buildSystemPrompt(query, country = "USA")

        assertThat(systemPrompt).contains(
            "The current meta description is: ${gson.toJson(defaultFallbackMetaDescription(query))}",
        )
    }

    @Test
    fun `system prompt states the length limit and the description it must differ from`() {
        with(buildSystemPrompt("candle", country = "USA")) {
            assertThat(this).contains("Keep it under 155 characters.")
            assertThat(this).contains("The meta description should take into account the USA to target as a keyword.")
            assertThat(this).contains("""The current meta description is: "Shop wholesale candle""")
            assertThat(this).contains("Do NOT include terms in [\"")
        }
    }
}
