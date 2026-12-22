package com.faire.seo

import com.faire.core.env.EnvModule
import com.faire.core.gson.adapters.CommonGsonAdaptersModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.content.ArticleMetadata
import com.faire.layout.content_modules.AeoContentService
import com.faire.layout.content_modules.providers.ArticleIdAndMetadata
import com.faire.localization.LocaleKey
import com.faire.seo.schema.ArticleSchema
import com.google.gson.Gson
import com.google.inject.Guice
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val URL_IDENTIFIER = "/home-decor/bath/candle-colors/buying-guide"
private const val HEADLINE = "How to choose candle colors"
private val LOCALE_KEY = LocaleKey.FRENCH
private val ARTICLE = ArticleIdAndMetadata(
    articleId = "art_candle_colors",
    metadata = ArticleMetadata(title = HEADLINE),
    effectiveLocaleKey = LocaleKey.ENGLISH,
)
private val SCHEMA_VALUES = ArticleSchemaValues(headline = HEADLINE)
private val ARTICLE_SCHEMA = ArticleSchema(headline = HEADLINE, type = listOf("Article"))

@TagProductArea(ProductArea.SEO)
internal class PageJsonLdServiceTest {
    private val gson = Guice.createInjector(CommonGsonAdaptersModule, EnvModule()).getInstance(Gson::class.java)
    private val aeoContentService = mockk<AeoContentService> {
        every { getArticleMetadataWithEffectiveLocale(URL_IDENTIFIER, LOCALE_KEY) } returns ARTICLE
    }
    private val hubArticleSchemaValuesResolver = mockk<HubArticleSchemaValuesResolver> {
        every { resolve(URL_IDENTIFIER, ARTICLE) } returns SCHEMA_VALUES
    }
    private val articleSchemaGenerator = mockk<ArticleSchemaGenerator> {
        every { generate(SCHEMA_VALUES) } returns ARTICLE_SCHEMA
    }
    private val service = PageJsonLdService(
        aeoContentService = aeoContentService,
        hubArticleSchemaValuesResolver = hubArticleSchemaValuesResolver,
        articleSchemaGenerator = articleSchemaGenerator,
        gson = gson,
    )

    @Test
    fun `serializes the schema generated from the article's values`() {
        val json = service.getAeoArticleSchemaJson(URL_IDENTIFIER, LOCALE_KEY)

        assertThat(json).isEqualTo(gson.toJson(ARTICLE_SCHEMA))
    }

    @Test
    fun `returns null when the article has no metadata`() {
        every { aeoContentService.getArticleMetadataWithEffectiveLocale(URL_IDENTIFIER, LOCALE_KEY) } returns null

        assertThat(service.getAeoArticleSchemaJson(URL_IDENTIFIER, LOCALE_KEY)).isNull()
    }

    @Test
    fun `returns null when the article has no values to build a schema from`() {
        every { hubArticleSchemaValuesResolver.resolve(URL_IDENTIFIER, ARTICLE) } returns null

        assertThat(service.getAeoArticleSchemaJson(URL_IDENTIFIER, LOCALE_KEY)).isNull()
    }

    @Test
    fun `returns null when the generator returns no schema`() {
        every { articleSchemaGenerator.generate(SCHEMA_VALUES) } returns null

        assertThat(service.getAeoArticleSchemaJson(URL_IDENTIFIER, LOCALE_KEY)).isNull()
    }

    @Test
    fun `returns null when loading the article throws`() {
        every {
            aeoContentService.getArticleMetadataWithEffectiveLocale(URL_IDENTIFIER, LOCALE_KEY)
        } throws IllegalStateException("article metadata is unreadable")

        assertThat(service.getAeoArticleSchemaJson(URL_IDENTIFIER, LOCALE_KEY)).isNull()
    }

    @Test
    fun `returns null when the generator throws`() {
        every { articleSchemaGenerator.generate(SCHEMA_VALUES) } throws IllegalStateException("schema is invalid")

        assertThat(service.getAeoArticleSchemaJson(URL_IDENTIFIER, LOCALE_KEY)).isNull()
    }
}
